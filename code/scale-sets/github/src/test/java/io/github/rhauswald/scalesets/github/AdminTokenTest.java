package io.github.rhauswald.scalesets.github;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Follows "builds the right URL including api version" of client_test.go and requestURL of client.go.
class AdminTokenTest {

    private static final Instant EXPIRY = Instant.parse("2026-12-22T10:00:00Z");

    private static AdminToken tokenFor(String actionsServiceUrl) {
        return new AdminToken("made-up-admin-token", actionsServiceUrl, EXPIRY);
    }

    @Test
    void theApiVersionIsAddedAndAQueryInThePathIsKept() {
        AdminToken token = tokenFor("https://pipelines.actions.example/tenant/123/");

        assertEquals("https://pipelines.actions.example/tenant/123/my/path?api-version=6.0-preview&name=banana",
                token.requestUri("/my/path?name=banana", Map.of()).toString());
    }

    @Test
    void theQueryOfThePathAndTheGivenQueryAreMerged() {
        AdminToken token = tokenFor("https://pipelines.actions.example/tenant/123");

        assertEquals("https://pipelines.actions.example/tenant/123/my-path?a=1&a=2&api-version=5.1&name=a+b%26c",
                token.requestUri("my-path?api-version=5.1&a=1", Map.of("a", List.of("2"), "name",
                        List.of("a b&c"))).toString());
    }

    @Test
    void slashesBetweenServiceAndPathAreJoinedToOne() {
        assertEquals("https://x.example/t/_apis/runtime?api-version=6.0-preview",
                tokenFor("https://x.example/t//").requestUri("/_apis/runtime", Map.of()).toString());
        assertEquals("https://x.example/t/_apis/runtime?api-version=6.0-preview",
                tokenFor("https://x.example/t").requestUri("_apis/runtime", Map.of()).toString());
    }

    @Test
    void aTokenWithAMinuteOrLessLeftIsNoLongerUsable() {
        AdminToken token = tokenFor("https://x.example/");

        assertTrue(token.usableAt(EXPIRY.minus(Duration.ofSeconds(61))));
        assertTrue(token.usableAt(EXPIRY.minus(Duration.ofSeconds(60))));
        assertFalse(token.usableAt(EXPIRY.minus(Duration.ofSeconds(59))));
        assertFalse(token.usableAt(EXPIRY.plus(Duration.ofSeconds(1))));
    }

    @Test
    void theTokenIsNotShown() {
        assertFalse(tokenFor("https://x.example/").toString().contains("made-up-admin-token"));
    }
}
