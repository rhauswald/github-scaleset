package io.github.rhauswald.scalesets.github;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

// Limits the retries made for one kind of rate limit (RateLimitRule of the Go client); see
// RetryPolicy.rateLimitRetries.
//
// maxRetries limits the request's rate-limited retries when this kind is received; the count includes both kinds.
// Zero gives the rate-limited answer back at once. longestWait is the longest wait GitHub may ask for: a longer one is
// refused, not shortened. Empty means no limit. It does not limit the Backoff used when GitHub gave no usable wait.
public record RateLimitRule(int maxRetries, Optional<Duration> longestWait) {

    public RateLimitRule {
        Objects.requireNonNull(longestWait, "longestWait");
        if (maxRetries < 0) {
            throw new IllegalArgumentException("The number of rate-limited retries is not negative.");
        }
        if (longestWait.isPresent() && !longestWait.get().isPositive()) {
            throw new IllegalArgumentException("The longest wait for a rate limit is positive.");
        }
    }

    public static RateLimitRule noRetries() {
        return new RateLimitRule(0, Optional.empty());
    }

    public static RateLimitRule retries(int maxRetries) {
        return new RateLimitRule(maxRetries, Optional.empty());
    }

    public static RateLimitRule retries(int maxRetries, Duration longestWait) {
        return new RateLimitRule(maxRetries, Optional.of(longestWait));
    }
}
