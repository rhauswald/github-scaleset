package io.github.rhauswald.scalesets.github;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

// How the client retries a request (RetryConfig of the Go client). The policy belongs to the client, not to the
// HttpClient, so that it can differ per request without changing anything shared.
//
// maxRetries is the number of retries after the first attempt; zero disables retries. waitMin is the base delay
// between attempts; waitMax caps the delay DefaultBackoff computes, but not a Retry-After GitHub sends, which it
// honours in full. A custom Backoff receives both and decides whether to respect them.
//
// longestTimeInAll is the time a request may take in all, measured from the start of its first attempt and covering
// the attempts, the waits between them and the read of the last answer's body. Empty means no limit. An attempt cut
// off by it ends the request with a RequestFailedException that is RETRY_TIME_SPENT. When the next wait alone would
// reach or pass its end, the client stops retrying and gives back the last answer without waiting.
//
// whetherToRetry decides attempts that were not rate-limited; backoff gives the wait before the next attempt;
// onRateLimit decides rate-limited answers instead of both (see OnRateLimit).
public record RetryPolicy(int maxRetries, Duration waitMin, Duration waitMax, Optional<Duration> longestTimeInAll,
                          WhetherToRetry whetherToRetry, Backoff backoff, OnRateLimit onRateLimit) {

    public RetryPolicy {
        Objects.requireNonNull(waitMin, "waitMin");
        Objects.requireNonNull(waitMax, "waitMax");
        Objects.requireNonNull(longestTimeInAll, "longestTimeInAll");
        Objects.requireNonNull(whetherToRetry, "whetherToRetry");
        Objects.requireNonNull(backoff, "backoff");
        Objects.requireNonNull(onRateLimit, "onRateLimit");
        if (maxRetries < 0) {
            throw new IllegalArgumentException("The number of retries is not negative.");
        }
        if (!waitMin.isPositive() || !waitMax.isPositive()) {
            throw new IllegalArgumentException("The waits between attempts are positive.");
        }
        if (longestTimeInAll.isPresent() && !longestTimeInAll.get().isPositive()) {
            throw new IllegalArgumentException("The longest time in all is positive.");
        }
    }

    // Four retries, waits from one to thirty seconds, no longest time in all, and the default hooks.
    public static RetryPolicy defaults() {
        return new RetryPolicy(4, Duration.ofSeconds(1), Duration.ofSeconds(30), Optional.empty(),
                new DefaultShouldRetry(), new DefaultBackoff(), new DefaultOnRateLimit());
    }

    // An OnRateLimit for callers that would rather give up quickly and come back later than block: it can give a
    // spent primary limit back at once, absorb short secondary limits in place, and leave the rest to the caller,
    // who comes back after the exception's retryAfter (see RateLimitRetries).
    public static OnRateLimit rateLimitRetries(RateLimitRule primary, RateLimitRule secondary) {
        return new RateLimitRetries(primary, secondary);
    }

    public RetryPolicy withMaxRetries(int newMaxRetries) {
        return new RetryPolicy(newMaxRetries, waitMin, waitMax, longestTimeInAll, whetherToRetry, backoff,
                onRateLimit);
    }

    public RetryPolicy withWaitMin(Duration newWaitMin) {
        return new RetryPolicy(maxRetries, newWaitMin, waitMax, longestTimeInAll, whetherToRetry, backoff,
                onRateLimit);
    }

    public RetryPolicy withWaitMax(Duration newWaitMax) {
        return new RetryPolicy(maxRetries, waitMin, newWaitMax, longestTimeInAll, whetherToRetry, backoff,
                onRateLimit);
    }

    public RetryPolicy withLongestTimeInAll(Duration newLongestTimeInAll) {
        return new RetryPolicy(maxRetries, waitMin, waitMax, Optional.of(newLongestTimeInAll), whetherToRetry,
                backoff, onRateLimit);
    }

    public RetryPolicy withoutLongestTimeInAll() {
        return new RetryPolicy(maxRetries, waitMin, waitMax, Optional.empty(), whetherToRetry, backoff, onRateLimit);
    }

    public RetryPolicy withWhetherToRetry(WhetherToRetry newWhetherToRetry) {
        return new RetryPolicy(maxRetries, waitMin, waitMax, longestTimeInAll, newWhetherToRetry, backoff,
                onRateLimit);
    }

    public RetryPolicy withWaits(Duration newWaitMin, Duration newWaitMax) {
        return withWaitMin(newWaitMin).withWaitMax(newWaitMax);
    }

    public RetryPolicy withBackoff(Backoff newBackoff) {
        return new RetryPolicy(maxRetries, waitMin, waitMax, longestTimeInAll, whetherToRetry, newBackoff,
                onRateLimit);
    }

    public RetryPolicy withOnRateLimit(OnRateLimit newOnRateLimit) {
        return new RetryPolicy(maxRetries, waitMin, waitMax, longestTimeInAll, whetherToRetry, backoff,
                newOnRateLimit);
    }
}
