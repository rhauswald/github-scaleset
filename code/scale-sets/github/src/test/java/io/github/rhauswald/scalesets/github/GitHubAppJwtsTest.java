package io.github.rhauswald.scalesets.github;

import org.junit.jupiter.api.Test;

import java.security.KeyPairGenerator;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

// Follows jwt_provider_test.go of the Go client.
class GitHubAppJwtsTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-22T10:00:00.700Z"), ZoneOffset.UTC);
    private static final long A_MINUTE_BEFORE = Instant.parse("2026-12-22T09:59:00Z").getEpochSecond();

    @Test
    void aJwtFromAPkcs1KeyIsSignedByItIssuedAMinuteAgoAndValidForNineMinutes() throws Exception {
        String jwt = GitHubAppJwts.fromPem("Iv1.test123", MadeUpRsaKeys.pkcs1Pem(), CLOCK).newJwt();

        AppJwtOnTrial trial = AppJwtOnTrial.checkedWith(MadeUpRsaKeys.KEYS.getPublic(), jwt);
        assertEquals("RS256", trial.header().path("alg").asString());
        assertEquals("JWT", trial.header().path("typ").asString());
        assertEquals("Iv1.test123", trial.claims().path("iss").asString());
        assertEquals(A_MINUTE_BEFORE, trial.claims().path("iat").longValue());
        assertEquals(A_MINUTE_BEFORE + 9 * 60, trial.claims().path("exp").longValue());
    }

    @Test
    void aJwtFromAPkcs8KeyIsSignedByIt() throws Exception {
        String jwt = GitHubAppJwts.fromPem("Iv1.test123", MadeUpRsaKeys.pkcs8Pem(), CLOCK).newJwt();

        AppJwtOnTrial trial = AppJwtOnTrial.checkedWith(MadeUpRsaKeys.KEYS.getPublic(), jwt);
        assertEquals("Iv1.test123", trial.claims().path("iss").asString());
        assertEquals(A_MINUTE_BEFORE + 9 * 60, trial.claims().path("exp").longValue());
    }

    @Test
    void linesAroundThePemBlockAreIgnored() throws Exception {
        String pem = "A key made for a test\n" + MadeUpRsaKeys.pkcs1Pem() + "\n";

        String jwt = GitHubAppJwts.fromPem("Iv1.test123", pem, CLOCK).newJwt();

        AppJwtOnTrial.checkedWith(MadeUpRsaKeys.KEYS.getPublic(), jwt);
    }

    @Test
    void theJwtFollowsTheClock() throws Exception {
        GitHubAppJwts jwts = GitHubAppJwts.fromPem("Iv1.test123", MadeUpRsaKeys.pkcs8Pem(),
                Clock.offset(CLOCK, Duration.ofMinutes(5)));

        AppJwtOnTrial trial = AppJwtOnTrial.checkedWith(MadeUpRsaKeys.KEYS.getPublic(), jwts.newJwt());
        assertEquals(A_MINUTE_BEFORE + 5 * 60, trial.claims().path("iat").longValue());
    }

    @Test
    void textThatIsNoPemIsRefusedWithoutShowingIt() {
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> GitHubAppJwts.fromPem("test", "not-a-valid-pem", CLOCK));

        assertFalse(refused.getMessage().contains("not-a-valid-pem"));
    }

    @Test
    void aPemWhoseContentIsNoKeyIsRefusedWithoutShowingIt() {
        String broken = MadeUpRsaKeys.pem("RSA PRIVATE KEY", Base64.getDecoder().decode("c2VjcmV0LWJ5dGVz"));

        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> GitHubAppJwts.fromPem("test", broken, CLOCK));

        assertFalse(refused.getMessage().contains("c2VjcmV0LWJ5dGVz"));
        assertFalse(refused.getMessage().contains("secret-bytes"));
    }

    @Test
    void aPemWithAStrayCharacterIsRefusedWithoutQuotingIt() {
        String broken = MadeUpRsaKeys.pkcs8Pem().replaceFirst("\n", "\n*");

        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> GitHubAppJwts.fromPem("test", broken, CLOCK));

        assertEquals("The PEM block of the private key is no valid Base64.", refused.getMessage());
    }

    @Test
    void aKeyThatIsNoRsaKeyIsRefused() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(256);
        String ecPem = MadeUpRsaKeys.pem("PRIVATE KEY", generator.generateKeyPair().getPrivate().getEncoded());

        assertThrows(IllegalArgumentException.class, () -> GitHubAppJwts.fromPem("test", ecPem, CLOCK));
    }

    @Test
    void twoJwtsOfDifferentKeysDiffer() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        String otherPem = MadeUpRsaKeys.pem("PRIVATE KEY", generator.generateKeyPair().getPrivate().getEncoded());

        assertNotEquals(GitHubAppJwts.fromPem("a", MadeUpRsaKeys.pkcs8Pem(), CLOCK).newJwt(),
                GitHubAppJwts.fromPem("a", otherPem, CLOCK).newJwt());
    }
}
