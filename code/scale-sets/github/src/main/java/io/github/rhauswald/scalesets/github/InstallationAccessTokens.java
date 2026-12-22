package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.SignIn;

import java.io.IOException;
import java.net.http.HttpRequest;

// Installation access tokens of a GitHub App, made by the GitHub API for the App's JWT. Follows fetchAccessToken of
// client.go.
final class InstallationAccessTokens {

    private static final System.Logger LOG = System.getLogger(InstallationAccessTokens.class.getName());

    private InstallationAccessTokens() {
    }

    static String fetch(long installationId, SignIn.AppJwts jwts, Exchanges exchanges, GitHubApiAddresses addresses,
                        UserAgent userAgent) throws IOException, InterruptedException {
        String jwt = jwts.newJwt();
        HttpRequest request = HttpRequest.newBuilder(addresses.of("/app/installations/" + installationId
                        + "/access_tokens"))
                .POST(HttpRequest.BodyPublishers.noBody())
                .header("User-Agent", userAgent.header())
                .header("Content-Type", "application/vnd.github+json")
                .header("Authorization", "Bearer " + jwt)
                .build();
        LOG.log(System.Logger.Level.INFO, "Getting an access token for the GitHub App from "
                + Failures.redacted(request.uri()) + ".");
        Answer answer = Answers.expecting(201, exchanges.send(request, ForThisRequest.NOTHING));
        String token = Answers.read(answer, "the access token of the GitHub App",
                body -> StrictJson.text(StrictJson.oneObject(body, "access token"), "token"));
        if (token.isEmpty()) {
            throw Answers.failure(answer, "the access token of the GitHub App is missing");
        }
        return token;
    }
}
