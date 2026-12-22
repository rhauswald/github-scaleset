package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.RateLimitedException;
import io.github.rhauswald.scalesets.api.RateLimitedException.Kind;
import io.github.rhauswald.scalesets.api.RequestFailedException;

import org.junit.jupiter.api.Test;

import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static io.github.rhauswald.scalesets.github.MadeUpAnswers.headerMap;
import static io.github.rhauswald.scalesets.github.ExchangesTest.quick;
import static io.github.rhauswald.scalesets.github.FakeHttpClient.answering;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

// Follows rate_limit_retry_test.go and the rate limit parts of rate_limit_test.go and url_redaction_test.go of the Go
// client: how the retry loop treats rate-limited answers.
class RateLimitedRetriesTest {

    private static final HttpRequest JIT = HttpRequest.newBuilder(URI.create("http://example.com/generatejitconfig"))
            .POST(BodyPublishers.noBody()).build();
    private static final String RATE_LIMITED = "{\"message\":\"rate limited\"}";
    private static final Instant NOW = Instant.parse("2026-01-02T15:04:05Z");
    private static final Duration MILLISECOND = Duration.ofMillis(1);

    private final MadeUpClock clock = new MadeUpClock(NOW);
    private final FakePause pause = new FakePause(clock);

    private static FakeHttpClient.Step limited(int status, String... headerNamesAndValues) {
        Map<String, List<String>> headers = headerMap(headerNamesAndValues);
        headers.put("Content-Type", List.of("application/json"));
        return answering(status, headers, RATE_LIMITED);
    }

    // Sends the request and builds the exception an endpoint builds for an answer that is not 2xx.
    private RateLimitedException rateLimited(FakeHttpClient http, RetryPolicy policy, ForThisRequest forThisRequest)
            throws Exception {
        Answer answer = new Exchanges(http, policy, clock, pause).send(JIT, forThisRequest);
        return assertInstanceOf(RateLimitedException.class, Failures.of(JIT, Optional.of(answer),
                "unexpected status code: " + answer.status(), null, Set.of()));
    }

    @Test
    void a429IsRetriedUpToTheRetriesAndTheAnswerCountsThem() throws Exception {
        FakeHttpClient http = FakeHttpClient.scripted(limited(429, "Retry-After", "0"));

        RateLimitedException limit = rateLimited(http, quick(3), ForThisRequest.NOTHING);

        assertEquals(4, http.attemptCount());
        assertEquals(3, limit.retries());
        assertEquals(429, limit.status());
        assertTrue(limit.getMessage().contains("rate limited"));
    }

    @Test
    void a429WaitsForTheWholeRetryAfter() throws Exception {
        FakeHttpClient http = FakeHttpClient.scripted(limited(429, "Retry-After", "1"));

        RateLimitedException limit = rateLimited(http, quick(1), ForThisRequest.NOTHING);

        assertEquals(List.of(Duration.ofSeconds(1)), pause.pauses());
        assertEquals(2, http.attemptCount());
        assertEquals(1, limit.retries());
    }

    @Test
    void a429WithoutRetryAfterWaitsTheBackoff() throws Exception {
        FakeHttpClient http = FakeHttpClient.scripted(limited(429));
        List<Integer> numbers = new CopyOnWriteArrayList<>();
        RetryPolicy policy = quick(2).withBackoff((min, max, attempt) -> {
            numbers.add(attempt.number());
            assertEquals(429, attempt.status().orElseThrow());
            return MILLISECOND;
        });

        RateLimitedException limit = rateLimited(http, policy, ForThisRequest.NOTHING);

        assertEquals(3, http.attemptCount());
        assertEquals(List.of(0, 1), numbers);
        assertEquals(2, limit.retries());
    }

    @Test
    void aPrimary429WithOnlyAResetWaitsTheBackoffNotTheReset() throws Exception {
        FakeHttpClient http = FakeHttpClient.scripted(limited(429, "X-RateLimit-Remaining", "0",
                "X-RateLimit-Reset", String.valueOf(NOW.plusSeconds(3600).getEpochSecond())));

        RateLimitedException limit = rateLimited(http, quick(2), ForThisRequest.NOTHING);

        assertEquals(List.of(MILLISECOND, MILLISECOND), pause.pauses());
        assertEquals(Kind.PRIMARY, limit.kind());
        assertEquals(2, limit.retries());
    }

    @Test
    void aRateLimited403IsNotRetriedByDefault() throws Exception {
        for (String[] headers : List.of(new String[]{"X-RateLimit-Remaining", "0"},
                new String[]{"Retry-After", "0"})) {
            FakeHttpClient http = FakeHttpClient.scripted(limited(403, headers));

            RateLimitedException limit = rateLimited(http, quick(3), ForThisRequest.NOTHING);

            assertEquals(1, http.attemptCount());
            assertEquals(0, limit.retries());
            assertEquals(403, limit.status());
        }
    }

    @Test
    void onlyRateLimitedRetriesAreCounted() throws Exception {
        FakeHttpClient http = FakeHttpClient.scripted(answering(503, ""), limited(429, "Retry-After", "0"));

        RateLimitedException limit = rateLimited(http, quick(2), ForThisRequest.NOTHING);

        assertEquals(3, http.attemptCount());
        assertEquals(1, limit.retries());
    }

    @Test
    void theAdminConnectionRetriesARateLimited403WithTheBackoff() throws Exception {
        FakeHttpClient http = FakeHttpClient.scripted(answering(403, headerMap("Retry-After", "60"), ""),
                answering(403, headerMap("Retry-After", "60"), ""), answering(200, ""));

        Answer answer = new Exchanges(http, quick(4), clock, pause).send(JIT, ForThisRequest.alsoRetrying(401, 403));

        assertEquals(200, answer.status());
        assertEquals(3, http.attemptCount());
        assertEquals(List.of(MILLISECOND, MILLISECOND), pause.pauses());
    }

    @Test
    void theAdminConnectionSpendsItsRetriesOnAPrimary403() throws Exception {
        FakeHttpClient http = FakeHttpClient.scripted(limited(403, "X-RateLimit-Remaining", "0"));

        RateLimitedException limit = rateLimited(http, quick(2), ForThisRequest.alsoRetrying(401, 403));

        assertEquals(3, http.attemptCount());
        assertEquals(2, limit.retries());
    }

    @Test
    void theAdminConnectionStillRetriesAPlain401And403() throws Exception {
        for (int status : List.of(401, 403)) {
            FakeHttpClient http = FakeHttpClient.scripted(answering(status, RATE_LIMITED));

            Answer answer = new Exchanges(http, quick(2), clock, pause).send(JIT,
                    ForThisRequest.alsoRetrying(401, 403));

            assertEquals(3, http.attemptCount());
            assertFalse(Failures.of(JIT, answer, "unexpected status") instanceof RateLimitedException);
        }
    }

    @Test
    void aRateLimitHookTheCallerSetDecidesForTheAdminConnectionToo() throws Exception {
        FakeHttpClient http = FakeHttpClient.scripted(limited(403, "X-RateLimit-Remaining", "0"));
        RetryPolicy policy = quick(4).withOnRateLimit(RetryPolicy.rateLimitRetries(RateLimitRule.noRetries(),
                RateLimitRule.noRetries()));

        RateLimitedException limit = rateLimited(http, policy, ForThisRequest.alsoRetrying(401, 403));

        assertEquals(1, http.attemptCount());
        assertEquals(0, limit.retries());
    }

    @Test
    void aHookThatDeclinesGivesTheAnswerBackAtOnce() throws Exception {
        FakeHttpClient http = FakeHttpClient.scripted(limited(429, "Retry-After", "30"));
        AtomicInteger asked = new AtomicInteger();
        RetryPolicy policy = quick(4).withOnRateLimit(limit -> {
            asked.incrementAndGet();
            assertEquals(Duration.ofSeconds(30), limit.retryAfter());
            assertEquals(0, limit.retries());
            assertTrue(limit.getMessage().contains("POST http://example.com/generatejitconfig"));
            return RateLimitDecision.giveUp();
        });

        RateLimitedException limit = rateLimited(http, policy, ForThisRequest.NOTHING);

        assertEquals(1, http.attemptCount());
        assertEquals(1, asked.get());
        assertEquals(List.of(), pause.pauses());
        assertEquals(0, limit.retries());
    }

    @Test
    void theHookReplacesWhetherToRetryAndTheBackoff() throws Exception {
        FakeHttpClient http = FakeHttpClient.scripted(limited(403, "Retry-After", "0"));
        List<Integer> seen = new CopyOnWriteArrayList<>();
        RetryPolicy policy = quick(2)
                .withWhetherToRetry(attempt -> fail("WhetherToRetry must not see a rate-limited answer."))
                .withBackoff((min, max, attempt) -> fail("The backoff must not run when the hook picks a wait."))
                .withOnRateLimit(limit -> {
                    seen.add(limit.retries());
                    return RateLimitDecision.retryAfter(MILLISECOND);
                });

        RateLimitedException limit = rateLimited(http, policy, ForThisRequest.NOTHING);

        assertEquals(3, http.attemptCount());
        assertEquals(List.of(0, 1), seen);
        assertEquals(2, limit.retries());
    }

    @Test
    void aRetryWithoutAWaitTakesTheBackoff() throws Exception {
        FakeHttpClient http = FakeHttpClient.scripted(limited(429));
        AtomicInteger backoffs = new AtomicInteger();
        RetryPolicy policy = quick(1).withOnRateLimit(limit -> RateLimitDecision.retryWithBackoff())
                .withBackoff((min, max, attempt) -> {
                    backoffs.incrementAndGet();
                    return MILLISECOND;
                });

        rateLimited(http, policy, ForThisRequest.NOTHING);

        assertEquals(2, http.attemptCount());
        assertEquals(1, backoffs.get());
    }

    @Test
    void anInterruptionComesBeforeTheHook() {
        FakeHttpClient http = FakeHttpClient.scripted(FakeHttpClient.answering(429, "",
                () -> Thread.currentThread().interrupt()));
        RetryPolicy policy = quick(3).withOnRateLimit(limit -> fail("The hook must not run once interrupted."));

        assertThrows(InterruptedException.class,
                () -> new Exchanges(http, policy, clock, pause).send(JIT, ForThisRequest.NOTHING));

        assertEquals(1, http.attemptCount());
        assertFalse(Thread.interrupted());
    }

    @Test
    void aHookWaitBeyondTheLongestTimeGivesTheAnswerBack() throws Exception {
        FakeHttpClient http = FakeHttpClient.scripted(limited(429));
        RetryPolicy policy = quick(1).withLongestTimeInAll(Duration.ofMinutes(1))
                .withOnRateLimit(limit -> RateLimitDecision.retryAfter(Duration.ofHours(1)));

        RateLimitedException limit = rateLimited(http, policy, ForThisRequest.NOTHING);

        assertEquals(1, http.attemptCount());
        assertEquals(0, limit.retries());
        assertEquals(List.of(), pause.pauses());
    }

    @Test
    void rateLimitRetriesGiveAPrimaryLimitBackAtOnceWithTheWaitUntilTheReset() throws Exception {
        FakeHttpClient http = FakeHttpClient.scripted(limited(429, "X-RateLimit-Remaining", "0",
                "X-RateLimit-Reset", String.valueOf(NOW.plusSeconds(3600).getEpochSecond())));

        RateLimitedException limit = rateLimited(http, arc(), ForThisRequest.NOTHING);

        assertEquals(1, http.attemptCount());
        assertEquals(Kind.PRIMARY, limit.kind());
        assertEquals(0, limit.retries());
        assertEquals(Duration.ofHours(1), limit.retryAfter());
    }

    @Test
    void rateLimitRetriesRetryASecondaryLimitTwiceWhetherA429OrA403() throws Exception {
        for (int status : List.of(429, 403)) {
            FakeHttpClient http = FakeHttpClient.scripted(limited(status, "Retry-After", "0"));

            RateLimitedException limit = rateLimited(http, arc(), ForThisRequest.NOTHING);

            assertEquals(3, http.attemptCount());
            assertEquals(Kind.SECONDARY, limit.kind());
            assertEquals(status, limit.status());
            assertEquals(2, limit.retries());
        }
    }

    @Test
    void rateLimitRetriesGiveUpOnAWaitBeyondTheRuleWithoutWaiting() throws Exception {
        FakeHttpClient http = FakeHttpClient.scripted(limited(429, "Retry-After", "60"));

        RateLimitedException limit = rateLimited(http, arc(), ForThisRequest.NOTHING);

        assertEquals(1, http.attemptCount());
        assertEquals(List.of(), pause.pauses());
        assertEquals(Duration.ofMinutes(1), limit.retryAfter());
    }

    @Test
    void theRuleFollowsTheKind() throws Exception {
        RetryPolicy policy = arc().withOnRateLimit(RetryPolicy.rateLimitRetries(RateLimitRule.retries(1),
                RateLimitRule.noRetries()));
        FakeHttpClient primary = FakeHttpClient.scripted(limited(429, "X-RateLimit-Remaining", "0"));
        FakeHttpClient secondary = FakeHttpClient.scripted(limited(429, "X-RateLimit-Remaining", "10"));

        RateLimitedException primaryLimit = rateLimited(primary, policy, ForThisRequest.NOTHING);
        RateLimitedException secondaryLimit = rateLimited(secondary, policy, ForThisRequest.NOTHING);

        assertEquals(2, primary.attemptCount());
        assertEquals(1, primaryLimit.retries());
        assertEquals(1, secondary.attemptCount());
        assertEquals(0, secondaryLimit.retries());
    }

    @Test
    void theHookSeesASecondaryLimitFromTheMessageOfTheBody() throws Exception {
        String secondary = "You have exceeded a secondary rate limit.";
        List<FakeHttpClient.Step> answers = List.of(
                answering(403, headerMap("Content-Type", "application/json"), "{\"message\":\"" + secondary + "\"}"),
                answering(403, headerMap("Content-Type", "text/plain"), secondary),
                answering(403, headerMap("Content-Type", "application/json", "X-RateLimit-Remaining", "0"),
                        "{\"message\":\"" + secondary + "\"}"),
                answering(429, headerMap("Content-Type", "application/json", "X-RateLimit-Remaining", "0"),
                        "{\"message\":\"" + secondary + "\"}"),
                answering(403, headerMap("Content-Type", "application/json"),
                        "\uFEFF{\"message\":\"" + secondary + "\"}"));
        for (FakeHttpClient.Step answer : answers) {
            FakeHttpClient http = FakeHttpClient.scripted(answer);
            List<Integer> seen = new CopyOnWriteArrayList<>();
            RetryPolicy policy = quick(3).withOnRateLimit(limit -> {
                assertEquals(Kind.SECONDARY, limit.kind());
                seen.add(limit.retries());
                return limit.retries() < 1 ? RateLimitDecision.retryAfter(Duration.ofNanos(1))
                        : RateLimitDecision.giveUp();
            });

            RateLimitedException limit = rateLimited(http, policy, ForThisRequest.NOTHING);

            assertEquals(2, http.attemptCount());
            assertEquals(List.of(0, 1), seen);
            assertEquals(1, limit.retries());
        }
    }

    @Test
    void aRateLimitWhoseBodyFailsToArriveIsToldByItsStatus() {
        FakeHttpClient http = FakeHttpClient.scripted(FakeHttpClient.breakingBody(429,
                new ConnectException("connection reset")));

        RequestFailedException failure = assertThrows(RequestFailedException.class,
                () -> new Exchanges(http, quick(1), clock, pause).send(JIT, ForThisRequest.NOTHING));

        RateLimitedException limit = assertInstanceOf(RateLimitedException.class, failure);
        assertEquals(2, http.attemptCount());
        assertEquals(1, limit.retries());
        assertTrue(limit.getMessage().contains("failed to read the response body"), limit.getMessage());
    }

    private static RetryPolicy arc() {
        return quick(4).withOnRateLimit(RetryPolicy.rateLimitRetries(RateLimitRule.noRetries(),
                RateLimitRule.retries(2, Duration.ofSeconds(5))));
    }
}
