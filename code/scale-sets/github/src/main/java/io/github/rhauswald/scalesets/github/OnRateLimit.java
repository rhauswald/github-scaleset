package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.RateLimitedException;

// Decides whether and how long to wait before retrying a rate-limited answer (OnRateLimit of the Go client). It
// replaces WhetherToRetry and Backoff for those answers; maxRetries and longestTimeInAll still apply.
//
// limit describes the answer just received, as the caller would get it; limit.retries() counts the rate-limited
// retries already made for this request, so a hook can stop after a few and leave the rest to the caller, for
// example to come back later. When the hook declines, the request ends at once with that answer. An interruption
// during the hook takes precedence. It may be called concurrently.
@FunctionalInterface
public interface OnRateLimit {

    RateLimitDecision decide(RateLimitedException limit);
}
