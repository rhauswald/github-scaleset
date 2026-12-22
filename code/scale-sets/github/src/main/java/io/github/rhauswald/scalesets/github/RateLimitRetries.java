package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.RateLimitedException;

import java.util.Objects;

// The hook RetryPolicy.rateLimitRetries builds (RateLimitRetries of the Go client): primary applies to a spent
// primary rate limit, secondary to any other; a rate-limited 403 counts as a 429 of the same kind. It retries while
// the rate-limited retries made so far are below the rule's maxRetries and GitHub's wait fits in its longestWait, and
// waits what GitHub asked for, or the Backoff when GitHub gave no wait.
record RateLimitRetries(RateLimitRule primary, RateLimitRule secondary) implements OnRateLimit {

    RateLimitRetries {
        Objects.requireNonNull(primary, "primary");
        Objects.requireNonNull(secondary, "secondary");
    }

    @Override
    public RateLimitDecision decide(RateLimitedException limit) {
        RateLimitRule rule = switch (limit.kind()) {
            case PRIMARY -> primary;
            case SECONDARY -> secondary;
        };
        if (limit.retries() >= rule.maxRetries()) {
            return RateLimitDecision.giveUp();
        }
        if (rule.longestWait().filter(longest -> limit.retryAfter().compareTo(longest) > 0).isPresent()) {
            return RateLimitDecision.giveUp();
        }
        return RateLimitDecision.retryAfter(limit.retryAfter());
    }
}
