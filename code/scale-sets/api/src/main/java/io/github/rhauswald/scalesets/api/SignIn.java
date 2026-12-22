package io.github.rhauswald.scalesets.api;

import java.util.Objects;

// How the client signs in to GitHub. None of them shows its secret in toString.
public sealed interface SignIn {

    record PersonalAccessToken(String token) implements SignIn {
        public PersonalAccessToken {
            if (token == null || token.isBlank()) {
                throw new IllegalArgumentException("A personal access token is required.");
            }
        }

        @Override
        public String toString() {
            return "PersonalAccessToken[token=…]";
        }
    }

    // clientId may also be the App's ID. privateKeyPem is the key GitHub gave for the App, in PEM (PKCS #1 or #8).
    record GitHubApp(String clientId, long installationId, String privateKeyPem) implements SignIn {
        public GitHubApp {
            if (clientId == null || clientId.isBlank()) {
                throw new IllegalArgumentException("The client ID of the GitHub App is required.");
            }
            if (installationId == 0) {
                throw new IllegalArgumentException("The installation ID of the GitHub App is required.");
            }
            if (privateKeyPem == null || privateKeyPem.isBlank()) {
                throw new IllegalArgumentException("The private key of the GitHub App is required.");
            }
        }

        @Override
        public String toString() {
            return "GitHubApp[clientId=" + clientId + ", installationId=" + installationId + ", privateKeyPem=…]";
        }
    }

    // A GitHub App whose key stays elsewhere, such as in a key store: the program makes the App's JWTs itself.
    record GitHubAppSigningElsewhere(long installationId, AppJwts jwts) implements SignIn {
        public GitHubAppSigningElsewhere {
            if (installationId == 0) {
                throw new IllegalArgumentException("The installation ID of the GitHub App is required.");
            }
            Objects.requireNonNull(jwts, "jwts");
        }
    }

    // Makes a JWT for the GitHub App: RS256, with iss (the client ID), iat and exp. Called from several threads.
    @FunctionalInterface
    interface AppJwts {
        String newJwt() throws java.io.IOException;
    }
}
