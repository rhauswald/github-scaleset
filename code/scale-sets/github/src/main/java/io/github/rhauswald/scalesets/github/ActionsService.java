package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.SystemInfo;

import java.io.IOException;
import java.net.http.HttpRequest;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;

// Requests to the Actions service under one retry policy: signed with the admin token, renewed when needed, and sent
// through the exchanges. Views with other policies share the token and the system info. Follows
// newActionsServiceRequest of client.go.
final class ActionsService {

    static final String SCALE_SETS = "_apis/runtime/runnerscalesets";
    static final String RUNNERS = "_apis/distributedtask/pools/0/agents";

    private final Exchanges exchanges;
    private final RenewedAdminToken adminToken;
    private final AtomicReference<UserAgent> userAgent;

    ActionsService(Exchanges exchanges, RenewedAdminToken adminToken, AtomicReference<UserAgent> userAgent) {
        this.exchanges = Objects.requireNonNull(exchanges, "exchanges");
        this.adminToken = Objects.requireNonNull(adminToken, "adminToken");
        this.userAgent = Objects.requireNonNull(userAgent, "userAgent");
    }

    ActionsService withRetryPolicy(UnaryOperator<RetryPolicy> adjust) {
        RetryPolicy adjusted = Objects.requireNonNull(adjust.apply(exchanges.policy()), "the adjusted retry policy");
        return new ActionsService(exchanges.withPolicy(adjusted), adminToken, userAgent);
    }

    Exchanges exchanges() {
        return exchanges;
    }

    UserAgent userAgent() {
        return userAgent.get();
    }

    SystemInfo systemInfo() {
        return userAgent.get().systemInfo();
    }

    void changeSystemInfo(SystemInfo systemInfo) {
        userAgent.set(UserAgent.of(systemInfo));
    }

    HttpRequest.Builder request(String method, String path, Map<String, List<String>> query,
                                Optional<String> jsonBody) throws IOException, InterruptedException {
        AdminToken token = adminToken.current(exchanges, userAgent());
        return HttpRequest.newBuilder(token.requestUri(path, query))
                .method(method, jsonBody.map(HttpRequest.BodyPublishers::ofString)
                        .orElseGet(HttpRequest.BodyPublishers::noBody))
                .header("Content-Type", "application/json")
                .header("Authorization", token.authorization())
                .header("User-Agent", userAgent().header());
    }

    HttpRequest request(String method, String path, Optional<String> jsonBody)
            throws IOException, InterruptedException {
        return request(method, path, Map.of(), jsonBody).build();
    }

    Answer send(HttpRequest request) throws IOException, InterruptedException {
        return exchanges.send(request, ForThisRequest.NOTHING);
    }

    Answer send(HttpRequest request, int expectedStatus) throws IOException, InterruptedException {
        return Answers.expecting(expectedStatus, send(request));
    }
}
