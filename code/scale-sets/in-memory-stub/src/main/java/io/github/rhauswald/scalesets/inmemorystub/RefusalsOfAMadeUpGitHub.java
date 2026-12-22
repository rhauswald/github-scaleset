package io.github.rhauswald.scalesets.inmemorystub;

import io.github.rhauswald.scalesets.api.ActionsException;
import io.github.rhauswald.scalesets.api.FailedResponse;
import io.github.rhauswald.scalesets.api.KnownFailure;
import io.github.rhauswald.scalesets.api.RateLimitedException;
import io.github.rhauswald.scalesets.api.RequestFailedException;

import java.net.ConnectException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

// The failures the made-up GitHub answers with, classified as the real client classifies GitHub's answers. Tests
// use the public ones with MadeUpGitHub.failNext.
public final class RefusalsOfAMadeUpGitHub {

    private RefusalsOfAMadeUpGitHub() {
    }

    // A refusal with this status and no exception named, such as 500 or 503.
    public static RequestFailedException withStatus(int status) {
        return refusal(status, "The made-up GitHub answered with status " + status + ".", Optional.empty());
    }

    // A 429 asking to come back after retryAfter.
    public static RateLimitedException rateLimited(Duration retryAfter) {
        String message = "The made-up GitHub answered with status 429: the rate limit is reached.";
        FailedResponse response = new FailedResponse(429, Map.of("Retry-After",
                List.of(Long.toString(retryAfter.toSeconds()))), message.getBytes(StandardCharsets.UTF_8));
        return new RateLimitedException(message, null, response, Set.of(), Optional.empty(),
                RateLimitedException.Kind.SECONDARY, retryAfter, Optional.empty(), 0);
    }

    // No answer came, as when GitHub cannot be reached.
    public static RequestFailedException unreachable() {
        return new RequestFailedException("The made-up GitHub could not be reached.",
                new ConnectException("Connection refused."), Optional.empty(), Set.of(), Optional.empty());
    }

    static RequestFailedException notFound(String message) {
        return refusal(404, message, Optional.empty());
    }

    static RequestFailedException badRequest(String message) {
        return refusal(400, message, Optional.empty());
    }

    static RequestFailedException conflict(String message) {
        return refusal(409, message, Optional.empty());
    }

    static RequestFailedException sessionConflict(String message) {
        return refusal(409, message, Optional.of("RunnerScaleSetSessionConflictException"));
    }

    static RequestFailedException runnerExists(String message) {
        return refusal(409, message, Optional.of("AgentExistsException"), KnownFailure.RUNNER_EXISTS);
    }

    static RequestFailedException runnerNotFound(String message) {
        return refusal(404, message, Optional.of("AgentNotFoundException"), KnownFailure.RUNNER_NOT_FOUND);
    }

    static RequestFailedException jobStillRunning(String message) {
        return refusal(400, message, Optional.of("JobStillRunningException"), KnownFailure.JOB_STILL_RUNNING);
    }

    private static RequestFailedException refusal(int status, String message, Optional<String> exceptionName,
                                                  KnownFailure... alsoKnown) {
        Set<KnownFailure> known = EnumSet.noneOf(KnownFailure.class);
        knownFromStatus(status).ifPresent(known::add);
        known.addAll(List.of(alsoKnown));
        FailedResponse response = new FailedResponse(status, Map.of("Content-Type", List.of("text/plain")),
                message.getBytes(StandardCharsets.UTF_8));
        return new RequestFailedException(message, null, Optional.of(response), known,
                exceptionName.map(name -> new ActionsException(name, message)));
    }

    private static Optional<KnownFailure> knownFromStatus(int status) {
        return switch (status) {
            case 400 -> Optional.of(KnownFailure.BAD_REQUEST);
            case 401 -> Optional.of(KnownFailure.UNAUTHORIZED);
            case 404 -> Optional.of(KnownFailure.NOT_FOUND);
            case 409 -> Optional.of(KnownFailure.CONFLICT);
            default -> Optional.empty();
        };
    }
}
