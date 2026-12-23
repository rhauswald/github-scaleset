package io.github.rhauswald.scalesets.inmemorystub;

import io.github.rhauswald.scalesets.api.JobMessage;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

// What happens to a job after it was offered or assigned: started on a connected runner of its scale set and finished
// (the runner goes, it was ephemeral), or canceled because no runner accepted it and queued again, until it was
// assigned a third time, which is for good. Each step tells the scale set in a job message. Used under the made-up
// GitHub's lock.
final class CourseOfJobs {

    // Measured on 2026-12-23: how long GitHub leaves a job assigned that no runner accepts.
    static final Duration LONGEST_NOT_STARTED = Duration.ofSeconds(300);
    // Measured on 2026-12-23: the third assignment is not taken back. Between them there is no delay.
    static final int MOST_ASSIGNMENTS = 3;
    private static final Set<String> RESULTS = Set.of("succeeded", "failed", "canceled", "skipped", "abandoned");

    private final StateOfAMadeUpGitHub state;
    private final OfferingOfJobs offering;
    private final RunnersOfJobs runners;

    CourseOfJobs(StateOfAMadeUpGitHub state, OfferingOfJobs offering, RunnersOfJobs runners) {
        this.state = state;
        this.offering = offering;
        this.runners = runners;
    }

    // Only a job offered first, which GitHub was not seen to do, can be acquired.
    List<Long> acquire(MadeUpScaleSet scaleSet, List<Long> runnerRequestIds) {
        List<Long> acquired = new ArrayList<>();
        for (long id : runnerRequestIds) {
            MadeUpJob job = state.jobs().get(id);
            if (job != null && job.state() == JobAsSeenByGitHub.State.AVAILABLE && job.scaleSetId() == scaleSet.id()) {
                offering.assign(job, scaleSet);
                acquired.add(id);
            }
        }
        return acquired;
    }

    Optional<Long> connect(MadeUpRunner runner, boolean accepts) {
        if (runner.connected()) {
            throw new IllegalStateException("The runner " + runner.name() + " is connected already.");
        }
        runner.connect(accepts);
        runners.sendAssignedJobs(runner.scaleSetId());
        return runner.job();
    }

    void accept(MadeUpRunner runner) {
        long sent = runner.job().orElseThrow(() -> new IllegalStateException("The runner " + runner.name()
                + " was sent no job."));
        runners.accept(jobIn(sent, JobAsSeenByGitHub.State.SENT));
    }

    void finish(long runnerRequestId, String result) {
        if (!RESULTS.contains(result)) {
            throw new IllegalArgumentException("A job ends as one of " + RESULTS + ", not as " + result + ".");
        }
        MadeUpJob job = jobIn(runnerRequestId, JobAsSeenByGitHub.State.RUNNING);
        MadeUpRunner runner = job.runner().orElseThrow();
        // GitHub tells an abandoned job as a failed one (measured on 2026-12-23).
        String told = result.equals("abandoned") ? "failed" : result;
        job.finish(told, state.now());
        state.runners().remove(runner.id());
        tell(job.scaleSetId(), new JobMessage.JobCompleted(told, runner.id(), runner.name(), job.details()));
        offering.offerWaitingJobs();
    }

    void cancelAssignment(long runnerRequestId) {
        MadeUpJob job = jobIn(runnerRequestId, JobAsSeenByGitHub.State.ASSIGNED);
        if (job.assignments() == MOST_ASSIGNMENTS) {
            throw new IllegalStateException("The job " + runnerRequestId + " was assigned " + MOST_ASSIGNMENTS
                    + " times; GitHub leaves it assigned now.");
        }
        takeBack(job);
        offering.offerWaitingJobs();
    }

    // Called before every step, so that time that passed on the clock has had its effect.
    void takeBackJobsNotStarted() {
        List<MadeUpJob> overdue = state.jobs().values().stream()
                .filter(job -> job.assignments() < MOST_ASSIGNMENTS
                        && job.isNotStartedSince(state.now().minus(LONGEST_NOT_STARTED)))
                .toList();
        if (!overdue.isEmpty()) {
            overdue.forEach(this::takeBack);
            offering.offerWaitingJobs();
        }
    }

    private void takeBack(MadeUpJob job) {
        tell(job.scaleSetId(), new JobMessage.JobCompleted("canceled", 0, "", job.details()));
        job.runner().ifPresent(MadeUpRunner::loseTheJob);
        job.requeue();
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
