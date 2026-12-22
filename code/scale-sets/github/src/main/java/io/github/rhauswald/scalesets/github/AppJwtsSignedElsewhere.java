package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.SignIn;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.time.Clock;
import java.util.Objects;

// JWTs of a GitHub App whose private key stays elsewhere, such as in a key store or an HSM: this class assembles the
// JWT and the program signs it (SignerJWTProvider in jwt_provider.go of the Go client). Use the result in
// SignIn.GitHubAppSigningElsewhere.
public final class AppJwtsSignedElsewhere {

    // Signs the bytes with SHA256withRSA (RSASSA-PKCS1-v1_5 over SHA-256) by the GitHub App's private key, as
    // java.security.Signature does. Called from several threads.
    @FunctionalInterface
    public interface Sha256WithRsaSigner {
        byte[] sign(byte[] content) throws IOException, GeneralSecurityException;
    }

    private AppJwtsSignedElsewhere() {
    }

    public static SignIn.AppJwts signedBy(String clientId, Sha256WithRsaSigner signer, Clock clock) {
        Objects.requireNonNull(clientId, "clientId");
        Objects.requireNonNull(signer, "signer");
        Objects.requireNonNull(clock, "clock");
        if (clientId.isBlank()) {
            throw new IllegalArgumentException("The client ID of the GitHub App is required.");
        }
        return () -> {
            UnsignedAppJwt jwt = UnsignedAppJwt.issuedBy(clientId, clock);
            byte[] signature;
            try {
                signature = signer.sign(jwt.bytesToSign());
            } catch (GeneralSecurityException e) {
                throw new IOException("The JWT of the GitHub App could not be signed.", e);
            }
            if (signature == null || signature.length == 0) {
                throw new IOException("The signer of the GitHub App's JWT gave no signature.");
            }
            return jwt.signedWith(signature);
        };
    }
}
