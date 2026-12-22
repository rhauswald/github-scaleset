package io.github.rhauswald.scalesets.github;

import java.time.Duration;

// How long to wait before the next attempt, after the given one (Backoff of the Go client). For a rate-limited
// answer it is asked only when OnRateLimit retries with a zero wait. It may be called concurrently.
@FunctionalInterface
public interface Backoff {

    Duration waitBeforeNext(Duration waitMin, Duration waitMax, Attempt attempt);
}
