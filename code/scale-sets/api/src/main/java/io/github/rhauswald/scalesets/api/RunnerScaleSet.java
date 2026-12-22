package io.github.rhauswald.scalesets.api;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

// A scale set as GitHub keeps it.
public record RunnerScaleSet(int id, String name, int runnerGroupId, String runnerGroupName, List<Label> labels,
                             boolean disableUpdate, Optional<Instant> createdOn, String runnerJitConfigUrl,
                             Optional<ScaleSetStatistics> statistics) {
    public RunnerScaleSet {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(runnerGroupName, "runnerGroupName");
        labels = List.copyOf(labels);
        Objects.requireNonNull(createdOn, "createdOn");
        Objects.requireNonNull(runnerJitConfigUrl, "runnerJitConfigUrl");
        Objects.requireNonNull(statistics, "statistics");
    }
}
