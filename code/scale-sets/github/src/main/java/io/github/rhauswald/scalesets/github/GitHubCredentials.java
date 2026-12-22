package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.SignIn;

import java.io.IOException;
import java.time.Clock;
import java.util.Objects;

// What the client shows the GitHub API to get a registration token: a personal access token as it is, or an
// installation access token of a GitHub App, fetched anew with the App's JWT each time. Follows actionsAuth and
// getRunnerRegistrationToken of client.go.
sealed interface GitHubCredentials {

    String bearerToken(Exchanges exchanges, GitHubApiAddresses addresses, UserAgent userAgent)
            throws IOException, InterruptedException;

    // Fails with IllegalArgumentException when the App's key cannot be read.
    static GitHubCredentials from(SignIn signIn, Clock clock) {
        return switch (signIn) {
            case SignIn.PersonalAccessToken pat -> new PersonalAccessToken(pat.token());
            case SignIn.GitHubApp app -> new AppInstallation(app.installationId(),
                    GitHubAppJwts.fromPem(app.clientId(), app.privateKeyPem(), clock));
            case SignIn.GitHubAppSigningElsewhere app -> new AppInstallation(app.installationId(), app.jwts());
        };
    }

    record PersonalAccessToken(String token) implements GitHubCredentials {
        public PersonalAccessToken {
            Objects.requireNonNull(token, "token");
        }

        @Override
        public String bearerToken(Exchanges exchanges, GitHubApiAddresses addresses, UserAgent userAgent) {
            return token;
        }

        @Override
        public String toString() {
            return "PersonalAccessToken[token=…]";
        }
    }

    record AppInstallation(long installationId, SignIn.AppJwts jwts) implements GitHubCredentials {
        public AppInstallation {
            Objects.requireNonNull(jwts, "jwts");
        }

        @Override
        public String bearerToken(Exchanges exchanges, GitHubApiAddresses addresses, UserAgent userAgent)
                throws IOException, InterruptedException {
            return InstallationAccessTokens.fetch(installationId, jwts, exchanges, addresses, userAgent);
        }
    }
}
