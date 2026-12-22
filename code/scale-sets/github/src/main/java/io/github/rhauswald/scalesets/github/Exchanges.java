package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.KnownFailure;
import io.github.rhauswald.scalesets.api.RateLimitedException;
import io.github.rhauswald.scalesets.api.RequestFailedException;

import java.io.IOException;
import java.lang.System.Logger.Level;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

// Sends requests through the program's HttpClient and retries them under a RetryPolicy (the retry loop of
// common_client.go and http_client.go of the Go client). Shared by the client and its message sessions; keeps no
// state per request: each request works on its own copy of the policy.
final class Exchanges {

    private static final System.Logger LOG = System.getLogger(Exchanges.class.getName());

    private final HttpClient http;
    private final RetryPolicy policy;
    private final Clock clock;
    private final Pause pause;
    // The window of every attempt that has none of its own, as the Timeout of Go's http.Client: the JDK's HttpClient
    // has no such limit, so the connection this library builds itself sets one here.
    private final Optional<Duration> eachAttemptWithin;

    Exchanges(HttpClient http, RetryPolicy policy, Clock clock) {
        this(http, policy, clock, Pause.SLEEPING, Optional.empty());
    }

    Exchanges(HttpClient http, RetryPolicy policy, Clock clock, Pause pause) {
        this(http, policy, clock, pause, Optional.empty());
    }

    Exchanges(HttpClient http, RetryPolicy policy, Clock clock, Pause pause, Optional<Duration> eachAttemptWithin) {
        this.http = Objects.requireNonNull(http, "http");
        this.policy = Objects.requireNonNull(policy, "policy");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.pause = Objects.requireNonNull(pause, "pause");
        this.eachAttemptWithin = Objects.requireNonNull(eachAttemptWithin, "eachAttemptWithin");
    }

    Exchanges withPolicy(RetryPolicy newPolicy) {
        return new Exchanges(http, newPolicy, clock, pause, eachAttemptWithin);
    }

    RetryPolicy policy() {
        return policy;
    }

    HttpClient http() {
        return http;
    }

    // Returns the last answer, whatever its status, once the policy says to stop retrying. Throws
    // RequestFailedException when no answer came (GitHub not reached, an attempt or the whole time ran out) or its
    // body could not be read, and InterruptedException when the thread is interrupted, also while waiting between
    // attempts.
    Answer send(HttpRequest request, ForThisRequest forThisRequest) throws IOException, InterruptedException {
        RetryPolicy applied = AlsoRetriedStatuses.applied(policy, forThisRequest.alsoRetriedStatuses());
        Optional<Duration> attemptTimeout = forThisRequest.attemptTimeout();
        Optional<Duration> window = attemptTimeout.or(() -> eachAttemptWithin);
        Optional<Instant> end = applied.longestTimeInAll().map(clock.instant()::plus);
        boolean replayable = Attempts.replayable(request);
        Attempts attempts = new Attempts(http, clock);
        int rateLimitedRetries = 0;
        for (int number = 0; ; number++) {
            Optional<Duration> left = end.map(last -> Duration.between(clock.instant(), last));
            if (left.isPresent() && !left.get().isPositive()) {
                throw timeSpent(request, applied, null);
            }
            boolean budgetBinds = left.isPresent()
                    && (window.isEmpty() || left.get().compareTo(window.get()) < 0);
            MadeAttempt made = attempts.make(request, number, budgetBinds ? left : window);
            Attempt attempt = made.attempt();
            if (budgetBinds && attempt.failure().orElse(null) instanceof AttemptRanOutOfTimeException cutOff) {
                throw timeSpent(request, applied, cutOff);
            }
            stopIfInterrupted(request);
            Optional<RateLimitedException> limit = made.rateLimit(rateLimitedRetries);
            Duration wait;
            if (limit.isPresent()) {
                // Rate-limited answers are decided by onRateLimit alone.
                if (number >= applied.maxRetries() || !replayable) {
                    return made.last(rateLimitedRetries);
                }
                RateLimitDecision decision = applied.onRateLimit().decide(limit.get());
                stopIfInterrupted(request);
                if (!decision.retry()) {
                    LOG.log(Level.DEBUG, () -> "Not retrying " + described(request, attempt)
                            + ": the rate limit hook declined (" + limit.get().kind() + ", retry after "
                            + limit.get().retryAfter() + ", " + limit.get().retries() + " rate-limited retries).");
                    return made.last(rateLimitedRetries);
                }
                wait = decision.waitFirst().isZero()
                        ? applied.backoff().waitBeforeNext(applied.waitMin(), applied.waitMax(), attempt)
                        : decision.waitFirst();
            } else {
                // The hook sees a body that failed to arrive only when the attempt had its own window, so that a
                // stalled poll is retried like any failure to reach GitHub.
                boolean retry = applied.whetherToRetry()
                        .retry(attemptTimeout.isPresent() ? attempt : attempt.withoutBodyFailure());
                stopIfInterrupted(request);
                if (!retry || number >= applied.maxRetries() || !replayable) {
                    return made.last(rateLimitedRetries);
                }
                wait = applied.backoff().waitBeforeNext(applied.waitMin(), applied.waitMax(), attempt);
            }
            // A wait that reaches or passes the end of the longest time in all would only end in running out of
            // time, losing the answer that says why the request failed. Give that answer back now instead.
            Duration chosen = wait;
            if (end.isPresent() && wait.compareTo(Duration.between(clock.instant(), end.get())) >= 0) {
                LOG.log(Level.DEBUG, () -> "Not retrying " + described(request, attempt) + ": waiting " + chosen
                        + " reaches or passes the end of the longest time in all.");
                return made.last(rateLimitedRetries);
            }
            LOG.log(Level.DEBUG, () -> "Retrying " + described(request, attempt) + " in " + chosen + ".");
            pause.pause(wait);
            if (limit.isPresent()) {
                rateLimitedRetries++;
            }
        }
    }

    private RequestFailedException timeSpent(HttpRequest request, RetryPolicy applied, IOException cutOff) {
        return Failures.of(request, Optional.empty(), "the longest time in all, "
                + applied.longestTimeInAll().orElseThrow() + ", ran out: failed to send request", cutOff,
                Set.of(KnownFailure.RETRY_TIME_SPENT));
    }

    private static void stopIfInterrupted(HttpRequest request) throws InterruptedException {
        if (Thread.interrupted()) {
            throw new InterruptedException("Interrupted while sending " + request.method() + " "
                    + Failures.redacted(request.uri()) + ".");
        }
    }

    private static String described(HttpRequest request, Attempt attempt) {
        return request.method() + " " + Failures.redacted(request.uri()) + " after attempt " + (attempt.number() + 1);
    }
}
