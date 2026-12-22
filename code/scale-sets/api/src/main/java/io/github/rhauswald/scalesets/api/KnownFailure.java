package io.github.rhauswald.scalesets.api;

// What a failed request is known to mean, from its status or from the exception the Actions service named.
public enum KnownFailure {
    BAD_REQUEST,
    UNAUTHORIZED,
    NOT_FOUND,
    CONFLICT,
    RUNNER_NOT_FOUND,
    RUNNER_EXISTS,
    JOB_STILL_RUNNING,
    MESSAGE_QUEUE_TOKEN_EXPIRED,
    // The request ran out of the time its retries were allowed in all (the retry policy's longest time in all).
    RETRY_TIME_SPENT
}
