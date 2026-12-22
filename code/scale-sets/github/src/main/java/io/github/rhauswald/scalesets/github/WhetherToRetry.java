package io.github.rhauswald.scalesets.github;

// Decides whether an attempt that was not rate-limited is retried (ShouldRetry of the Go client). Rate-limited
// answers are decided by OnRateLimit instead. To abandon a request, throw an unchecked exception; the client does not
// ask once the thread is interrupted. It may be called concurrently.
@FunctionalInterface
public interface WhetherToRetry {

    boolean retry(Attempt attempt);
}
