package io.github.rhauswald.scalesets.contracttests;

import io.github.rhauswald.scalesets.api.JitRunnerConfig;
import io.github.rhauswald.scalesets.api.JobMessage.JobAssigned;
import io.github.rhauswald.scalesets.api.JobMessage.JobCompleted;
import io.github.rhauswald.scalesets.api.JobMessage.JobStarted;
import io.github.rhauswald.scalesets.api.KnownFailure;
import io.github.rhauswald.scalesets.api.Label;
import io.github.rhauswald.scalesets.api.MessageSession;
import io.github.rhauswald.scalesets.api.RequestFailedException;
import io.github.rhauswald.scalesets.api.RunnerScaleSet;
import io.github.rhauswald.scalesets.api.ScaleSetMessage;
import io.github.rhauswald.scalesets.api.ScaleSetToWrite;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static io.github.rhauswald.scalesets.contracttests.Scenario.A_WHILE;
import static io.github.rhauswald.scalesets.contracttests.Scenario.LONG_TIMEOUT_MINUTES;
import static io.github.rhauswald.scalesets.contracttests.Scenario.SOON;

// Questions about GitHub nobody has an answer to yet. These only write down what happens; an answer that comes out the
// same several times becomes a scenario with asserts, and the made-up GitHub follows it.
@Tag("only-at-github")
@Tag("exploration")
class ExplorationsTest {

    private static final Duration LONGEST_WITHOUT_A_RUNNER = Duration.ofSeconds(390);

    // Jobs come one after the other while the offer is withdrawn. The last one assigned tells how long an offer can
    // outlive the poll that withdraws it.
    @Test
    void howLongAnOfferOutlivesItsWithdrawal() throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial scaleSet = scenario.scaleSet();
            scaleSet.offer(100);
            for (int i = 0; i < 10; i++) {
                scenario.startJobs(1, LONG_TIMEOUT_MINUTES);
            }
            scaleSet.await(JobAssigned.class, 3, SOON).orElseThrow();
            Instant withdrawn = scaleSet.offer(0);
            for (int i = 0; i < 10; i++) {
                scenario.startJobs(1, LONG_TIMEOUT_MINUTES);
            }
            scenario.pause(A_WHILE);

            List<Instant> assigned = scaleSet.toldSoFar(JobAssigned.class).stream()
                    .map(one -> one.message().job().scaleSetAssignTime().orElseThrow()).sorted().toList();
            scenario.note("of 20 jobs, told as assigned", assigned.size());
            scenario.note("of 20 jobs, assigned after the poll with 0 began",
                    assigned.stream().filter(at -> at.isAfter(withdrawn)).count());
            scenario.note("from the poll with 0 to the last assignment",
                    Duration.between(withdrawn, assigned.getLast()));
            scenario.note("assigned by the statistics of a new session", scaleSet.assignedJobsInANewSession());
        }
    }

    @Test
    void whichOfTwoScaleSetsWins() throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial older = scenario.scaleSet();
            ScaleSetOnTrial newer = scenario.scaleSet();
            older.offer(10);
            newer.offer(20);
            scenario.pause(Duration.ofSeconds(10));
            scenario.startJobs(12, LONG_TIMEOUT_MINUTES);
            scenario.pause(A_WHILE);

            scenario.note("of 12 jobs, to the older one that offers 10", older.toldSoFar(JobAssigned.class).size());
            scenario.note("of 12 jobs, to the newer one that offers 20", newer.toldSoFar(JobAssigned.class).size());
        }
    }

    // Whether the capacity counts the runners that are busy or only the free places.
    @Test
    void whetherABusyRunnerUsesUpTheCapacity() throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial scaleSet = scenario.scaleSet();
            scaleSet.offer(1);
            scenario.queueJob();
            RunnerOnTrial runner = scenario.runnerWithAJob(scaleSet);
            runner.accept();
            scaleSet.await(JobStarted.class, 1, SOON).orElseThrow();
            scenario.queueJob();

            boolean second = scaleSet.await(JobAssigned.class, 2, A_WHILE).isPresent();
            scenario.note("second job assigned while one runs and 1 is offered", second);
            scaleSet.offer(0);
            boolean ended = scaleSet.await(JobCompleted.class, 1, A_WHILE).isPresent();
            scenario.note("running job ended by offering 0", ended);
            runner.report("succeeded");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"assigned", "sent", "running"})
    void whatCancellingTheWorkflowTells(String state) throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial scaleSet = scenario.scaleSet();
            scaleSet.offer(1);
            QueuedJobs job = scenario.queueJob();
            scaleSet.await(JobAssigned.class, 1, SOON).orElseThrow();
            if (!state.equals("assigned")) {
                RunnerOnTrial runner = scenario.runnerWithAJob(scaleSet);
                if (state.equals("running")) {
                    runner.accept();
                    scaleSet.await(JobStarted.class, 1, SOON).orElseThrow();
                }
            }
            job.cancel();
            Instant cancelled = scenario.now();

            Optional<Told> completed = scaleSet.await(JobCompleted.class, 1, Duration.ofMinutes(8));

            scenario.note(state + ": from cancelling to JobCompleted", completed.<Object>map(one ->
                    Duration.between(cancelled, one.at())).orElse("none within 8 minutes"));
            completed.ifPresent(one -> scenario.note(state + ": result in JobCompleted",
                    ((JobCompleted) one.message()).result()));
            scenario.note(state + ": status on the page", job.onThePage().getFirst().status());
        }
    }

    // A program that remembers a wrong ID: does it miss a message for good?
    @Test
    void whatALastMessageIdFromTheFutureDoes() throws Exception {
        try (Scenario scenario = new Scenario()) {
            MessageSession session = scenario.scaleSet().session();
            session.nextMessage(0, 1);
            scenario.queueJob();
            scenario.pause(Duration.ofSeconds(20));

            Optional<ScaleSetMessage> ahead = session.nextMessage(1_000_000, 1);
            Optional<ScaleSetMessage> fromTheStart = session.nextMessage(0, 1);

            scenario.note("message after an ID of the future", ahead.isPresent());
            scenario.note("message after 0, asked next", fromTheStart.isPresent());
        }
    }

    @Test
    void whetherAnUndeletedMessageIsSkippedByItsId() throws Exception {
        try (Scenario scenario = new Scenario()) {
            MessageSession session = scenario.scaleSet().session();
            session.nextMessage(0, 1);
            scenario.queueJob();
            scenario.pause(Duration.ofSeconds(20));
            ScaleSetMessage first = session.nextMessage(0, 1).orElseThrow();

            scenario.note("another message after the ID of the undeleted one",
                    session.nextMessage(first.messageId(), 1).isPresent());
        }
    }

    // A restart after closing the session properly: is the undeleted message told to the next session too?
    @Test
    void whetherAnUndeletedMessageComesToTheNextSession() throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial scaleSet = scenario.scaleSet();
            scaleSet.session().nextMessage(0, 1);
            scenario.queueJob();
            scenario.pause(Duration.ofSeconds(20));
            scaleSet.session().nextMessage(0, 1).orElseThrow();
            scaleSet.closeSession();
            scaleSet.openSessionAgain();

            scenario.note("job assigned by the statistics of the next session",
                    scaleSet.session().session().statistics().orElseThrow().totalAssignedJobs());
            scenario.note("undeleted message in the next session",
                    scaleSet.session().nextMessage(0, 0).isPresent());
        }
    }

    @Test
    void whetherAScaleSetReadByItsIdHasStatistics() throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial scaleSet = scenario.scaleSet();
            scenario.note("statistics there", scenario.service().scaleSetWithId(scaleSet.id())
                    .flatMap(RunnerScaleSet::statistics).isPresent());
        }
    }

    // Whether taking the label off the scale set gives its job back before the 300 seconds are over.
    @Test
    void whetherTakingTheLabelOffFreesTheJobSooner() throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial first = scenario.scaleSet();
            ScaleSetOnTrial other = scenario.scaleSet();
            first.offer(1);
            scenario.queueJob();
            Told assigned = first.await(JobAssigned.class, 1, SOON).orElseThrow();
            first.offer(0);
            RunnerScaleSet written = first.session().session().runnerScaleSet().orElseThrow();
            scenario.service().updateScaleSet(first.id(), ScaleSetToWrite.named(written.name(),
                    written.runnerGroupId(), List.of(Label.named(written.name()))));
            other.offer(1);

            scenario.note("from the first JobAssigned to the other's", other
                    .await(JobAssigned.class, 1, LONGEST_WITHOUT_A_RUNNER)
                    .<Object>map(one -> Duration.between(assigned.at(), one.at())).orElse("none within 390 s"));
        }
    }

    // A VM that hangs after its runner connected: can its runner be removed once GitHub took the job back?
    @Test
    void whetherARunnerThatDidNotAcceptCanBeRemovedOnceItsJobIsTakenBack() throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial scaleSet = scenario.scaleSet();
            scaleSet.offer(1);
            scenario.queueJob();
            JitRunnerConfig config = scenario.jitConfig(scaleSet);
            scenario.runnerWithAJob(scaleSet, config);
            scaleSet.offer(0);
            boolean takenBack = scaleSet.await(JobCompleted.class, 1, LONGEST_WITHOUT_A_RUNNER).isPresent();
            scenario.note("job taken back from a runner still connected", takenBack);

            String removal = "accepted";
            try {
                scenario.service().removeRunner(config.runner().orElseThrow().id());
            } catch (RequestFailedException e) {
                removal = "refused as " + e.knownFailures();
            }
            scenario.note("removing the runner then", removal);
        }
    }

    // Beside the silent runner of RunnersTest: tells the job's time limit from GitHub's patience with a silent runner.
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void whatEndsAJobWhoseRunnerNeverReports(boolean renewedAtFirst) throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial scaleSet = scenario.scaleSet();
            scaleSet.offer(1);
            // Renewed, the job's own limit of 5 minutes has to end it. Not renewed, that limit is out of reach.
            boolean renewed = renewedAtFirst;
            QueuedJobs job = scenario.queueJob(renewed ? 5 : LONG_TIMEOUT_MINUTES);
            RunnerOnTrial runner = scenario.runnerWithAJob(scaleSet);
            runner.accept();
            Instant accepted = scenario.now();
            String how = renewed ? "renewed, limit 5 min" : "silent, limit 60 min";
            QueuedJobs.JobOnThePage seen = job.onThePage().getFirst();
            while (!seen.status().equals("completed")
                    && scenario.now().isBefore(accepted.plus(Duration.ofMinutes(renewed ? 20 : 75)))) {
                if (renewed) {
                    try {
                        runner.renew();
                    } catch (IllegalStateException e) {
                        scenario.note(how + ": renewing refused after", Duration.between(accepted, scenario.now()));
                        renewed = false;
                    }
                }
                scenario.pause(Duration.ofSeconds(30));
                seen = job.onThePage().getFirst();
            }
            scenario.note(how + ": status in the end", seen.status() + " " + seen.conclusion().orElse(""));
            scenario.note(how + ": from accepting to the end", Duration.between(accepted, scenario.now()));
        }
    }

    // The Go README says "up to 3 times with incremental delays".
    @Test
    void howOftenAndHowFastAJobWithoutARunnerIsAssignedAgain() throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial scaleSet = scenario.scaleSet();
            scaleSet.offer(1);
            QueuedJobs job = scenario.queueJob();
            for (int time = 1; time <= 5; time++) {
                Optional<Told> assigned = scaleSet.await(JobAssigned.class, time, Duration.ofMinutes(15));
                if (assigned.isEmpty()) {
                    scenario.note("assignment " + time, "none within 15 minutes");
                    break;
                }
                if (time > 1) {
                    scenario.note("delay before assignment " + time, Duration.between(scaleSet
                            .toldSoFar(JobCompleted.class).get(time - 2).at(), assigned.get().at()));
                }
                scenario.note("assignment " + time + " held for", scaleSet
                        .await(JobCompleted.class, time, LONGEST_WITHOUT_A_RUNNER).<Object>map(one ->
                                Duration.between(assigned.get().at(), one.at())).orElse("more than 390 s"));
            }
            scenario.note("status in the end", job.onThePage().getFirst().status());
        }
    }

    // As after a crash: the session is neither polled nor closed.
    @Test
    void howLongAnAbandonedSessionBlocksTheNext() throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial scaleSet = scenario.scaleSet();
            scaleSet.offer(0);
            scenario.pause(Duration.ofSeconds(10));
            scaleSet.cutOffThePoll();
            Instant abandoned = scenario.now();
            while (scenario.now().isBefore(abandoned.plus(Duration.ofMinutes(70)))) {
                scenario.pause(Duration.ofSeconds(30));
                try {
                    scaleSet.openSessionAgain();
                    scenario.note("a new session was opened after", Duration.between(abandoned, scenario.now()));
                    return;
                } catch (RequestFailedException e) {
                    if (!e.is(KnownFailure.CONFLICT)) {
                        throw e;
                    }
                }
            }
            scenario.note("a new session was opened after", "not within 70 minutes");
        }
    }

    // Longer than the tokens of a session and of the Actions service last, so that the client has to renew both.
    @Test
    void whetherASessionStillWorksAfterMoreThanAnHour() throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial scaleSet = scenario.scaleSet();
            String tokenAtFirst = scaleSet.session().session().messageQueueAccessToken();
            scaleSet.offer(1);
            scenario.pause(Duration.ofMinutes(70));
            scenario.queueJob();

            scenario.note("job assigned after 70 minutes", scaleSet.await(JobAssigned.class, 1, SOON).isPresent());
            scenario.note("token of the session renewed meanwhile",
                    !tokenAtFirst.equals(scaleSet.session().session().messageQueueAccessToken()));
        }
    }
}
