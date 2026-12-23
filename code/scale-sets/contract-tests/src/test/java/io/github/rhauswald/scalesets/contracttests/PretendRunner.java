package io.github.rhauswald.scalesets.contracttests;

import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.math.BigInteger;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.RSAPrivateCrtKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

// Speaks to GitHub as the runner made from a JIT config would, but runs nothing. Follows BrokerMessageListener.cs,
// BrokerHttpClient.cs and RunServiceHttpClient.cs of actions/runner v2.339.1. It holds secrets, so nothing of it is
// ever printed.
final class PretendRunner implements RunnerOnTrial {

    private record SentJob(String requestId, URI runService, Optional<String> billingOwner) {
    }

    // The job comes with a token of its own; the runner's is refused for it.
    private record AcceptedJob(String planId, String jobId, URI service, String token) {
    }

    private static final String VERSION = "2.339.1";
    private static final String NO_SESSION = "00000000-0000-0000-0000-000000000000";

    private final JsonNode settings;
    private final JsonNode credentials;
    private final PrivateKey key;
    private String token = "";
    private String sessionId = "";
    private SentJob sent;
    private AcceptedJob accepted;

    PretendRunner(String encodedJitConfig) {
        JsonNode files = Json.read(decoded(encodedJitConfig));
        settings = Json.read(decoded(Json.text(files, ".runner")));
        credentials = Json.field(Json.read(decoded(Json.text(files, ".credentials"))), "data");
        key = key(Json.read(decoded(Json.text(files, ".credentials_rsaparams"))));
    }

    @Override
    public void connect() throws IOException, InterruptedException {
        signIn();
        Map<String, Object> agent = new LinkedHashMap<>();
        agent.put("id", Json.field(settings, "agentId").asLong());
        agent.put("name", Json.text(settings, "agentName"));
        agent.put("version", VERSION);
        agent.put("osDescription", "none");
        Map<String, Object> session = new LinkedHashMap<>();
        session.put("sessionId", NO_SESSION);
        session.put("ownerName", "contract-tests (PID: 1)");
        session.put("agent", agent);
        session.put("useFipsEncryption", false);
        session.put("brokerSession", true);
        Http.Answer answer = Http.expecting(Http.json("POST", broker("session"), token, Optional.of(session)),
                "Opening the runner's session", 200, 201);
        sessionId = Json.text(Json.read(answer.body()), "sessionId");
    }

    @Override
    public boolean isSentAJob(Duration within) throws IOException, InterruptedException {
        Instant end = Instant.now().plus(within);
        while (sent == null && Instant.now().isBefore(end)) {
            Http.Answer answer = Http.expecting(Http.json("GET", broker("message?" + aboutTheRunner()
                    + "&disableUpdate=true"), token, Optional.empty()), "The runner's poll", 200, 202, 204);
            if (answer.status() != 200 || answer.body().isBlank() || answer.body().equals("null")) {
                continue;
            }
            JsonNode message = Json.read(answer.body());
            if (Json.text(message, "messageType").equalsIgnoreCase("RunnerJobRequest")) {
                sent = sentJob(Json.read(Json.text(message, "body")));
            }
        }
        return sent != null;
    }

    @Override
    public void accept() throws IOException, InterruptedException {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("jobMessageId", sent.requestId());
        request.put("runnerOS", "Linux");
        sent.billingOwner().ifPresent(owner -> request.put("billingOwnerId", owner));
        Http.Answer answer = Http.expecting(Http.json("POST", beside(sent.runService(), "acquirejob"), token,
                Optional.of(request)), "Accepting the job", 200);
        JsonNode job = Json.read(answer.body());
        for (JsonNode endpoint : Json.field(Json.field(job, "resources"), "endpoints")) {
            if (Json.text(endpoint, "name").equalsIgnoreCase("SystemVssConnection")) {
                String jobToken = Json.text(Json.field(Json.field(endpoint, "authorization"), "parameters"),
                        "AccessToken");
                accepted = new AcceptedJob(Json.text(Json.field(job, "plan"), "planId"), Json.text(job, "jobId"),
                        URI.create(Json.text(endpoint, "url")), jobToken);
                return;
            }
        }
        throw new IllegalStateException("The accepted job has no connection of its own.");
    }

    @Override
    public void renew() throws IOException, InterruptedException {
        Http.expecting(tellOfTheJob("renewjob", Map.of()), "Renewing the job", 200);
    }

    @Override
    public void report(String result) throws IOException, InterruptedException {
        Http.expecting(tellOfTheJob("completejob", Map.of("conclusion", result)), "Reporting the result", 200, 202,
                204);
    }

    @Override
    public void disconnect() throws IOException, InterruptedException {
        Http.expecting(Http.json("DELETE", broker("session?sessionId=" + sessionId), token, Optional.empty()),
                "Closing the runner's session", 200, 202, 204);
    }

    private SentJob sentJob(JsonNode body) throws IOException, InterruptedException {
        String requestId = Json.text(body, "runner_request_id");
        JsonNode billing = body.get("billing_owner_id");
        JsonNode acknowledge = body.get("should_acknowledge");
        if (acknowledge != null && acknowledge.asBoolean()) {
            // Best effort, as the runner does it.
            Http.json("POST", broker("acknowledge?" + aboutTheRunner()), token,
                    Optional.of(Map.of("runnerRequestId", requestId)));
        }
        return new SentJob(requestId, URI.create(Json.text(body, "run_service_url")),
                billing == null || billing.isNull() ? Optional.empty() : Optional.of(billing.asString()));
    }

    private Http.Answer tellOfTheJob(String call, Map<String, Object> more) throws IOException, InterruptedException {
        Map<String, Object> request = new LinkedHashMap<>(more);
        request.put("planId", accepted.planId());
        request.put("jobId", accepted.jobId());
        return Http.json("POST", beside(accepted.service(), call), accepted.token(), Optional.of(request));
    }

    private String aboutTheRunner() {
        return "sessionId=" + sessionId + "&status=Online&runnerVersion=" + VERSION + "&os=linux&architecture=x64";
    }

    private void signIn() throws IOException, InterruptedException {
        String address = Json.text(credentials, "authorizationUrl");
        String clientId = Json.text(credentials, "clientId");
        long now = Instant.now().getEpochSecond();
        Map<String, Object> claims = Map.of("iss", clientId, "sub", clientId, "aud", address, "jti",
                UUID.randomUUID().toString(), "nbf", now - 30, "iat", now - 30, "exp", now + 270);
        String unsigned = url64(Json.write(Map.of("typ", "JWT", "alg", "RS256"))) + "." + url64(Json.write(claims));
        String form = "grant_type=client_credentials"
                + "&client_assertion_type=" + encoded("urn:ietf:params:oauth:client-assertion-type:jwt-bearer")
                + "&client_assertion=" + encoded(unsigned + "." + signed(unsigned));
        Http.Answer answer = Http.expecting(Http.form(URI.create(address), form), "The runner's sign-in", 200);
        token = Json.text(Json.read(answer.body()), "access_token");
    }

    private URI broker(String what) {
        String base = Json.text(settings, "serverUrlV2");
        return URI.create((base.endsWith("/") ? base : base + "/") + what);
    }

    // As .NET's new Uri(base, relative) does it: the last segment of a base without a slash at its end is replaced.
    private static URI beside(URI base, String what) {
        return base.getPath().isEmpty() ? URI.create(base + "/" + what) : base.resolve(what);
    }

    private String signed(String text) {
        try {
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initSign(key);
            signature.update(text.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(signature.sign());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("The runner's key cannot sign.");
        }
    }

    private static PrivateKey key(JsonNode rsa) {
        try {
            return KeyFactory.getInstance("RSA").generatePrivate(new RSAPrivateCrtKeySpec(number(rsa, "modulus"),
                    number(rsa, "exponent"), number(rsa, "d"), number(rsa, "p"), number(rsa, "q"), number(rsa, "dp"),
                    number(rsa, "dq"), number(rsa, "inverseQ")));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("The runner's key cannot be read.");
        }
    }

    private static BigInteger number(JsonNode rsa, String name) {
        return new BigInteger(1, Base64.getDecoder().decode(Json.text(rsa, name)));
    }

    private static String decoded(String base64) {
        return new String(Base64.getDecoder().decode(base64), StandardCharsets.UTF_8);
    }

    private static String url64(String text) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    private static String encoded(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }
}
