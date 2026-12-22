package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.RateLimitedException;
import io.github.rhauswald.scalesets.api.RequestFailedException;

import java.net.http.HttpRequest;
import java.util.Optional;
import java.util.Set;

// One attempt of a request as it was made, and what it comes to: an answer to give back, a failure, or a rate limit for
// the hook to decide. Keeps the whole body of the answer, which the hooks see only when the answer failed.
record MadeAttempt(HttpRequest request, Attempt attempt, byte[] body) {

    // The rate limit the caller would get for this answer, with the rate-limited retries made before it.
    Optional<RateLimitedException> rateLimit(int rateLimitedRetries) {
        int status = attempt.status().orElse(0);
        if (status != 403 && status != 429) {
            return Optional.empty();
        }
        RequestFailedException failure = Failures.of(request, Optional.of(answer(rateLimitedRetries)),
                "unexpected status code: " + status, null, Set.of());
        return failure instanceof RateLimitedException limit ? Optional.of(limit) : Optional.empty();
    }

    // The answer to give back once no more attempts are made, whatever its status; a failure when no answer came or
    // its body could not be read.
    Answer last(int rateLimitedRetries) throws RequestFailedException {
        if (attempt.failure().isEmpty()) {
            return answer(rateLimitedRetries);
        }
        if (attempt.answered()) {
            throw Failures.of(request, Optional.of(answer(rateLimitedRetries)), "failed to read the response body",
                    attempt.failure().get(), Set.of());
        }
        throw Failures.of(request, Optional.empty(), "failed to send request", attempt.failure().get(), Set.of());
    }

    private Answer answer(int rateLimitedRetries) {
        return new Answer(request, attempt.status().orElseThrow(), attempt.headers(), body, rateLimitedRetries,
                attempt.at());
    }
}
