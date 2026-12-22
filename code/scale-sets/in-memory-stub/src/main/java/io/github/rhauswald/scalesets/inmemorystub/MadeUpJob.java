package io.github.rhauswald.scalesets.inmemorystub;

import io.github.rhauswald.scalesets.api.JobDetails;
import io.github.rhauswald.scalesets.inmemorystub.JobAsSeenByGitHub.State;

import java.time.Instant;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;

// A job as the made-up GitHub keeps it, from queued to finished. Used under the made-up GitHub's lock.
final class MadeUpJob {

    private final long runnerRequestId;
    private final JobToQueue what;
    private final Instant queueTime;
    private State state = State.WAITING;
    private int scaleSetId;
    private Optional<MadeUpRunner> runner = Optional.empty();
    private int assignments;
    private Optional<Instant> scaleSetAssignTime = Optional.empty();
    private Optional<Instant> runnerAssignTime = Optional.empty();
    private Optional<Instant> finishTime = Optional.empty();
    private Optional<String> result = Optional.empty();

    MadeUpJob(long runnerRequestId, JobToQueue what, Instant queueTime) {
        this.runnerRequestId = runnerRequestId;
        this.what = what;
        this.queueTime = queueTime;
    }

    void offerTo(int newScaleSetId) {
        state = State.AVAILABLE;
        scaleSetId = newScaleSetId;
    }

    void assign(Instant now) {
        state = State.ASSIGNED;
        assignments++;
        scaleSetAssignTime = Optional.of(now);
    }

    void start(MadeUpRunner newRunner, Instant now) {
        state = State.RUNNING;
        runner = Optional.of(newRunner);
        runnerAssignTime = Optional.of(now);
    }

    void finish(String newResult, Instant now) {
        state = State.FINISHED;
        result = Optional.of(newResult);
        finishTime = Optional.of(now);
    }

    void requeue() {
        state = State.WAITING;
        scaleSetId = 0;
        scaleSetAssignTime = Optional.empty();
    }

    boolean isHeldBy(int someScaleSetId) {
        return scaleSetId == someScaleSetId && switch (state) {
            case AVAILABLE, ASSIGNED, RUNNING -> true;
            case WAITING, FINISHED -> false;
        };
    }

    JobDetails details() {
        return new JobDetails(runnerRequestId, what.repositoryName(), what.ownerName(),
                "made-up-job-" + runnerRequestId, what.jobWorkflowRef(), what.jobDisplayName(), runnerRequestId, "push", what.labels(),
                Optional.of(queueTime), scaleSetAssignTime, runnerAssignTime, finishTime);
    }

    JobAsSeenByGitHub seen() {
        return new JobAsSeenByGitHub(runnerRequestId, state,
                scaleSetId == 0 ? OptionalInt.empty() : OptionalInt.of(scaleSetId),
                runner.map(r -> OptionalLong.of(r.id())).orElse(OptionalLong.empty()), assignments, result);
    }

    long runnerRequestId() {
        return runnerRequestId;
    }

    JobToQueue what() {
        return what;
    }

    State state() {
        return state;
    }

    int scaleSetId() {
        return scaleSetId;
    }

    Optional<MadeUpRunner> runner() {
        return runner;
    }

    int assignments() {
        return assignments;
    }
}
