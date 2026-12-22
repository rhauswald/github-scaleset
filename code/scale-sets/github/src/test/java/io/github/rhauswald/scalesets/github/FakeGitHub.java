package io.github.rhauswald.scalesets.github;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

// GitHub as the client sees it, without a port: it makes registration tokens, installation access tokens and admin
// connections (with an unsigned JWT that expires adminTokenLifetime after the clock's now), and answers every other
// request with the test's handler. It records every request. Pass http() to the client under test.
final class FakeGitHub {

    static final String ACTIONS_SERVICE = "https://pipelines.actions.example/tenant/123/";
    static final String REGISTRATION_TOKEN = "made-up-registration-token";
    static final String INSTALLATION_TOKEN = "made-up-installation-token";

    record Recorded(String method, URI uri, HttpHeaders headers, String body) {
        String header(String name) {
            return headers.firstValue(name).orElse("");
        }

        String path() {
            return uri.getPath();
        }
    }

    record Reply(int status, String body, Map<String, String> headers) {
        static Reply ok(String body) {
            return new Reply(200, body, Map.of());
        }

        static Reply of(int status, String body) {
            return new Reply(status, body, Map.of());
        }

        static Reply status(int status) {
            return new Reply(status, "", Map.of());
        }
    }

    @FunctionalInterface
    interface Handler {
        Reply answer(Recorded request) throws IOException, InterruptedException;
    }

    private final Clock clock;
    private final HttpClient http = new FakeHttpClient(this::answer);
    private final List<Recorded> requests = new CopyOnWriteArrayList<>();
    private final AtomicInteger adminTokensMade = new AtomicInteger();
    private volatile Duration adminTokenLifetime = Duration.ofMinutes(10);
    private volatile String lastAdminToken = "";
    private volatile Handler registrationTokens = request -> Reply.of(201, "{\"token\":\"" + REGISTRATION_TOKEN
            + "\",\"expires_at\":\"2026-12-22T10:00:00Z\"}");
    private volatile Handler installationTokens = request -> Reply.of(201, "{\"token\":\"" + INSTALLATION_TOKEN
            + "\",\"expires_at\":\"2026-12-22T10:00:00Z\"}");
    private volatile Handler adminConnections = request -> Reply.ok("{\"url\":\"" + ACTIONS_SERVICE
            + "\",\"token\":\"" + newAdminToken() + "\"}");
    private volatile Handler actions = request -> Reply.status(404);

    FakeGitHub(Clock clock) {
        this.clock = clock;
    }

    FakeGitHub onRegistrationToken(Handler handler) {
        registrationTokens = handler;
        return this;
    }

    FakeGitHub onInstallationToken(Handler handler) {
        installationTokens = handler;
        return this;
    }

    FakeGitHub onAdminConnection(Handler handler) {
        adminConnections = handler;
        return this;
    }

    // Every request that is not part of signing in.
    FakeGitHub onActions(Handler handler) {
        actions = handler;
        return this;
    }

    FakeGitHub adminTokenLifetime(Duration lifetime) {
        adminTokenLifetime = lifetime;
        return this;
    }

    // A JWT such as the Actions service sends, unsigned; each one differs from the one before.
    String newAdminToken() {
        Base64.Encoder base64 = Base64.getUrlEncoder().withoutPadding();
        long now = clock.instant().getEpochSecond();
        String claims = "{\"iat\":" + now + ",\"exp\":" + (now + adminTokenLifetime.toSeconds()) + ",\"n\":"
                + adminTokensMade.incrementAndGet() + "}";
        String token = base64.encodeToString("{\"alg\":\"none\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8))
                + "." + base64.encodeToString(claims.getBytes(StandardCharsets.UTF_8)) + ".unsigned";
        lastAdminToken = token;
        return token;
    }

    String lastAdminToken() {
        return lastAdminToken;
    }

    List<Recorded> requests() {
        return List.copyOf(requests);
    }

    List<Recorded> requestsTo(String pathEnd) {
        return requests.stream().filter(request -> request.path().endsWith(pathEnd)).toList();
    }

    List<Recorded> actionsRequests() {
        return requests.stream().filter(request -> !signingIn(request.path())).toList();
    }

    long signIns() {
        return requestsTo("/actions/runner-registration").size();
    }

    // The HttpClient through which the client under test reaches this GitHub.
    HttpClient http() {
        return http;
    }

    private FakeHttpClient.Step answer(HttpRequest request, String body) throws IOException, InterruptedException {
        Recorded recorded = new Recorded(request.method(), request.uri(), request.headers(), body);
        requests.add(recorded);
        Reply reply = handlerFor(recorded.path()).answer(recorded);
        return new FakeHttpClient.Answering(reply.status(), reply.headers().entrySet().stream().collect(
                Collectors.toMap(Map.Entry::getKey, entry -> List.of(entry.getValue()))),
                reply.body().getBytes(StandardCharsets.UTF_8), () -> { });
    }

    private Handler handlerFor(String path) {
        if (path.endsWith("/runners/registration-token")) {
            return registrationTokens;
        }
        if (path.matches(".*/app/installations/[0-9]+/access_tokens")) {
            return installationTokens;
        }
        if (path.endsWith("/actions/runner-registration")) {
            return adminConnections;
        }
        return actions;
    }

    private static boolean signingIn(String path) {
        return path.endsWith("/runners/registration-token") || path.endsWith("/access_tokens")
                || path.endsWith("/actions/runner-registration");
    }
}
