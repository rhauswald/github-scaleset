package io.github.rhauswald.scalesets.contracttests;

import io.github.rhauswald.scalesets.api.JitRunnerConfig;
import io.github.rhauswald.scalesets.api.JitRunnerSetting;
import io.github.rhauswald.scalesets.api.KnownFailure;
import io.github.rhauswald.scalesets.api.RequestFailedException;
import io.github.rhauswald.scalesets.api.RunnerReference;
import io.github.rhauswald.scalesets.api.ScaleSetToWrite;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

// What GitHub refuses, and that the client tells it apart.
class RefusalsTest {

    @Test
    void aSecondScaleSetOfTheSameName() throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial scaleSet = scenario.scaleSet();
            ScaleSetToWrite same = new ScaleSetToWrite(Optional.of(scaleSet.session().session().runnerScaleSet()
                    .orElseThrow().name()), scenario.newScaleSet().runnerGroupId(), scenario.newScaleSet().labels(),
                    true);

            assertRefused(KnownFailure.BAD_REQUEST, () -> scenario.service().createScaleSet(same));
        }
    }

    @Test
    void aSessionOfADeletedScaleSet() throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial scaleSet = scenario.scaleSet();
            scenario.delete(scaleSet);

            assertRefused(KnownFailure.NOT_FOUND,
                    () -> scenario.service().openMessageSession(scaleSet.id(), "late"));
        }
    }

    @Test
    void aSecondRunnerOfTheSameName() throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial scaleSet = scenario.scaleSet();
            JitRunnerConfig config = scenario.jitConfig(scaleSet);
            String name = config.runner().orElseThrow().name();

            assertRefused(KnownFailure.RUNNER_EXISTS, () -> scenario.service()
                    .generateJitRunnerConfig(scaleSet.id(), new JitRunnerSetting(name, "_work")));
        }
    }

    @Test
    void notTheRemovalOfARunnerThatWasRemoved() throws Exception {
        try (Scenario scenario = new Scenario()) {
            RunnerReference runner = scenario.jitConfig(scenario.scaleSet()).runner().orElseThrow();
            scenario.service().removeRunner(runner.id());

            assertEquals(Optional.empty(), scenario.service().runnerNamed(runner.name()));
            assertDoesNotThrow(() -> scenario.service().removeRunner(runner.id()));
        }
    }

    @Test
    @Tag("only-at-github")
    void aTokenGitHubDoesNotKnow() {
        assertRefused(KnownFailure.UNAUTHORIZED, () -> RealGitHub.connect(RealGitHub.place(), "not-a-token")
                .runnerGroupNamed("Default"));
    }

    private static void assertRefused(KnownFailure failure, Executable request) {
        RequestFailedException refused = assertThrows(RequestFailedException.class, request);
        assertTrue(refused.is(failure), () -> "Refused as " + refused.knownFailures() + ", not as " + failure + ".");
    }
}
