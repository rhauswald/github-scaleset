package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.SignIn;

import java.security.GeneralSecurityException;
import java.security.Signature;
import java.security.interfaces.RSAPrivateKey;
import java.time.Clock;
import java.util.Objects;

// JWTs of a GitHub App, signed with RS256 by its private key in PEM, PKCS #1 or #8 (pemJWTProvider in jwt_provider.go
// of the Go client).
final class GitHubAppJwts implements SignIn.AppJwts {

    private final String clientId;
    private final RSAPrivateKey key;
    private final Clock clock;

    private GitHubAppJwts(String clientId, RSAPrivateKey key, Clock clock) {
        this.clientId = clientId;
        this.key = key;
        this.clock = clock;
    }

    // Fails with IllegalArgumentException when the key cannot be read; the message does not contain the key.
    static GitHubAppJwts fromPem(String clientId, String privateKeyPem, Clock clock) {
        Objects.requireNonNull(clientId, "clientId");
        Objects.requireNonNull(clock, "clock");
        if (clientId.isBlank()) {
            throw new IllegalArgumentException("The client ID of the GitHub App is required.");
        }
        return new GitHubAppJwts(clientId, RsaPrivateKeyInPem.read(privateKeyPem), clock);
    }

    @Override
    public String newJwt() {
        UnsignedAppJwt jwt = UnsignedAppJwt.issuedBy(clientId, clock);
        try {
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initSign(key);
            signature.update(jwt.bytesToSign());
            return jwt.signedWith(signature.sign());
        } catch (GeneralSecurityException e) {
            // Every JDK has SHA256withRSA, and the key was read as RSA, so this does not happen.
            throw new IllegalStateException("The JWT of the GitHub App could not be signed.", e);
        }
    }
}
