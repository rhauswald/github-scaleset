package io.github.rhauswald.scalesets.inmemorystub;

import io.github.rhauswald.scalesets.api.JitRunnerConfig;
import io.github.rhauswald.scalesets.api.JitRunnerSetting;
import io.github.rhauswald.scalesets.api.KnownFailure;
import io.github.rhauswald.scalesets.api.MessageSession;
import io.github.rhauswald.scalesets.api.RequestFailedException;
import io.github.rhauswald.scalesets.api.RunnerReference;
import io.github.rhauswald.scalesets.api.ScaleSetService;
import io.github.rhauswald.scalesets.api.ScaleSetToWrite;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RunnersAtAMadeUpGitHubTest {

    private final MadeUpGitHub gitHub = new MadeUpGitHub();
    private final ScaleSetService service = gitHub.service();

    @Test
    void aJitConfigRegistersARunnerOfTheScaleSet() throws Exception {
        int id = service.createScaleSet(ScaleSetToWrite.named("macos", 1, List.of())).id();

        JitRunnerConfig config = service.generateJitRunnerConfig(id, new JitRunnerSetting("runner-1", "_work"));

        RunnerReference runner = config.runner().orElseThrow();
        assertEquals(new RunnerReference(1, "runner-1", id), runner);
        assertFalse(config.encodedJitConfig().isBlank());
        assertEquals(Optional.of(runner), service.runnerWithId(1));
        assertEquals(Optional.of(runner), service.runnerNamed("runner-1"));
        assertEquals(Optional.empty(), service.runnerNamed("runner-2"));
        assertEquals(1, gitHub.statisticsOf(id).totalRegisteredRunners());
    }

    @Test
    void aSecondRunnerOfTheSameNameExistsAlready() throws Exception {
        int id = service.createScaleSet(ScaleSetToWrite.named("macos", 1, List.of())).id();
        service.generateJitRunnerConfig(id, new JitRunnerSetting("runner-1", "_work"));

        RequestFailedException e = assertThrows(RequestFailedException.class,
                () -> service.generateJitRunnerConfig(id, new JitRunnerSetting("runner-1", "_work")));

        assertTrue(e.is(KnownFailure.RUNNER_EXISTS));
    }

    @Test
    void anIdleRunnerIsRemovedAndThenNotFound() throws Exception {
        int id = service.createScaleSet(ScaleSetToWrite.named("macos", 1, List.of())).id();
        long runner = service.generateJitRunnerConfig(id, new JitRunnerSetting("runner-1", "_work")).runner()
                .orElseThrow().id();

        service.removeRunner(runner);

        RequestFailedException removedAgain = assertThrows(RequestFailedException.class,
                () -> service.removeRunner(runner));
        RequestFailedException lookedFor = assertThrows(RequestFailedException.class,
                () -> service.runnerWithId(runner));
        assertTrue(removedAgain.is(KnownFailure.RUNNER_NOT_FOUND));
        assertTrue(removedAgain.is(KnownFailure.NOT_FOUND));
        assertTrue(lookedFor.is(KnownFailure.RUNNER_NOT_FOUND));
    }

    @Test
    void aBusyRunnerIsNotRemoved() throws Exception {
        int id = service.createScaleSet(ScaleSetToWrite.named("macos", 1, List.of())).id();
        MessageSession session = service.openMessageSession(id, "owner");
        long job = gitHub.queueJob(JobToQueue.labelled("macos"));
        session.nextMessage(0, 1);
        session.acquireJobs(List.of(job));
        JitRunnerConfig config = service.generateJitRunnerConfig(id, new JitRunnerSetting("runner-1", "_work"));
        gitHub.runnerConnects(config.encodedJitConfig());

        RequestFailedException e = assertThrows(RequestFailedException.class,
                () -> service.removeRunner(config.runner().orElseThrow().id()));

        assertTrue(e.is(KnownFailure.JOB_STILL_RUNNING));
    }
}
