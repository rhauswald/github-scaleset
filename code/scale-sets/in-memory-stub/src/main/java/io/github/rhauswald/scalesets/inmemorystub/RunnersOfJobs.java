package io.github.rhauswald.scalesets.inmemorystub;

import io.github.rhauswald.scalesets.api.JobMessage;

import java.util.Optional;

// Brings assigned jobs and connected runners of a scale set together. A runner that accepts starts its job at once; one
// that does not is only sent it. Used under the made-up GitHub's lock.
final class RunnersOfJobs {

    private final StateOfAMadeUpGitHub state;

    RunnersOfJobs(StateOfAMadeUpGitHub state) {
        this.state = state;
    }

    // A scale set deleted meanwhile gives its jobs to nobody.
    void sendAssignedJobs(int scaleSetId) {
        if (!state.scaleSets().containsKey(scaleSetId)) {
            return;
        }
        for (MadeUpJob job : state.jobs().values()) {
            if (job.scaleSetId() != scaleSetId || job.state() != JobAsSeenByGitHub.State.ASSIGNED) {
                continue;
            }
            Optional<MadeUpRunner> idle = state.runners().values().stream()
                    .filter(runner -> runner.scaleSetId() == scaleSetId && runner.isIdle())
                    .findFirst();
            if (idle.isEmpty()) {
                return;
            }
            idle.get().take(job.runnerRequestId());
            job.sendTo(idle.get());
            if (idle.get().accepts()) {
                accept(job);
            }
        }
    }

    void accept(MadeUpJob job) {
        MadeUpRunner runner = job.runner().orElseThrow();
        job.start(state.now());
        Optional.ofNullable(state.scaleSets().get(job.scaleSetId())).ifPresent(scaleSet -> scaleSet.messages()
                .add(new JobMessage.JobStarted(runner.id(), runner.name(), job.details())));
    }
}
