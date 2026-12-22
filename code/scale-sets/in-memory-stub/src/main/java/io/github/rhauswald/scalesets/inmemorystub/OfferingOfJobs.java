package io.github.rhauswald.scalesets.inmemorystub;

import io.github.rhauswald.scalesets.api.JobMessage;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

// Queues jobs and offers each waiting one, in the order queued, to a scale set that fits it and has room: the
// capacity of its last poll minus the jobs it holds. When several fit, the one with the most room gets it (the lowest
// ID among equals), so jobs for a shared label spread over the scale sets. Used under the made-up GitHub's lock.
final class OfferingOfJobs {

    private final StateOfAMadeUpGitHub state;

    OfferingOfJobs(StateOfAMadeUpGitHub state) {
        this.state = state;
    }

    long queue(JobToQueue what) {
        long id = state.nextRunnerRequestId();
        state.jobs().put(id, new MadeUpJob(id, what, state.now()));
        offerWaitingJobs();
        return id;
    }

    void offerWaitingJobs() {
        Comparator<MadeUpScaleSet> byRoom = Comparator.comparingInt(this::roomOf);
        for (MadeUpJob job : state.jobs().values()) {
            if (job.state() != JobAsSeenByGitHub.State.WAITING) {
                continue;
            }
            Optional<MadeUpScaleSet> chosen = state.scaleSets().values().stream()
                    .filter(scaleSet -> scaleSet.fits(job.what().labels()) && roomOf(scaleSet) > 0)
                    .max(byRoom.thenComparing(Comparator.comparingInt(MadeUpScaleSet::id).reversed()));
            chosen.ifPresent(scaleSet -> {
                job.offerTo(scaleSet.id());
                scaleSet.messages().add(new JobMessage.JobAvailable(
                        StateOfAMadeUpGitHub.ADDRESS + "/runnerscalesets/" + scaleSet.id() + "/acquirejobs",
                        job.details()));
            });
        }
    }

    // The jobs offered to the scale set and not acquired wait again, as do, when it goes away, those acquired and
    // not started. Running jobs keep their runners.
    void takeBackJobsOf(int scaleSetId, boolean alsoAcquired) {
        for (MadeUpJob job : state.jobs().values()) {
            if (job.scaleSetId() == scaleSetId && switch (job.state()) {
                case AVAILABLE -> true;
                case ASSIGNED -> alsoAcquired;
                case WAITING, RUNNING, FINISHED -> false;
            }) {
                job.requeue();
            }
        }
        offerWaitingJobs();
    }

    List<Long> waiting() {
        return state.jobs().values().stream()
                .filter(job -> job.state() == JobAsSeenByGitHub.State.WAITING)
                .map(MadeUpJob::runnerRequestId)
                .toList();
    }

    private int roomOf(MadeUpScaleSet scaleSet) {
        long held = state.jobs().values().stream().filter(job -> job.isHeldBy(scaleSet.id())).count();
        return scaleSet.reportedCapacity() - (int) held;
    }
}
