package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.KnownFailure;
import io.github.rhauswald.scalesets.api.RequestFailedException;

import org.junit.jupiter.api.Test;

import javax.net.ssl.SSLHandshakeException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import static io.github.rhauswald.scalesets.github.FakeHttpClient.answering;
import static io.github.rhauswald.scalesets.github.FakeHttpClient.breakingBody;
import static io.github.rhauswald.scalesets.github.FakeHttpClient.failing;
import static io.github.rhauswald.scalesets.github.FakeHttpClient.stalling;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Follows the retry tests of http_client_test.go, common_client_test.go and request_retry_test.go of the Go client:
// the retry loop without rate limits, the longest time in all, and the window of each attempt.
class ExchangesTest {

    private static final HttpRequest REQUEST = HttpRequest.newBuilder(URI.create("https://actions.example/")).build();
    private static final Duration MILLISECOND = Duration.ofMillis(1);

    private final MadeUpClock clock = new MadeUpClock(Instant.parse("2026-01-02T15:04:05Z"));
    private final FakePause pause = new FakePause(clock);

    static RetryPolicy quick(int maxRetries) {
        return RetryPolicy.defaults().withMaxRetries(maxRetries).withWaits(MILLISECOND, MILLISECOND)
                .withBackoff(new DefaultBackoff(() -> 0L));
    }

    private Exchanges exchanges(FakeHttpClient http, RetryPolicy policy) {
        return new Exchanges(http, policy, clock, pause);
    }

    @Test
    void aServerErrorIsRetriedUntilTheAnswerIsGood() throws Exception {
        FakeHttpClient http = FakeHttpClient.scripted(answering(503, ""), answering(503, ""), answering(200, "ok"));

        Answer answer = exchanges(http, quick(4)).send(REQUEST, ForThisRequest.NOTHING);

        assertEquals(200, answer.status());
        assertEquals("ok", new String(answer.body(), StandardCharsets.UTF_8));
        assertEquals(3, http.attemptCount());
        assertEquals(List.of(MILLISECOND, MILLISECOND), pause.pauses());
    }

    @Test
    void theLastAnswerIsGivenBackOnceTheRetriesAreSpent() throws Exception {
        FakeHttpClient http = FakeHttpClient.scripted(answering(503, "unavailable"));

        Answer answer = exchanges(http, quick(3)).send(REQUEST, ForThisRequest.NOTHING);

        assertEquals(503, answer.status());
        assertEquals("unavailable", new String(answer.body(), StandardCharsets.UTF_8));
        assertEquals(4, http.attemptCount());
        assertEquals(0, answer.rateLimitedRetries());
    }

    @Test
    void noRetriesMeansOneAttempt() throws Exception {
        FakeHttpClient http = FakeHttpClient.scripted(answering(503, ""));

        Answer answer = exchanges(http, quick(0)).send(REQUEST, ForThisRequest.NOTHING);

        assertEquals(503, answer.status());
        assertEquals(1, http.attemptCount());
    }

    @Test
    void aRetrySendsTheSameBodyAgain() throws Exception {
        FakeHttpClient http = FakeHttpClient.scripted(answering(503, ""), answering(503, ""), answering(200, ""));
        HttpRequest post = HttpRequest.newBuilder(URI.create("https://actions.example/"))
                .POST(BodyPublishers.ofString("{\"hello\":\"world\"}")).build();

        exchanges(http, quick(3)).send(post, ForThisRequest.NOTHING);

        assertEquals(List.of("{\"hello\":\"world\"}", "{\"hello\":\"world\"}", "{\"hello\":\"world\"}"),
                http.sentBodies());
    }

    @Test
    void aRequestWhoseBodyCannotBeSentAgainIsNotRetried() throws Exception {
        FakeHttpClient http = FakeHttpClient.scripted(answering(503, ""));
        HttpRequest post = HttpRequest.newBuilder(URI.create("https://actions.example/"))
                .POST(BodyPublishers.fromPublisher(BodyPublishers.ofString("once"))).build();

        Answer answer = exchanges(http, quick(3)).send(post, ForThisRequest.NOTHING);

        assertEquals(503, answer.status());
        assertEquals(1, http.attemptCount());
    }

    @Test
    void aFailureToReachGitHubIsRetriedAndThenReported() {
        ConnectException refused = new ConnectException("connection refused");
        FakeHttpClient http = FakeHttpClient.scripted(failing(refused));

        RequestFailedException failure = assertThrows(RequestFailedException.class,
                () -> exchanges(http, quick(2)).send(REQUEST, ForThisRequest.NOTHING));

        assertEquals(3, http.attemptCount());
        assertEquals("request GET https://actions.example/ failed: failed to send request: connection refused.",
                failure.getMessage());
        assertSame(refused, failure.getCause());
        assertEquals(Optional.empty(), failure.response());
    }

    @Test
    void aCertificateThatCannotBeVerifiedIsNotRetried() {
        SSLHandshakeException unverified = new SSLHandshakeException("PKIX path building failed");
        unverified.initCause(new CertificateException("unable to find valid certification path"));
        FakeHttpClient http = FakeHttpClient.scripted(failing(unverified));

        assertThrows(RequestFailedException.class,
                () -> exchanges(http, quick(3)).send(REQUEST, ForThisRequest.NOTHING));

        assertEquals(1, http.attemptCount());
    }

    @Test
    void anInterruptionEndsTheRequestAtOnce() {
        FakeHttpClient http = FakeHttpClient.scripted(FakeHttpClient.answering(503, "",
                () -> Thread.currentThread().interrupt()));

        assertThrows(InterruptedException.class, () -> exchanges(http, quick(5)).send(REQUEST,
                ForThisRequest.NOTHING));

        assertEquals(1, http.attemptCount());
        assertEquals(List.of(), pause.pauses());
        assertFalse(Thread.interrupted());
    }

    @Test
    void anInterruptionDuringTheBackoffEndsTheRequest() {
        FakeHttpClient http = FakeHttpClient.scripted(answering(429, "{\"message\":\"rate limited\"}"));
        RetryPolicy policy = quick(2).withLongestTimeInAll(Duration.ofMinutes(1)).withBackoff((min, max, attempt) -> {
            Thread.currentThread().interrupt();
            return Duration.ofSeconds(1);
        });

        assertThrows(InterruptedException.class, () -> exchanges(http, policy).send(REQUEST, ForThisRequest.NOTHING));

        assertEquals(1, http.attemptCount());
        assertFalse(Thread.interrupted());
    }

    @Test
    void aWaitThatReachesTheEndOfTheLongestTimeIsNotTaken() throws Exception {
        FakeHttpClient http = FakeHttpClient.scripted(answering(503, "unavailable"));
        RetryPolicy policy = quick(2).withLongestTimeInAll(Duration.ofSeconds(1))
                .withBackoff((min, max, attempt) -> Duration.ofSeconds(1));

        Answer answer = exchanges(http, policy).send(REQUEST, ForThisRequest.NOTHING);

        assertEquals(503, answer.status());
        assertEquals("unavailable", new String(answer.body(), StandardCharsets.UTF_8));
        assertEquals(1, http.attemptCount());
        assertEquals(List.of(), pause.pauses());
    }

    @Test
    void aHugeWaitIsNotTakenEither() throws Exception {
        FakeHttpClient http = FakeHttpClient.scripted(answering(503, ""));
        RetryPolicy policy = quick(2).withLongestTimeInAll(Duration.ofMinutes(1))
                .withBackoff((min, max, attempt) -> Duration.ofSeconds(Long.MAX_VALUE));

        assertEquals(503, exchanges(http, policy).send(REQUEST, ForThisRequest.NOTHING).status());
    }

    @Test
    void aWaitWithinTheLongestTimeIsTaken() throws Exception {
        FakeHttpClient http = FakeHttpClient.scripted(answering(429, MadeUpAnswers.headerMap("Retry-After", "0"), ""),
                answering(200, ""));

        Answer answer = exchanges(http, quick(2).withLongestTimeInAll(Duration.ofSeconds(5)))
                .send(REQUEST, ForThisRequest.NOTHING);

        assertEquals(200, answer.status());
        assertEquals(2, http.attemptCount());
    }

    @Test
    void withoutALongestTimeEveryRetryIsUsed() throws Exception {
        FakeHttpClient http = FakeHttpClient.scripted(answering(503, ""));

        exchanges(http, quick(3).withBackoff((min, max, attempt) -> Duration.ofDays(1)))
                .send(REQUEST, ForThisRequest.NOTHING);

        assertEquals(4, http.attemptCount());
    }

    @Test
    void anAttemptCutOffByTheLongestTimeEndsTheRequestAsTimeSpent() {
        FakeHttpClient http = FakeHttpClient.scripted(
                FakeHttpClient.answering(503, "", () -> clock.advance(Duration.ofMillis(990))), stalling());
        RetryPolicy policy = quick(2).withLongestTimeInAll(Duration.ofSeconds(1));

        RequestFailedException failure = assertThrows(RequestFailedException.class,
                () -> exchanges(http, policy).send(REQUEST, ForThisRequest.NOTHING));

        assertTrue(failure.is(KnownFailure.RETRY_TIME_SPENT));
        assertTrue(failure.getMessage().contains("the longest time in all, PT1S, ran out"), failure.getMessage());
        assertEquals(2, http.attemptCount());
        assertTrue(http.everyStallCancelled());
    }

    @Test
    void anAttemptThatStallsIsRetriedWithAWindowOfItsOwn() throws Exception {
        FakeHttpClient http = FakeHttpClient.scripted(stalling(), stalling(), answering(200, "message"));

        Answer answer = exchanges(http, quick(2)).send(REQUEST,
                ForThisRequest.eachAttemptWithin(Duration.ofMillis(10)));

        assertEquals(200, answer.status());
        assertEquals(3, http.attemptCount());
        assertTrue(http.everyStallCancelled());
    }

    @Test
    void anAttemptThatStallsIsCutOffByTheClientsTimeoutAndRetriedAsGosHttpClientDoes() throws Exception {
        FakeHttpClient http = FakeHttpClient.scripted(stalling(), answering(200, "answer"));
        Exchanges withATimeout = new Exchanges(http, quick(2), clock, pause, Optional.of(Duration.ofMillis(10)));

        Answer answer = withATimeout.send(REQUEST, ForThisRequest.NOTHING);

        assertEquals(200, answer.status());
        assertEquals(2, http.attemptCount());
        assertTrue(http.everyStallCancelled());
    }

    @Test
    void theLongestTimeStillBoundsAttemptsWithWindowsOfTheirOwn() {
        FakeHttpClient http = FakeHttpClient.scripted(
                FakeHttpClient.answering(503, "", () -> clock.advance(Duration.ofMillis(990))), stalling());
        RetryPolicy policy = quick(2).withLongestTimeInAll(Duration.ofSeconds(1));

        RequestFailedException failure = assertThrows(RequestFailedException.class, () -> exchanges(http, policy)
                .send(REQUEST, ForThisRequest.eachAttemptWithin(Duration.ofMinutes(2))));

        assertTrue(failure.is(KnownFailure.RETRY_TIME_SPENT));
        assertEquals(2, http.attemptCount());
    }

    @Test
    void aBodyThatFailsToArriveIsNotRetriedWithoutAWindow() {
        FakeHttpClient http = FakeHttpClient.scripted(breakingBody(200, new ConnectException("connection reset")));
        HttpRequest post = HttpRequest.newBuilder(URI.create("https://actions.example/"))
                .POST(BodyPublishers.ofString("{}")).build();

        RequestFailedException failure = assertThrows(RequestFailedException.class,
                () -> exchanges(http, quick(2)).send(post, ForThisRequest.NOTHING));

        assertEquals(1, http.attemptCount());
        assertTrue(failure.getMessage().contains("failed to read the response body: connection reset"),
                failure.getMessage());
        assertEquals(200, failure.response().orElseThrow().status());
    }

    @Test
    void aBodyThatFailsToArriveIsRetriedWithAWindow() throws Exception {
        FakeHttpClient http = FakeHttpClient.scripted(breakingBody(200, new ConnectException("connection reset")),
                answering(200, "message"));

        Answer answer = exchanges(http, quick(2)).send(REQUEST,
                ForThisRequest.eachAttemptWithin(Duration.ofMinutes(1)));

        assertEquals(200, answer.status());
        assertEquals(2, http.attemptCount());
    }

    @Test
    void aBodyThatFailsToArriveKeepsTheStatusOfItsAnswer() {
        FakeHttpClient http = FakeHttpClient.scripted(breakingBody(404, new ConnectException("connection reset")));

        RequestFailedException failure = assertThrows(RequestFailedException.class, () -> exchanges(http, quick(0))
                .send(REQUEST, ForThisRequest.eachAttemptWithin(Duration.ofMinutes(1))));

        assertTrue(failure.is(KnownFailure.NOT_FOUND));
    }

    @Test
    void aRequestCanAlsoRetryStatusesThePolicyDoesNot() throws Exception {
        for (int status : List.of(401, 403)) {
            FakeHttpClient http = FakeHttpClient.scripted(answering(status, ""), answering(200, ""));

            Answer answer = exchanges(http, quick(2)).send(REQUEST, ForThisRequest.alsoRetrying(401, 403));

            assertEquals(200, answer.status());
            assertEquals(2, http.attemptCount());
        }
    }

    @Test
    void statusesAlsoRetriedStayWithinTheRetries() throws Exception {
        FakeHttpClient http = FakeHttpClient.scripted(answering(401, ""));

        Answer answer = exchanges(http, quick(0)).send(REQUEST, ForThisRequest.alsoRetrying(401, 403));

        assertEquals(401, answer.status());
        assertEquals(1, http.attemptCount());
    }

    @Test
    void thePolicyOfOneViewDoesNotChangeAnother() throws Exception {
        FakeHttpClient http = FakeHttpClient.scripted(answering(503, ""));
        Exchanges shared = exchanges(http, quick(3));

        Exchanges once = shared.withPolicy(quick(0));
        once.send(REQUEST, ForThisRequest.NOTHING);
        shared.send(REQUEST, ForThisRequest.NOTHING);

        assertEquals(0, once.policy().maxRetries());
        assertEquals(3, shared.policy().maxRetries());
        assertSame(http, once.http());
        assertEquals(5, http.attemptCount());
    }

    @Test
    void theHooksSeeEachAttemptWithItsNumber() throws Exception {
        FakeHttpClient http = FakeHttpClient.scripted(answering(500, "a"), failing(new ConnectException("reset")),
                answering(502, "c"));
        List<String> seen = new CopyOnWriteArrayList<>();
        RetryPolicy policy = quick(2).withBackoff((min, max, attempt) -> {
            seen.add(attempt.number() + ":" + attempt.status() + ":" + attempt.failure().isPresent());
            return MILLISECOND;
        });

        exchanges(http, policy).send(REQUEST, ForThisRequest.NOTHING);

        assertEquals(List.of("0:OptionalInt[500]:false", "1:OptionalInt.empty:true"), seen);
    }

    @Test
    void theAnswerKeepsTheRawBodyAndGivesItWithoutAByteOrderMark() throws Exception {
        FakeHttpClient http = FakeHttpClient.scripted(answering(200, "\uFEFF{\"count\":1}"));

        Answer answer = exchanges(http, quick(0)).send(REQUEST, ForThisRequest.NOTHING);

        assertArrayEquals("{\"count\":1}".getBytes(StandardCharsets.UTF_8), answer.body());
        assertEquals(3 + answer.body().length, answer.rawBody().length);
    }
}
