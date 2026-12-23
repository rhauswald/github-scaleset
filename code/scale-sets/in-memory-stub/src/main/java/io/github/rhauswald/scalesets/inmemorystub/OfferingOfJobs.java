package io.github.rhauswald.scalesets.inmemorystub;

import io.github.rhauswald.scalesets.api.JobMessage;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

// Queues jobs and gives each waiting one, in the order queued, to a scale set that fits it and has room: the capacity
// of its last poll minus the jobs it holds, running ones included (measured on 2026-12-23). The job is assigned at
// once, unless the test asked for jobs to be offered first. Made up: when several scale sets fit, the one with the most
// room gets the job (the lowest ID among equals); GitHub spreads the jobs by a rule not found. Used under the made-up
// GitHub's lock.
final class OfferingOfJobs {

    private final StateOfAMadeUpGitHub state;
    private final RunnersOfJobs runners;
    private boolean offersFirst;

    OfferingOfJobs(StateOfAMadeUpGitHub state, RunnersOfJobs runners) {
        this.state = state;
        this.runners = runners;
    }

    void offerFirst() {
        offersFirst = true;
    }

    long queue(JobToQueue what) {
        long id = state.nextRunnerRequestId();
        state.jobs().put(id, new MadeUpJob(id, what));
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
                if (offersFirst) {
                    scaleSet.messages().add(new JobMessage.JobAvailable(StateOfAMadeUpGitHub.ADDRESS
                            + "/runnerscalesets/" + scaleSet.id() + "/acquirejobs", job.details()));
                } else {
                    assign(job, scaleSet);
                }
            });
        }
    }

    void assign(MadeUpJob job, MadeUpScaleSet scaleSet) {
        job.assign(state.now());
        scaleSet.messages().add(new JobMessage.JobAssigned(job.details()));
        runners.sendAssignedJobs(scaleSet.id());
    }

    // The jobs offered to a deleted scale set and not acquired wait again. Those assigned to it stay assigned until
    // their time without a runner is over, as measured at GitHub.
    void takeBackOffersOf(int scaleSetId) {
        for (MadeUpJob job : state.jobs().values()) {
            if (job.scaleSetId() == scaleSetId && job.state() == JobAsSeenByGitHub.State.AVAILABLE) {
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
