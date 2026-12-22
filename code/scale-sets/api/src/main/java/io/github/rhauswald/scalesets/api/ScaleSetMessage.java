package io.github.rhauswald.scalesets.api;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

// One message of a session: the scale set's statistics now, and the job messages since the last one, at most 50.
// Scale on the statistics, not on counting job messages.
public record ScaleSetMessage(long messageId, Optional<ScaleSetStatistics> statistics,
                              List<JobMessage.JobAvailable> jobsAvailable, List<JobMessage.JobAssigned> jobsAssigned,
                              List<JobMessage.JobStarted> jobsStarted, List<JobMessage.JobCompleted> jobsCompleted) {
    public ScaleSetMessage {
        Objects.requireNonNull(statistics, "statistics");
        jobsAvailable = List.copyOf(jobsAvailable);
        jobsAssigned = List.copyOf(jobsAssigned);
        jobsStarted = List.copyOf(jobsStarted);
        jobsCompleted = List.copyOf(jobsCompleted);
    }

    public static ScaleSetMessage onlyStatistics(long messageId, ScaleSetStatistics statistics) {
        return new ScaleSetMessage(messageId, Optional.of(statistics), List.of(), List.of(), List.of(), List.of());
    }
}
