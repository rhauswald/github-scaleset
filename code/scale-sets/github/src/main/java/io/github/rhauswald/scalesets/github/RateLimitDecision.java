package io.github.rhauswald.scalesets.github;

import java.time.Duration;
import java.util.Objects;

// What OnRateLimit decided: retry or not, and how long to wait first. A retry with a zero wait takes its wait from the
// policy's Backoff.
public record RateLimitDecision(boolean retry, Duration waitFirst) {

    public RateLimitDecision {
        Objects.requireNonNull(waitFirst, "waitFirst");
        if (waitFirst.isNegative()) {
            throw new IllegalArgumentException("The wait before a retry is not negative.");
        }
        if (!retry && !waitFirst.isZero()) {
            throw new IllegalArgumentException("A decision not to retry has no wait.");
        }
    }

    public static RateLimitDecision giveUp() {
        return new RateLimitDecision(false, Duration.ZERO);
    }

    public static RateLimitDecision retryAfter(Duration wait) {
        return new RateLimitDecision(true, wait);
    }

    public static RateLimitDecision retryWithBackoff() {
        return new RateLimitDecision(true, Duration.ZERO);
    }
}
