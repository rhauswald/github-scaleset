package io.github.rhauswald.scalesets.api;

import java.util.Objects;
import java.util.Optional;

// A one-job runner: hand encodedJitConfig to the runner with ./run.sh --jitconfig. It lets the runner in, so
// toString does not show it.
public record JitRunnerConfig(Optional<RunnerReference> runner, String encodedJitConfig) {
    public JitRunnerConfig {
        Objects.requireNonNull(runner, "runner");
        Objects.requireNonNull(encodedJitConfig, "encodedJitConfig");
    }

    @Override
    public String toString() {
        return "JitRunnerConfig[runner=" + runner + ", encodedJitConfig=…]";
    }
}
