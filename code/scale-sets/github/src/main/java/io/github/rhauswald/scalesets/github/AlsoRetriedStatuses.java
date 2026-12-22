package io.github.rhauswald.scalesets.github;

import java.util.Set;

// A policy that also retries the given statuses, keeping the rest of it (retryOnStatus of http_client.go of the Go
// client).
//
// A listed status can also be a rate limit, such as a 403 with Retry-After, which OnRateLimit decides instead of
// WhetherToRetry. When the policy's hook is a DefaultOnRateLimit, the caller left it unset: a listed status is then
// retried even where DefaultOnRateLimit declines, with the wait taken from Backoff. A caller who set another hook has
// asked to own every rate-limited answer, so its decision stands. Either way maxRetries still applies, so a policy
// without retries does not retry these statuses either.
final class AlsoRetriedStatuses {

    private AlsoRetriedStatuses() {
    }

    static RetryPolicy applied(RetryPolicy policy, Set<Integer> statuses) {
        if (statuses.isEmpty()) {
            return policy;
        }
        OnRateLimit onRateLimit = policy.onRateLimit();
        if (onRateLimit instanceof DefaultOnRateLimit) {
            onRateLimit = limit -> statuses.contains(limit.status())
                    ? RateLimitDecision.retryWithBackoff() : policy.onRateLimit().decide(limit);
        }
        WhetherToRetry base = policy.whetherToRetry();
        WhetherToRetry whetherToRetry = attempt -> !Thread.currentThread().isInterrupted()
                && (attempt.status().isPresent() && statuses.contains(attempt.status().getAsInt())
                        || base.retry(attempt));
        return policy.withWhetherToRetry(whetherToRetry).withOnRateLimit(onRateLimit);
    }
}
