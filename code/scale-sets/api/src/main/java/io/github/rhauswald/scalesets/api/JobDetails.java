package io.github.rhauswald.scalesets.api;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

// What every job message tells about its job. A time GitHub did not send is empty; queueTime always was (measured on
// 2026-12-23).
public record JobDetails(long runnerRequestId, String repositoryName, String ownerName, String jobId,
                         String jobWorkflowRef, String jobDisplayName, long workflowRunId, String eventName,
                         List<String> requestLabels, Optional<Instant> queueTime, Optional<Instant> scaleSetAssignTime,
                         Optional<Instant> runnerAssignTime, Optional<Instant> finishTime) {
    public JobDetails {
        Objects.requireNonNull(repositoryName, "repositoryName");
        Objects.requireNonNull(ownerName, "ownerName");
        Objects.requireNonNull(jobId, "jobId");
        Objects.requireNonNull(jobWorkflowRef, "jobWorkflowRef");
        Objects.requireNonNull(jobDisplayName, "jobDisplayName");
        Objects.requireNonNull(eventName, "eventName");
        requestLabels = List.copyOf(requestLabels);
        Objects.requireNonNull(queueTime, "queueTime");
        Objects.requireNonNull(scaleSetAssignTime, "scaleSetAssignTime");
        Objects.requireNonNull(runnerAssignTime, "runnerAssignTime");
        Objects.requireNonNull(finishTime, "finishTime");
    }
}
