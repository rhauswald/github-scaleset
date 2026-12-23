package io.github.rhauswald.scalesets.contracttests;

import io.github.rhauswald.scalesets.api.JitRunnerConfig;
import io.github.rhauswald.scalesets.api.JitRunnerSetting;
import io.github.rhauswald.scalesets.api.JobMessage.JobAssigned;
import io.github.rhauswald.scalesets.api.Label;
import io.github.rhauswald.scalesets.api.RequestFailedException;
import io.github.rhauswald.scalesets.api.RunnerGroup;
import io.github.rhauswald.scalesets.api.RunnerScaleSet;
import io.github.rhauswald.scalesets.api.ScaleSetService;
import io.github.rhauswald.scalesets.api.ScaleSetToWrite;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

// What one scenario makes at GitHub, under a label of its own, and takes away again in the end, whatever happened.
final class Scenario implements AutoCloseable {

    // From starting a workflow or a runner to GitHub's message about it.
    static final Duration SOON = Duration.ofSeconds(150);
    // Long enough for what was going to come to have come: a poll and a half.
    static final Duration A_WHILE = Duration.ofSeconds(75);
    static final int LONG_TIMEOUT_MINUTES = 60;

    private static final Duration LONGEST_CLEAN_UP_OF_A_RUNNER = Duration.ofMinutes(2);

    @FunctionalInterface
    private interface Step {
        void run() throws IOException, InterruptedException;
    }

    private final GitHubOnTrial gitHub = GitHubOnTrial.forAScenario();
    private final String label = Names.unique("label");
    private final int runnerGroup;
    private final List<ScaleSetOnTrial> scaleSets = new ArrayList<>();
    private final List<QueuedJobs> queued = new ArrayList<>();
    private final List<Long> runners = new ArrayList<>();
    private Exception firstFailure;

    Scenario() throws IOException, InterruptedException {
        runnerGroup = service().runnerGroupNamed(RunnerGroup.DEFAULT_GROUP_NAME).id();
    }

    ScaleSetService service() {
        return gitHub.service();
    }

    Instant now() {
        return gitHub.time().now();
    }

    void pause(Duration duration) throws InterruptedException {
        gitHub.time().pause(duration);
    }

    void note(String what, Object value) {
        String scenario = StackWalker.getInstance().walk(frames -> frames
                .filter(frame -> frame.getClassName().endsWith("Test"))
                .map(StackWalker.StackFrame::getMethodName).filter(name -> !name.startsWith("lambda$")).findFirst())
                .orElseThrow();
        gitHub.note(scenario, what, value);
    }

    ScaleSetToWrite newScaleSet() {
        String name = Names.unique("set");
        return ScaleSetToWrite.named(name, runnerGroup, List.of(Label.named(name), Label.named(label)));
    }

    // Every scale set of the scenario carries its label, beside its own name.
    ScaleSetOnTrial scaleSet() throws IOException, InterruptedException {
        RunnerScaleSet made = service().createScaleSet(newScaleSet());
        try {
            ScaleSetOnTrial onTrial = new ScaleSetOnTrial(gitHub, made);
            scaleSets.add(onTrial);
            return onTrial;
        } catch (IOException | InterruptedException | RuntimeException e) {
            service().deleteScaleSet(made.id());
            throw e;
        }
    }

    void delete(ScaleSetOnTrial scaleSet) throws IOException, InterruptedException {
        scaleSet.cutOffThePoll();
        service().deleteScaleSet(scaleSet.id());
    }

    // Returns once GitHub shows the job.
    QueuedJobs queueJob() throws IOException, InterruptedException {
        return queueJob(LONG_TIMEOUT_MINUTES);
    }

    QueuedJobs queueJob(int timeoutMinutes) throws IOException, InterruptedException {
        QueuedJobs job = startJobs(1, timeoutMinutes);
        Instant end = now().plus(SOON);
        while (job.onThePage().isEmpty()) {
            assertTrue(now().isBefore(end), "GitHub shows no job of the workflow run.");
            pause(Duration.ofSeconds(5));
        }
        return job;
    }

    QueuedJobs startJobs(int howMany, int timeoutMinutes) throws IOException, InterruptedException {
        QueuedJobs jobs = gitHub.queueJobs(label, howMany, timeoutMinutes);
        queued.add(jobs);
        return jobs;
    }

    // The one job of a run, once it has this status, or as it is when the time is up.
    QueuedJobs.JobOnThePage awaitStatus(QueuedJobs job, String status, Duration within)
            throws IOException, InterruptedException {
        Instant end = now().plus(within);
        while (true) {
            QueuedJobs.JobOnThePage seen = job.onThePage().getFirst();
            if (seen.status().equals(status) || !now().isBefore(end)) {
                return seen;
            }
            pause(Duration.ofSeconds(15));
        }
    }

    JitRunnerConfig jitConfig(ScaleSetOnTrial scaleSet) throws IOException, InterruptedException {
        JitRunnerConfig config = service().generateJitRunnerConfig(scaleSet.id(),
                new JitRunnerSetting(Names.unique("runner"), "_work"));
        runners.add(config.runner().orElseThrow().id());
        return config;
    }

    // A runner of the scale set that connected, was sent the job and did not accept it yet.
    RunnerOnTrial runnerWithAJob(ScaleSetOnTrial scaleSet) throws IOException, InterruptedException {
        return runnerWithAJob(scaleSet, jitConfig(scaleSet));
    }

    RunnerOnTrial runner(JitRunnerConfig config) {
        return gitHub.runner(config);
    }

    RunnerOnTrial runnerWithAJob(ScaleSetOnTrial scaleSet, JitRunnerConfig config)
            throws IOException, InterruptedException {
        assertTrue(scaleSet.await(JobAssigned.class, 1, SOON).isPresent(), "The scale set was assigned no job.");
        RunnerOnTrial runner = runner(config);
        runner.connect();
        assertTrue(runner.isSentAJob(SOON), "The runner was sent no job.");
        return runner;
    }

    @Override
    public void close() {
        for (ScaleSetOnTrial scaleSet : scaleSets) {
            attempt(scaleSet::cutOffThePoll);
        }
        if (gitHub.outlivesTheScenario()) {
            takeEverythingAway();
        }
        if (firstFailure != null) {
            throw new IllegalStateException("Not everything of the scenario could be taken away.", firstFailure);
        }
    }

    // The jobs first, since GitHub keeps a runner that has one.
    private void takeEverythingAway() {
        for (QueuedJobs jobs : queued) {
            attempt(jobs::remove);
        }
        for (long runner : runners) {
            attempt(() -> removeRunner(runner));
        }
        for (ScaleSetOnTrial scaleSet : scaleSets) {
            attempt(() -> unlessGone(() -> service().deleteScaleSet(scaleSet.id())));
        }
    }

    private void removeRunner(long runner) throws IOException, InterruptedException {
        Instant end = now().plus(LONGEST_CLEAN_UP_OF_A_RUNNER);
        while (true) {
            try {
                unlessGone(() -> service().removeRunner(runner));
                return;
            } catch (RequestFailedException e) {
                if (!isRefusedWith(e, 400) || !now().isBefore(end)) {
                    throw e;
                }
            }
            pause(Duration.ofSeconds(10));
        }
    }

    private void attempt(Step step) {
        try {
            step.run();
        } catch (IOException | InterruptedException | RuntimeException e) {
            if (firstFailure == null) {
                firstFailure = e;
            } else {
                firstFailure.addSuppressed(e);
            }
        }
    }

    private static void unlessGone(Step step) throws IOException, InterruptedException {
        try {
            step.run();
        } catch (RequestFailedException e) {
            if (!isRefusedWith(e, 404)) {
                throw e;
            }
        }
    }

    private static boolean isRefusedWith(RequestFailedException e, int status) {
        return e.response().map(response -> response.status() == status).orElse(false);
    }

    static void assertBetween(Duration least, Duration measured, Duration most) {
        assertTrue(measured.compareTo(least) >= 0 && measured.compareTo(most) <= 0,
                () -> measured + " is not between " + least + " and " + most + ".");
    }
}
