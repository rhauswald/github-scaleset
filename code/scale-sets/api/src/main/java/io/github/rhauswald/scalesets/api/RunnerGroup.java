package io.github.rhauswald.scalesets.api;

import java.util.Objects;

public record RunnerGroup(int id, String name, int size, boolean isDefault) {
    public static final String DEFAULT_GROUP_NAME = "default";

    public RunnerGroup {
        Objects.requireNonNull(name, "name");
    }
}
