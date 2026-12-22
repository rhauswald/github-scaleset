package io.github.rhauswald.scalesets.inmemorystub;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;

// Where a job of the made-up GitHub stands, for a test's asserts. The scale set is empty while the job waits; the
// result is there once it finished.
public record JobAsSeenByGitHub(long runnerRequestId, State state, OptionalInt scaleSetId, OptionalLong runnerId,
                                int assignments, Optional<String> result) {

    public enum State {
        // Queued; no scale set with room fits it yet.
        WAITING,
        // Offered to a scale set (JobAvailable), not acquired yet.
        AVAILABLE,
        // Acquired by the scale set, waiting for a runner.
        ASSIGNED,
        RUNNING,
        FINISHED
    }

    public JobAsSeenByGitHub {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(scaleSetId, "scaleSetId");
        Objects.requireNonNull(runnerId, "runnerId");
        Objects.requireNonNull(result, "result");
    }
}
