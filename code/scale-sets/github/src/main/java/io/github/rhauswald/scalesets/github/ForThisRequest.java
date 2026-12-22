package io.github.rhauswald.scalesets.github;

import java.time.Duration;
import java.util.Optional;
import java.util.Set;

// What one request adds to the retry policy: statuses it also retries (the admin connection retries 401 and 403,
// because a new registration token is not always usable at once), and a window for each attempt on its own,
// reading the body included (the long poll of the message session).
record ForThisRequest(Set<Integer> alsoRetriedStatuses, Optional<Duration> attemptTimeout) {

    static final ForThisRequest NOTHING = new ForThisRequest(Set.of(), Optional.empty());

    ForThisRequest {
        alsoRetriedStatuses = Set.copyOf(alsoRetriedStatuses);
    }

    static ForThisRequest alsoRetrying(Integer... statuses) {
        return new ForThisRequest(Set.of(statuses), Optional.empty());
    }

    static ForThisRequest eachAttemptWithin(Duration window) {
        return new ForThisRequest(Set.of(), Optional.of(window));
    }
}
