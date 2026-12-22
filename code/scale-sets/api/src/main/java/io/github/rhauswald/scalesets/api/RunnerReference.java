package io.github.rhauswald.scalesets.api;

import java.util.Objects;

public record RunnerReference(long id, String name, int runnerScaleSetId) {
    public RunnerReference {
        Objects.requireNonNull(name, "name");
    }
}
