package io.github.rhauswald.scalesets.github;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AdminTokenExpiryTest {

    private static final String HEADER = "{\"alg\":\"RS256\",\"typ\":\"JWT\"}";

    @Test
    void theExpiryIsTheExpClaimAndTheSignatureIsNotChecked() {
        assertEquals(Instant.ofEpochSecond(1_798_000_000L),
                AdminTokenExpiry.of(madeUpJwt("{\"sub\":\"x\",\"exp\":1798000000}")));
    }

    @Test
    void aFractionalExpIsTruncatedToSeconds() {
        assertEquals(Instant.ofEpochSecond(1_798_000_000L),
                AdminTokenExpiry.of(madeUpJwt("{\"exp\":1798000000.9}")));
    }

    @Test
    void aTokenWithoutExpIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> AdminTokenExpiry.of(madeUpJwt("{\"sub\":\"x\"}")));
        assertThrows(IllegalArgumentException.class, () -> AdminTokenExpiry.of(madeUpJwt("{\"exp\":null}")));
    }

    @Test
    void anExpThatIsNoNumberIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> AdminTokenExpiry.of(madeUpJwt("{\"exp\":\"soon\"}")));
    }

    @Test
    void aTokenThatIsNoJwtIsRefusedWithoutShowingIt() {
        IllegalArgumentException twoParts = assertThrows(IllegalArgumentException.class,
                () -> AdminTokenExpiry.of("secret-token.part"));
        IllegalArgumentException noBase64 = assertThrows(IllegalArgumentException.class,
                () -> AdminTokenExpiry.of("secret*token.part.three"));
        IllegalArgumentException noJson = assertThrows(IllegalArgumentException.class,
                () -> AdminTokenExpiry.of(madeUpJwt("secret-claims")));

        assertFalse(twoParts.getMessage().contains("secret"));
        assertFalse(noBase64.getMessage().contains("secret"));
        assertFalse(noJson.getMessage().contains("secret"));
    }

    private static String madeUpJwt(String claims) {
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        return encoder.encodeToString(HEADER.getBytes(StandardCharsets.UTF_8)) + "."
                + encoder.encodeToString(claims.getBytes(StandardCharsets.UTF_8)) + ".c2lnbmF0dXJl";
    }
}
