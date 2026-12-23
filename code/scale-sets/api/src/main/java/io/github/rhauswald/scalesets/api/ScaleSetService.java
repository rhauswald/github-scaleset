package io.github.rhauswald.scalesets.api;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

// GitHub's runner scale sets at one place (an enterprise, organisation or repository), signed in. Safe to use from
// several threads. Every method that asks GitHub throws RequestFailedException (or RateLimitedException) when GitHub
// refuses or cannot be reached, and InterruptedException when the calling thread is interrupted.
public interface ScaleSetService {

    // Empty when the group has no scale set of that name.
    Optional<RunnerScaleSet> scaleSetNamed(int runnerGroupId, String name) throws IOException, InterruptedException;

    List<RunnerScaleSet> scaleSetsInGroup(int runnerGroupId) throws IOException, InterruptedException;

    // Empty when GitHub answers with null.
    Optional<RunnerScaleSet> scaleSetWithId(int scaleSetId) throws IOException, InterruptedException;

    // Fails when there is no group of that name, or more than one.
    RunnerGroup runnerGroupNamed(String name) throws IOException, InterruptedException;

    // Names are unique within a runner group. Requires a name or at least one label.
    RunnerScaleSet createScaleSet(ScaleSetToWrite scaleSet) throws IOException, InterruptedException;

    RunnerScaleSet updateScaleSet(int scaleSetId, ScaleSetToWrite scaleSet) throws IOException, InterruptedException;

    // A job assigned to it goes to another scale set only after its 300 seconds without a runner (measured on
    // 2026-12-23).
    void deleteScaleSet(int scaleSetId) throws IOException, InterruptedException;

    JitRunnerConfig generateJitRunnerConfig(int scaleSetId, JitRunnerSetting setting)
            throws IOException, InterruptedException;

    // Empty when GitHub answers with null.
    Optional<RunnerReference> runnerWithId(long runnerId) throws IOException, InterruptedException;

    // Empty when there is no runner of that name.
    Optional<RunnerReference> runnerNamed(String name) throws IOException, InterruptedException;

    // Refused with KnownFailure.JOB_STILL_RUNNING once the runner was sent a job, even if it never accepted (measured
    // on 2026-12-23).
    void removeRunner(long runnerId) throws IOException, InterruptedException;

    // GitHub allows one session per scale set: a second one is refused with KnownFailure.CONFLICT until the first is
    // closed or has expired. Close the session when done.
    MessageSession openMessageSession(int scaleSetId, String owner) throws IOException, InterruptedException;

    SystemInfo systemInfo();

    void changeSystemInfo(SystemInfo systemInfo);
}
