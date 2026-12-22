package io.github.rhauswald.scalesets.api;

import java.util.Objects;

// The runner a just-in-time config is made for: its name, and the folder it works in, relative to the runner.
public record JitRunnerSetting(String name, String workFolder) {
    public JitRunnerSetting {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(workFolder, "workFolder");
    }
}
