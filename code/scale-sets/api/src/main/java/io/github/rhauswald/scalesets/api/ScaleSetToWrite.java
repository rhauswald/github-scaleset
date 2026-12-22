package io.github.rhauswald.scalesets.api;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

// What the program sends to create or change a scale set. What is empty is not sent. A scale set created without
// labels gets its name as its one label.
public record ScaleSetToWrite(Optional<String> name, OptionalInt runnerGroupId, List<Label> labels,
                              boolean disableUpdate) {
    public ScaleSetToWrite {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(runnerGroupId, "runnerGroupId");
        labels = List.copyOf(labels);
    }

    public static ScaleSetToWrite named(String name, int runnerGroupId, List<Label> labels) {
        return new ScaleSetToWrite(Optional.of(name), OptionalInt.of(runnerGroupId), labels, true);
    }
}
