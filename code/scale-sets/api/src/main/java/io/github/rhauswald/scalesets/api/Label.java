package io.github.rhauswald.scalesets.api;

import java.util.Objects;

// A label a workflow can ask for with runs-on. GitHub's type is "System" unless told otherwise.
public record Label(String name, String type) {
    public Label {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(type, "type");
    }

    public static Label named(String name) {
        return new Label(name, "System");
    }
}
