package io.github.rhauswald.scalesets.api;

import java.io.IOException;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

// A request to GitHub failed: it was refused, or its answer could not be used, or GitHub could not be reached. The
// message names the method and the address without its query, never a token.
public sealed class RequestFailedException extends IOException permits RateLimitedException {

    private final Optional<FailedResponse> response;
    private final Set<KnownFailure> knownFailures;
    private final Optional<ActionsException> actionsException;

    public RequestFailedException(String message, Throwable cause, Optional<FailedResponse> response,
                                  Set<KnownFailure> knownFailures, Optional<ActionsException> actionsException) {
        super(message, cause);
        this.response = Objects.requireNonNull(response, "response");
        this.knownFailures = knownFailures.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(knownFailures));
        this.actionsException = Objects.requireNonNull(actionsException, "actionsException");
    }

    // Empty when no answer came, as when GitHub could not be reached.
    public Optional<FailedResponse> response() {
        return response;
    }

    public Set<KnownFailure> knownFailures() {
        return knownFailures;
    }

    public boolean is(KnownFailure failure) {
        return knownFailures.contains(failure);
    }

    public Optional<ActionsException> actionsException() {
        return actionsException;
    }
}
