package io.github.rhauswald.scalesets.api;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

// GitHub refused a request because of a rate limit: a 429, or a 403 with Retry-After, X-RateLimit-Remaining: 0 or a
// message about a secondary rate limit.
public final class RateLimitedException extends RequestFailedException {

    public enum Kind {
        // X-RateLimit-Remaining: 0, without a message about a secondary limit.
        PRIMARY,
        // Every other rate limit.
        SECONDARY
    }

    private final Kind kind;
    private final int status;
    private final Duration retryAfter;
    private final Optional<Instant> reset;
    private final int retries;

    public RateLimitedException(String message, Throwable cause, FailedResponse response,
                                Set<KnownFailure> knownFailures, Optional<ActionsException> actionsException,
                                Kind kind, Duration retryAfter, Optional<Instant> reset, int retries) {
        super(message, cause, Optional.of(response), knownFailures, actionsException);
        this.kind = Objects.requireNonNull(kind, "kind");
        this.status = response.status();
        this.retryAfter = Objects.requireNonNull(retryAfter, "retryAfter");
        this.reset = Objects.requireNonNull(reset, "reset");
        this.retries = retries;
    }

    public Kind kind() {
        return kind;
    }

    public int status() {
        return status;
    }

    // From Retry-After, else from X-RateLimit-Reset when the quota is spent. Zero when GitHub gave no usable wait:
    // a program that comes back later picks its own, for a secondary limit at least a minute.
    public Duration retryAfter() {
        return retryAfter;
    }

    // When the rate limit's window starts again, from X-RateLimit-Reset.
    public Optional<Instant> reset() {
        return reset;
    }

    // How many rate-limited retries the client made for this request before this answer, of either kind.
    public int retries() {
        return retries;
    }
}
