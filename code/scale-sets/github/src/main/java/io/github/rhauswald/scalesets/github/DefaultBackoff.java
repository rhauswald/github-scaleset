package io.github.rhauswald.scalesets.github;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.random.RandomGenerator;

// Waits for the Retry-After of a 429 or 503 answer when GitHub sends one, in full: waitMax does not cap it. Otherwise
// backs off exponentially from waitMin, adds up to half of that delay again as random jitter, and caps the result at
// waitMax (DefaultBackoff of the Go client).
//
// The jitter keeps clients that failed together, such as listeners hitting the same 5xx, from retrying in lockstep.
// It never shortens the delay, so waitMin stays the minimum. The jitter comes from the given generator, which must be
// safe for concurrent use; java.util.Random is.
public final class DefaultBackoff implements Backoff {

    private final RandomGenerator jitter;

    public DefaultBackoff() {
        this(new Random());
    }

    public DefaultBackoff(RandomGenerator jitter) {
        this.jitter = Objects.requireNonNull(jitter, "jitter");
    }

    @Override
    public Duration waitBeforeNext(Duration waitMin, Duration waitMax, Attempt attempt) {
        int status = attempt.status().orElse(0);
        if (status == 429 || status == 503) {
            Optional<Duration> retryAfter = RateLimits.retryAfter(attempt.headers().firstValue(RateLimits.RETRY_AFTER),
                    attempt.at());
            if (retryAfter.isPresent()) {
                return retryAfter.get();
            }
        }
        long longest = nanos(waitMax);
        double backoff = Math.scalb((double) nanos(waitMin), attempt.number());
        if (backoff >= longest) {
            return waitMax;
        }
        long wait = (long) backoff;
        long spread = wait / 2;
        if (spread > 0) {
            wait += jitter.nextLong(spread + 1);
        }
        return Duration.ofNanos(Math.min(wait, longest));
    }

    private static long nanos(Duration duration) {
        try {
            return duration.toNanos();
        } catch (ArithmeticException tooLong) {
            return Long.MAX_VALUE;
        }
    }
}
