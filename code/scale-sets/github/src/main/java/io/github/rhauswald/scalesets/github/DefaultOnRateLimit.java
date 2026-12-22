package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.RateLimitedException;

// The OnRateLimit of RetryPolicy.defaults() (DefaultOnRateLimit of the Go client): a 429 is retried, of either kind,
// and a rate-limited 403 is not, as DefaultShouldRetry does.
//
// It retries with a zero wait, so the delay comes from Backoff: DefaultBackoff waits for the full Retry-After GitHub
// sent, uncapped, and otherwise backs off exponentially. Retry-After is honoured this way rather than through
// limit.retryAfter() so that a primary limit carrying only X-RateLimit-Reset does not block until the reset, and so
// that a custom Backoff still applies to 429 answers. maxRetries and longestTimeInAll still apply; a wait that would
// outlast the latter is not taken, and the 429 is given back instead.
//
// A policy whose hook is a DefaultOnRateLimit counts as one that left the hook unset: a request that also retries
// some statuses (ForThisRequest) then retries a rate-limited answer with such a status too.
public final class DefaultOnRateLimit implements OnRateLimit {

    @Override
    public RateLimitDecision decide(RateLimitedException limit) {
        return limit.status() == 429 ? RateLimitDecision.retryWithBackoff() : RateLimitDecision.giveUp();
    }
}
