package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.RateLimitedException.Kind;

import org.junit.jupiter.api.Test;

import java.net.http.HttpHeaders;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Follows rate_limit_test.go of the Go client: reading Retry-After and X-RateLimit-Reset, and telling rate limits.
class RateLimitsTest {

    private static final Instant NOW = Instant.parse("2026-01-02T15:04:05Z");
    private static final DateTimeFormatter RFC_850 =
            DateTimeFormatter.ofPattern("EEEE, dd-MMM-yy HH:mm:ss 'GMT'", Locale.US).withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter ASCTIME =
            DateTimeFormatter.ofPattern("EEE MMM ppd HH:mm:ss yyyy", Locale.US).withZone(ZoneOffset.UTC);

    @Test
    void aRetryAfterIsReadInEveryFormItMayTake() {
        assertEquals(Optional.of(Duration.ofSeconds(30)), retryAfter("30"));
        assertEquals(Optional.of(Duration.ZERO), retryAfter("0"));
        assertEquals(Optional.of(Duration.ofSeconds(45)), retryAfter(httpDate(NOW.plusSeconds(45))));
        assertEquals(Optional.of(Duration.ofMinutes(1)), retryAfter(RFC_850.format(NOW.plusSeconds(60))));
        assertEquals(Optional.of(Duration.ofMinutes(2)), retryAfter(ASCTIME.format(NOW.plusSeconds(120))));
        assertEquals(Optional.of(Duration.ZERO), retryAfter(httpDate(NOW)));
    }

    @Test
    void anUnusableRetryAfterIsIgnored() {
        for (String value : List.of("", httpDate(NOW.minusSeconds(60)), "-5", "soon", "1.5", "9223372036854775807",
                "99999999999999999999", "Fri, 31 Dec 9999 23:59:59 GMT")) {
            assertEquals(Optional.empty(), retryAfter(value), value);
        }
        assertEquals(Optional.empty(), RateLimits.retryAfter(Optional.empty(), NOW));
    }

    @Test
    void a429IsAlwaysARateLimitAndSecondaryUnlessTheQuotaIsSpent() {
        assertLimit(429, Map.of(), "", Kind.SECONDARY, Duration.ZERO, Optional.empty());
        assertLimit(429, Map.of("Retry-After", "30"), "", Kind.SECONDARY, Duration.ofSeconds(30), Optional.empty());
        assertLimit(429, Map.of("Retry-After", "0"), "", Kind.SECONDARY, Duration.ZERO, Optional.empty());
        assertLimit(429, Map.of("Retry-After", httpDate(NOW.plusSeconds(90))), "", Kind.SECONDARY,
                Duration.ofSeconds(90), Optional.empty());
        for (String unusable : List.of(httpDate(NOW.minusSeconds(60)), "-5", "soon", "9223372036854775807",
                "Fri, 31 Dec 9999 23:59:59 GMT")) {
            assertLimit(429, Map.of("Retry-After", unusable), "", Kind.SECONDARY, Duration.ZERO, Optional.empty());
        }
        assertLimit(429, Map.of("X-RateLimit-Remaining", "5", "X-RateLimit-Reset", epoch(NOW.plusSeconds(120))), "",
                Kind.SECONDARY, Duration.ZERO, Optional.of(NOW.plusSeconds(120)));
        assertLimit(429, Map.of("X-RateLimit-Remaining", "0", "X-RateLimit-Reset", epoch(NOW.plusSeconds(120))), "",
                Kind.PRIMARY, Duration.ofMinutes(2), Optional.of(NOW.plusSeconds(120)));
    }

    @Test
    void a403IsARateLimitOnlyWithAHint() {
        String secondary = "You have exceeded a secondary rate limit.";
        Optional<Instant> reset = Optional.of(NOW.plusSeconds(120));
        assertLimit(403, Map.of("Retry-After", "60"), "", Kind.SECONDARY, Duration.ofMinutes(1), Optional.empty());
        assertLimit(403, Map.of(), secondary, Kind.SECONDARY, Duration.ZERO, Optional.empty());
        assertLimit(403, Map.of("X-RateLimit-Remaining", "10"), secondary, Kind.SECONDARY, Duration.ZERO,
                Optional.empty());
        assertLimit(403, Map.of("X-RateLimit-Remaining", "0", "X-RateLimit-Reset", epoch(NOW.plusSeconds(120))),
                secondary, Kind.SECONDARY, Duration.ofMinutes(2), reset);
        assertLimit(403, Map.of("Retry-After", "10", "X-RateLimit-Remaining", "0", "X-RateLimit-Reset",
                epoch(NOW.plusSeconds(120))), secondary, Kind.SECONDARY, Duration.ofSeconds(10), reset);
        assertLimit(403, Map.of("X-RateLimit-Remaining", "0", "X-RateLimit-Reset", epoch(NOW.plusSeconds(120))), "",
                Kind.PRIMARY, Duration.ofMinutes(2), reset);
        assertLimit(403, Map.of("Retry-After", "10", "X-RateLimit-Remaining", "0", "X-RateLimit-Reset",
                epoch(NOW.plusSeconds(120))), "", Kind.PRIMARY, Duration.ofSeconds(10), reset);
        assertLimit(403, Map.of("Retry-After", "0", "X-RateLimit-Remaining", "0", "X-RateLimit-Reset",
                epoch(NOW.plusSeconds(120))), "", Kind.PRIMARY, Duration.ZERO, reset);
        assertLimit(403, Map.of("Retry-After", "soon", "X-RateLimit-Remaining", "0", "X-RateLimit-Reset",
                epoch(NOW.plusSeconds(120))), "", Kind.PRIMARY, Duration.ofMinutes(2), reset);
    }

    @Test
    void anUnusableResetGivesNoWait() {
        assertLimit(403, Map.of("X-RateLimit-Remaining", "0", "X-RateLimit-Reset", epoch(NOW.minusSeconds(60))), "",
                Kind.PRIMARY, Duration.ZERO, Optional.of(NOW.minusSeconds(60)));
        for (String unusable : List.of("later", "-1", "99999999999999999999")) {
            assertLimit(403, Map.of("X-RateLimit-Remaining", "0", "X-RateLimit-Reset", unusable), "", Kind.PRIMARY,
                    Duration.ZERO, Optional.empty());
        }
        assertLimit(403, Map.of("X-RateLimit-Remaining", "0", "X-RateLimit-Reset", "253402300799"), "",
                Kind.PRIMARY, Duration.ZERO, Optional.of(Instant.ofEpochSecond(253402300799L)));
    }

    @Test
    void otherAnswersAreNoRateLimits() {
        assertNoLimit(403, Map.of(), "");
        assertNoLimit(403, Map.of(), "nonsecondary rate limit");
        assertNoLimit(404, Map.of(), "You have exceeded a secondary rate limit.");
        assertNoLimit(403, Map.of("X-RateLimit-Remaining", "10", "X-RateLimit-Reset", epoch(NOW.plusSeconds(60))), "");
        assertNoLimit(503, Map.of("Retry-After", "30"), "");
        assertNoLimit(200, Map.of("X-RateLimit-Remaining", "0"), "");
    }

    @Test
    void theSecondaryMessageIsFoundInAnyCase() {
        assertLimit(403, Map.of(), "You have exceeded a SECONDARY RATE LIMIT.", Kind.SECONDARY, Duration.ZERO,
                Optional.empty());
    }

    private static Optional<Duration> retryAfter(String value) {
        return RateLimits.retryAfter(Optional.of(value), NOW);
    }

    private static void assertLimit(int status, Map<String, String> headers, String message, Kind kind,
                                    Duration retryAfter, Optional<Instant> reset) {
        Optional<RateLimits.RateLimit> limit = RateLimits.of(status, headersOf(headers), message, NOW);

        assertTrue(limit.isPresent(), () -> status + " " + headers + " is a rate limit");
        assertEquals(new RateLimits.RateLimit(kind, retryAfter, reset), limit.get(), () -> status + " " + headers);
    }

    private static void assertNoLimit(int status, Map<String, String> headers, String message) {
        assertEquals(Optional.empty(), RateLimits.of(status, headersOf(headers), message, NOW));
    }

    private static HttpHeaders headersOf(Map<String, String> headers) {
        Map<String, List<String>> lists = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        headers.forEach((name, value) -> lists.put(name, List.of(value)));
        return HttpHeaders.of(lists, (name, value) -> true);
    }

    private static String httpDate(Instant instant) {
        return DateTimeFormatter.RFC_1123_DATE_TIME.format(instant.atZone(ZoneOffset.UTC));
    }

    private static String epoch(Instant instant) {
        return String.valueOf(instant.getEpochSecond());
    }
}
