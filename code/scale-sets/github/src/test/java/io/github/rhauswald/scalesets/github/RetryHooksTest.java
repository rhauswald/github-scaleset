package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.FailedResponse;
import io.github.rhauswald.scalesets.api.RateLimitedException;
import io.github.rhauswald.scalesets.api.RateLimitedException.Kind;

import org.junit.jupiter.api.Test;

import javax.net.ssl.SSLHandshakeException;
import java.io.IOException;
import java.net.ConnectException;
import java.net.http.HttpRequest;
import java.security.cert.CertPathValidatorException;
import java.security.cert.CertificateException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;

import static io.github.rhauswald.scalesets.github.MadeUpAnswers.get;
import static io.github.rhauswald.scalesets.github.MadeUpAnswers.headers;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Follows the hook tests of http_client_test.go and rate_limit_retry_test.go of the Go client: DefaultShouldRetry,
// DefaultBackoff, DefaultOnRateLimit, RateLimitRetries, and the defaults of a RetryPolicy.
class RetryHooksTest {

    private static final HttpRequest REQUEST = get("https://actions.example/");
    private static final Instant NOW = Instant.parse("2026-01-02T15:04:05Z");

    @Test
    void theDefaultsAreFourRetriesWaitingFromOneToThirtySeconds() {
        RetryPolicy defaults = RetryPolicy.defaults();

        assertEquals(4, defaults.maxRetries());
        assertEquals(Duration.ofSeconds(1), defaults.waitMin());
        assertEquals(Duration.ofSeconds(30), defaults.waitMax());
        assertEquals(Optional.empty(), defaults.longestTimeInAll());
        assertTrue(defaults.whetherToRetry() instanceof DefaultShouldRetry);
        assertTrue(defaults.backoff() instanceof DefaultBackoff);
        assertTrue(defaults.onRateLimit() instanceof DefaultOnRateLimit);
    }

    @Test
    void aPolicyRefusesNegativeCountsAndWaits() {
        RetryPolicy defaults = RetryPolicy.defaults();

        assertThrows(IllegalArgumentException.class, () -> defaults.withMaxRetries(-1));
        assertThrows(IllegalArgumentException.class, () -> defaults.withWaitMin(Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> defaults.withLongestTimeInAll(Duration.ofSeconds(-1)));
        assertEquals(0, defaults.withMaxRetries(0).maxRetries());
        assertEquals(Optional.of(Duration.ofMinutes(1)),
                defaults.withLongestTimeInAll(Duration.ofMinutes(1)).longestTimeInAll());
    }

    @Test
    void theDefaultRetriesFailuresToReachGitHub429AndServerErrorsBut501() {
        DefaultShouldRetry retry = new DefaultShouldRetry();

        for (int status : List.of(200, 404, 401, 501, 400)) {
            assertFalse(retry.retry(answered(status, 0)), String.valueOf(status));
        }
        for (int status : List.of(429, 500, 502, 503)) {
            assertTrue(retry.retry(answered(status, 0)), String.valueOf(status));
        }
        assertTrue(retry.retry(Attempt.failed(REQUEST, 0, NOW, new ConnectException("connection reset"))));
    }

    @Test
    void theDefaultDoesNotRetryACertificateThatCannotBeVerified() {
        DefaultShouldRetry retry = new DefaultShouldRetry();
        SSLHandshakeException unverified = new SSLHandshakeException("PKIX path validation failed");
        unverified.initCause(new CertificateException(new CertPathValidatorException("untrusted")));
        SSLHandshakeException otherHandshake = new SSLHandshakeException("Remote host terminated the handshake");

        assertFalse(retry.retry(Attempt.failed(REQUEST, 0, NOW, new IOException("failed", unverified))));
        assertTrue(retry.retry(Attempt.failed(REQUEST, 0, NOW, otherHandshake)));
    }

    @Test
    void theDefaultDoesNotRetryOnceInterrupted() {
        Thread.currentThread().interrupt();
        try {
            assertFalse(new DefaultShouldRetry().retry(answered(500, 0)));
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void theBackoffGrowsExponentiallyUpToTheCapWithJitter() {
        DefaultBackoff backoff = new DefaultBackoff(new Random(7));
        List<Duration> bases = List.of(Duration.ofSeconds(1), Duration.ofSeconds(2), Duration.ofSeconds(4),
                Duration.ofSeconds(8), Duration.ofSeconds(8));

        for (int number = 0; number < bases.size(); number++) {
            Duration base = bases.get(number);
            Duration top = base.plus(base.dividedBy(2)).compareTo(Duration.ofSeconds(8)) < 0
                    ? base.plus(base.dividedBy(2)) : Duration.ofSeconds(8);
            for (int i = 0; i < 50; i++) {
                Duration wait = backoff.waitBeforeNext(Duration.ofSeconds(1), Duration.ofSeconds(8),
                        answered(500, number));

                assertTrue(wait.compareTo(base) >= 0 && wait.compareTo(top) <= 0, number + ": " + wait);
            }
        }
    }

    @Test
    void theJitterSpreadsClientsAndComesFromTheGivenGenerator() {
        DefaultBackoff spread = new DefaultBackoff(new Random(7));
        DefaultBackoff none = new DefaultBackoff(() -> 0L);
        Set<Duration> seen = new HashSet<>();

        for (int i = 0; i < 50; i++) {
            seen.add(spread.waitBeforeNext(Duration.ofSeconds(1), Duration.ofMinutes(1), answered(500, 2)));
        }

        assertTrue(seen.size() > 1);
        assertEquals(Duration.ofSeconds(4), none.waitBeforeNext(Duration.ofSeconds(1), Duration.ofMinutes(1),
                answered(500, 2)));
        assertEquals(Duration.ofSeconds(1), none.waitBeforeNext(Duration.ofSeconds(1), Duration.ofSeconds(1),
                answered(500, 1000)));
    }

    @Test
    void theBackoffHonoursRetryAfterOf429And503InFull() {
        DefaultBackoff backoff = new DefaultBackoff(() -> 0L);
        String inThirtySeconds = DateTimeFormatter.RFC_1123_DATE_TIME.format(NOW.plusSeconds(30)
                .atZone(ZoneOffset.UTC));

        assertEquals(Duration.ofSeconds(7), backoff.waitBeforeNext(Duration.ofSeconds(1), Duration.ofHours(1),
                answered(429, 0, "Retry-After", "7")));
        assertEquals(Duration.ofMinutes(2), backoff.waitBeforeNext(Duration.ofSeconds(1), Duration.ofSeconds(30),
                answered(429, 0, "Retry-After", "120")));
        assertEquals(Duration.ofSeconds(30), backoff.waitBeforeNext(Duration.ofSeconds(1), Duration.ofHours(1),
                answered(503, 0, "Retry-After", inThirtySeconds)));
        assertEquals(Duration.ofSeconds(1), backoff.waitBeforeNext(Duration.ofSeconds(1), Duration.ofHours(1),
                answered(500, 0, "Retry-After", "7")));
        for (String unusable : List.of("", "soon", "-5")) {
            assertEquals(Duration.ofSeconds(1), backoff.waitBeforeNext(Duration.ofSeconds(1), Duration.ofHours(1),
                    answered(429, 0, "Retry-After", unusable)), unusable);
        }
    }

    @Test
    void theDefaultRateLimitHookRetries429OnlyAndLeavesTheWaitToTheBackoff() {
        DefaultOnRateLimit hook = new DefaultOnRateLimit();

        assertEquals(RateLimitDecision.retryWithBackoff(), hook.decide(limit(Kind.SECONDARY, 429, 60, 0)));
        assertEquals(RateLimitDecision.retryWithBackoff(), hook.decide(limit(Kind.PRIMARY, 429, 3600, 0)));
        assertEquals(RateLimitDecision.giveUp(), hook.decide(limit(Kind.SECONDARY, 403, 60, 0)));
        assertEquals(RateLimitDecision.giveUp(), hook.decide(limit(Kind.PRIMARY, 403, 0, 0)));
    }

    @Test
    void rateLimitRetriesFollowTheRuleOfTheKind() {
        OnRateLimit hook = RetryPolicy.rateLimitRetries(RateLimitRule.noRetries(),
                RateLimitRule.retries(2, Duration.ofSeconds(5)));

        assertEquals(RateLimitDecision.giveUp(), hook.decide(limit(Kind.PRIMARY, 429, 1, 0)));
        assertEquals(RateLimitDecision.giveUp(), hook.decide(limit(Kind.PRIMARY, 403, 0, 0)));
        assertEquals(RateLimitDecision.retryAfter(Duration.ofSeconds(3)), hook.decide(limit(Kind.SECONDARY, 429, 3,
                0)));
        assertEquals(RateLimitDecision.retryAfter(Duration.ofSeconds(3)), hook.decide(limit(Kind.SECONDARY, 403, 3,
                1)));
        assertEquals(RateLimitDecision.retryAfter(Duration.ofSeconds(5)), hook.decide(limit(Kind.SECONDARY, 429, 5,
                0)));
        assertEquals(RateLimitDecision.retryWithBackoff(), hook.decide(limit(Kind.SECONDARY, 429, 0, 0)));
        assertEquals(RateLimitDecision.giveUp(), hook.decide(limit(Kind.SECONDARY, 429, 6, 0)));
        assertEquals(RateLimitDecision.giveUp(), hook.decide(limit(Kind.SECONDARY, 429, 0, 2)));
    }

    @Test
    void aRuleWithoutALongestWaitTakesAnyWait() {
        OnRateLimit hook = RetryPolicy.rateLimitRetries(RateLimitRule.retries(1), RateLimitRule.noRetries());

        assertEquals(RateLimitDecision.retryAfter(Duration.ofHours(1)), hook.decide(limit(Kind.PRIMARY, 429, 3600,
                0)));
    }

    static RateLimitedException limit(Kind kind, int status, long retryAfterSeconds, int retries) {
        return new RateLimitedException("rate limited.", null, new FailedResponse(status, Map.of(), new byte[0]),
                Set.of(), Optional.empty(), kind, Duration.ofSeconds(retryAfterSeconds), Optional.empty(), retries);
    }

    private static Attempt answered(int status, int number, String... headerNamesAndValues) {
        return Attempt.answered(REQUEST, number, NOW, status, headers(headerNamesAndValues), new byte[0]);
    }
}
