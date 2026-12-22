package io.github.rhauswald.scalesets.github;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.http.HttpRequest;
import java.time.Instant;
import java.util.Objects;

// Signs in to the Actions service: a registration token from the GitHub API, exchanged for the service's address
// and admin token. Follows getRunnerRegistrationToken and getActionsServiceAdminConnection of client.go.
final class AdminConnections {

    private static final System.Logger LOG = System.getLogger(AdminConnections.class.getName());

    private final GitHubApiAddresses addresses;
    private final GitHubCredentials credentials;

    AdminConnections(GitHubApiAddresses addresses, GitHubCredentials credentials) {
        this.addresses = Objects.requireNonNull(addresses, "addresses");
        this.credentials = Objects.requireNonNull(credentials, "credentials");
    }

    AdminToken connect(Exchanges exchanges, UserAgent userAgent) throws IOException, InterruptedException {
        return adminConnection(registrationToken(exchanges, userAgent), exchanges, userAgent);
    }

    private String registrationToken(Exchanges exchanges, UserAgent userAgent)
            throws IOException, InterruptedException {
        String bearer = credentials.bearerToken(exchanges, addresses, userAgent);
        HttpRequest request = HttpRequest.newBuilder(addresses.of(addresses.registrationTokenPath()))
                .POST(HttpRequest.BodyPublishers.noBody())
                .header("User-Agent", userAgent.header())
                .header("Content-Type", "application/vnd.github.v3+json")
                .header("Authorization", "Bearer " + bearer)
                .build();
        LOG.log(System.Logger.Level.INFO, "Getting a runner registration token from "
                + Failures.redacted(request.uri()) + ".");
        Answer answer = exchanges.send(request, ForThisRequest.NOTHING);
        if (answer.status() != 201) {
            throw Answers.failure(answer, "failed to get runner registration token (status " + answer.status() + ")");
        }
        String token = Answers.read(answer, "the runner registration token", body -> {
            JsonNode value = StrictJson.oneValue(body);
            return value == null ? "" : StrictJson.text(StrictJson.requireObject(value, "registration token"),
                    "token");
        });
        if (token.isEmpty()) {
            throw Answers.failure(answer, "runner registration token missing token");
        }
        return token;
    }

    private AdminToken adminConnection(String registrationToken, Exchanges exchanges, UserAgent userAgent)
            throws IOException, InterruptedException {
        ObjectNode body = StrictJson.JSON.createObjectNode()
                .put("url", addresses.place().address().toString())
                .put("runner_event", "register");
        HttpRequest request = HttpRequest.newBuilder(addresses.of("/actions/runner-registration"))
                .POST(HttpRequest.BodyPublishers.ofString(StrictJson.JSON.writeValueAsString(body) + "\n"))
                .header("User-Agent", userAgent.header())
                .header("Content-Type", "application/json")
                .header("Authorization", "RemoteAuth " + registrationToken)
                .build();
        LOG.log(System.Logger.Level.INFO, "Getting the address and admin token of the Actions service from "
                + Failures.redacted(request.uri()) + ".");
        // A new registration token is not always usable at once, so this request also retries 401 and 403.
        Answer answer = exchanges.send(request, ForThisRequest.alsoRetrying(401, 403));
        if (answer.status() < 200 || answer.status() > 299) {
            throw Answers.unexpectedStatus(answer);
        }
        JsonNode connection = Answers.read(answer, "the admin connection of the Actions service",
                bytes -> StrictJson.oneObject(bytes, "admin connection"));
        String url = Answers.read(answer, "the admin connection", bytes -> StrictJson.text(connection, "url"));
        String token = Answers.read(answer, "the admin connection", bytes -> StrictJson.text(connection, "token"));
        if (url.isEmpty()) {
            throw Answers.failure(answer, "actions service admin connection missing url");
        }
        if (token.isEmpty()) {
            throw Answers.failure(answer, "actions service admin connection missing token");
        }
        Instant expiresAt;
        try {
            expiresAt = AdminTokenExpiry.of(token);
        } catch (RuntimeException e) {
            throw Answers.failure(answer, "failed to get admin token expire at: the admin token is not a JWT with "
                    + "an expiry");
        }
        return new AdminToken(token, url, expiresAt);
    }
}
