package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.SignIn;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.security.Signature;
import java.security.SignatureException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

// Follows the tests of SignerJWTProvider in jwt_provider_test.go of the Go client.
class AppJwtsSignedElsewhereTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-22T10:00:00Z"), ZoneOffset.UTC);

    @Test
    void aJwtSignedWithJavaSecuritySignatureIsTheSameAsOneSignedWithThePem() throws Exception {
        SignIn.AppJwts jwts = AppJwtsSignedElsewhere.signedBy("Iv1.test123", content -> {
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initSign(MadeUpRsaKeys.KEYS.getPrivate());
            signature.update(content);
            return signature.sign();
        }, CLOCK);

        String jwt = jwts.newJwt();

        AppJwtOnTrial trial = AppJwtOnTrial.checkedWith(MadeUpRsaKeys.KEYS.getPublic(), jwt);
        assertEquals("Iv1.test123", trial.claims().path("iss").asString());
        assertEquals(CLOCK.instant().minusSeconds(60).getEpochSecond(), trial.claims().path("iat").longValue());
        assertEquals(jwt, GitHubAppJwts.fromPem("Iv1.test123", MadeUpRsaKeys.pkcs1Pem(), CLOCK).newJwt());
    }

    @Test
    void aFailureOfTheSignerIsAnIOExceptionCausedByIt() {
        SignatureException unavailable = new SignatureException("KMS unavailable.");
        SignIn.AppJwts jwts = AppJwtsSignedElsewhere.signedBy("test", content -> {
            throw unavailable;
        }, CLOCK);

        IOException failed = assertThrows(IOException.class, jwts::newJwt);

        assertSame(unavailable, failed.getCause());
    }

    @Test
    void anIOExceptionOfTheSignerPassesThrough() {
        IOException unreachable = new IOException("The key store is unreachable.");
        SignIn.AppJwts jwts = AppJwtsSignedElsewhere.signedBy("test", content -> {
            throw unreachable;
        }, CLOCK);

        assertSame(unreachable, assertThrows(IOException.class, jwts::newJwt));
    }

    @Test
    void anEmptySignatureIsRefused() {
        SignIn.AppJwts jwts = AppJwtsSignedElsewhere.signedBy("test", content -> new byte[0], CLOCK);

        assertThrows(IOException.class, jwts::newJwt);
    }

    @Test
    void theClientIdAndTheSignerAreRequired() {
        assertThrows(IllegalArgumentException.class,
                () -> AppJwtsSignedElsewhere.signedBy(" ", content -> new byte[1], CLOCK));
        assertThrows(NullPointerException.class, () -> AppJwtsSignedElsewhere.signedBy("test", null, CLOCK));
    }
}
