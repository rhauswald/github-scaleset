package io.github.rhauswald.scalesets.inmemorystub;

import io.github.rhauswald.scalesets.api.JobMessage;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

// What happens to a job after it was offered: acquired by its scale set, started on a connected runner of that scale
// set, finished (the runner goes, it was ephemeral), or canceled before a runner took it and queued again, until it
// was assigned three times. Each step tells the scale set in a job message. Used under the made-up GitHub's lock.
final class CourseOfJobs {

    static final int MOST_ASSIGNMENTS = 3;
    private static final Set<String> RESULTS = Set.of("succeeded", "failed", "canceled");

    private final StateOfAMadeUpGitHub state;
    private final OfferingOfJobs offering;

    CourseOfJobs(StateOfAMadeUpGitHub state, OfferingOfJobs offering) {
        this.state = state;
        this.offering = offering;
    }

    List<Long> acquire(MadeUpScaleSet scaleSet, List<Long> runnerRequestIds) {
        List<Long> acquired = new ArrayList<>();
        for (long id : runnerRequestIds) {
            MadeUpJob job = state.jobs().get(id);
            if (job != null && job.state() == JobAsSeenByGitHub.State.AVAILABLE && job.scaleSetId() == scaleSet.id()) {
                job.assign(state.now());
                scaleSet.messages().add(new JobMessage.JobAssigned(job.details()));
                acquired.add(id);
            }
        }
        startOnIdleRunners(scaleSet);
        return acquired;
    }

    Optional<Long> connect(MadeUpRunner runner) {
        if (runner.connected()) {
            throw new IllegalStateException("The runner " + runner.name() + " is connected already.");
        }
        runner.connect();
        startOnIdleRunners(state.scaleSets().get(runner.scaleSetId()));
        return runner.job();
    }

    void finish(long runnerRequestId, String result) {
        if (!RESULTS.contains(result)) {
            throw new IllegalArgumentException("A job ends as succeeded, failed or canceled, not as " + result + ".");
        }
        MadeUpJob job = jobIn(runnerRequestId, JobAsSeenByGitHub.State.RUNNING);
        MadeUpRunner runner = job.runner().orElseThrow();
        job.finish(result, state.now());
        state.runners().remove(runner.id());
        tell(job.scaleSetId(), new JobMessage.JobCompleted(result, runner.id(), runner.name(), job.details()));
        offering.offerWaitingJobs();
    }

    void cancelAssignment(long runnerRequestId) {
        MadeUpJob job = jobIn(runnerRequestId, JobAsSeenByGitHub.State.ASSIGNED);
        int scaleSetId = job.scaleSetId();
        if (job.assignments() < MOST_ASSIGNMENTS) {
            tell(scaleSetId, new JobMessage.JobCompleted("canceled", 0, "", job.details()));
            job.requeue();
        } else {
            job.finish("canceled", state.now());
            tell(scaleSetId, new JobMessage.JobCompleted("canceled", 0, "", job.details()));
        }
        offering.offerWaitingJobs();
    }

    private void startOnIdleRunners(MadeUpScaleSet scaleSet) {
        if (scaleSet == null) {
            return;
        }
        for (MadeUpJob job : state.jobs().values()) {
            if (job.scaleSetId() != scaleSet.id() || job.state() != JobAsSeenByGitHub.State.ASSIGNED) {
                continue;
            }
            Optional<MadeUpRunner> idle = state.runners().values().stream()
                    .filter(runner -> runner.scaleSetId() == scaleSet.id() && runner.isIdle())
                    .findFirst();
            if (idle.isEmpty()) {
                return;
            }
            idle.get().take(job.runnerRequestId());
            job.start(idle.get(), state.now());
            scaleSet.messages().add(new JobMessage.JobStarted(idle.get().id(), idle.get().name(), job.details()));
        }
    }

    private MadeUpJob jobIn(long runnerRequestId, JobAsSeenByGitHub.State expected) {
        MadeUpJob job = state.jobs().get(runnerRequestId);
        if (job == null || job.state() != expected) {
            throw new IllegalStateException("The job " + runnerRequestId + " is not " + expected + " but "
                    + (job == null ? "unknown" : job.state()) + ".");
        }
        return job;
    }

    // A scale set deleted meanwhile is not told.
    private void tell(int scaleSetId, JobMessage message) {
        Optional.ofNullable(state.scaleSets().get(scaleSetId)).ifPresent(set -> set.messages().add(message));
    }
}
