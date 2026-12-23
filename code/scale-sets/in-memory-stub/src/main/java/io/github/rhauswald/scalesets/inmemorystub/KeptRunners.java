package io.github.rhauswald.scalesets.inmemorystub;

import io.github.rhauswald.scalesets.api.JitRunnerConfig;
import io.github.rhauswald.scalesets.api.JitRunnerSetting;
import io.github.rhauswald.scalesets.api.RequestFailedException;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

// Registers runners with JIT configs and finds and removes them as GitHub does: names unique, a runner that was sent a
// job cannot be removed until the job is taken back, even if it never accepted. A JIT config is an opaque string the
// test hands back to say the runner connected. Used under the made-up GitHub's lock.
final class KeptRunners {

    private final StateOfAMadeUpGitHub state;

    KeptRunners(StateOfAMadeUpGitHub state) {
        this.state = state;
    }

    JitRunnerConfig register(MadeUpScaleSet scaleSet, JitRunnerSetting setting) throws RequestFailedException {
        if (named(setting.name()).isPresent()) {
            throw RefusalsOfAMadeUpGitHub.runnerExists("A runner named " + setting.name() + " exists already.");
        }
        String config = Base64.getEncoder().encodeToString(("made-up-jit-config:" + UUID.randomUUID())
                .getBytes(StandardCharsets.UTF_8));
        MadeUpRunner runner = new MadeUpRunner(state.nextRunnerId(), setting.name(), scaleSet.id(), config);
        state.runners().put(runner.id(), runner);
        return new JitRunnerConfig(Optional.of(runner.reference()), config);
    }

    MadeUpRunner withId(long runnerId) throws RequestFailedException {
        MadeUpRunner runner = state.runners().get(runnerId);
        if (runner == null) {
            throw RefusalsOfAMadeUpGitHub.runnerNotFound("There is no runner with ID " + runnerId + ".");
        }
        return runner;
    }

    Optional<MadeUpRunner> named(String name) {
        return state.runners().values().stream().filter(runner -> runner.name().equals(name)).findFirst();
    }

    // Removing a runner that is gone already does nothing.
    void remove(long runnerId) throws RequestFailedException {
        MadeUpRunner runner = state.runners().get(runnerId);
        if (runner == null) {
            return;
        }
        if (runner.job().isPresent()) {
            throw RefusalsOfAMadeUpGitHub.jobStillRunning("The runner " + runner.name() + " still has a job.");
        }
        state.runners().remove(runnerId);
    }

    MadeUpRunner withJitConfig(String encodedJitConfig) {
        return state.runners().values().stream()
                .filter(runner -> runner.encodedJitConfig().equals(encodedJitConfig))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("No registered runner has this JIT config."));
    }
}
