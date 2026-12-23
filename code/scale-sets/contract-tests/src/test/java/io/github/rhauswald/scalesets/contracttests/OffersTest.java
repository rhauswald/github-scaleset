package io.github.rhauswald.scalesets.contracttests;

import io.github.rhauswald.scalesets.api.JobMessage.JobAssigned;
import io.github.rhauswald.scalesets.api.JobMessage.JobAvailable;
import io.github.rhauswald.scalesets.api.JobMessage.JobCompleted;
import io.github.rhauswald.scalesets.api.JobMessage.JobStarted;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static io.github.rhauswald.scalesets.contracttests.Scenario.A_WHILE;
import static io.github.rhauswald.scalesets.contracttests.Scenario.SOON;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

// When GitHub gives a scale set a job, and what does and does not withdraw an offer.
class OffersTest {

    private static final Duration UNTIL_THE_POLL_ARRIVED = Duration.ofSeconds(10);

    @Test
    void anOfferedPlaceGetsTheJobWithoutBeingAskedFirst() throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial scaleSet = scenario.scaleSet();
            scaleSet.offer(1);
            scenario.pause(UNTIL_THE_POLL_ARRIVED);
            Instant queued = scenario.now();
            scenario.queueJob();

            Told assigned = scaleSet.await(JobAssigned.class, 1, SOON).orElseThrow();

            scenario.note("from starting the workflow to JobAssigned", Duration.between(queued, assigned.at()));
            assertTrue(assigned.message().job().scaleSetAssignTime().isPresent(), "It has the time of assigning.");
            assertTrue(assigned.message().job().queueTime().isEmpty(), "It has no time of queueing.");
            assertEquals(List.of(), scaleSet.toldSoFar(JobAvailable.class));
        }
    }

    @Test
    void withCapacityZeroNoJobComesUntilAPlaceIsOffered() throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial scaleSet = scenario.scaleSet();
            scaleSet.offer(0);
            scenario.queueJob();
            Optional<Told> withoutAPlace = scaleSet.await(JobAssigned.class, 1, A_WHILE);

            Instant offered = scaleSet.offer(1);
            Told withAPlace = scaleSet.await(JobAssigned.class, 1, SOON).orElseThrow();

            scenario.note("from offering 1 to JobAssigned", Duration.between(offered, withAPlace.at()));
            assertEquals(Optional.empty(), withoutAPlace);
        }
    }

    @Test
    void cuttingOffThePollDoesNotWithdrawTheOffer() throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial scaleSet = scenario.scaleSet();
            scaleSet.offer(1);
            scenario.pause(UNTIL_THE_POLL_ARRIVED);
            scaleSet.cutOffThePoll();
            scenario.queueJob();
            scenario.pause(A_WHILE);

            assertEquals(1, scaleSet.assignedJobsInANewSession());
        }
    }

    @Test
    void closingTheSessionDoesNotWithdrawTheOffer() throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial scaleSet = scenario.scaleSet();
            scaleSet.offer(1);
            scenario.pause(UNTIL_THE_POLL_ARRIVED);
            scaleSet.closeSession();
            scenario.queueJob();
            scenario.pause(A_WHILE);
            scaleSet.openSessionAgain();

            assertEquals(1, scaleSet.session().session().statistics().orElseThrow().totalAssignedJobs());
        }
    }

    // So a program that has room for one more offers one more than it runs.
    @Test
    void aBusyRunnerUsesUpTheCapacity() throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial scaleSet = scenario.scaleSet();
            scaleSet.offer(1);
            scenario.queueJob();
            RunnerOnTrial runner = scenario.runnerWithAJob(scaleSet);
            runner.accept();
            scaleSet.await(JobStarted.class, 1, SOON).orElseThrow();
            scenario.queueJob();

            Optional<Told> withOne = scaleSet.await(JobAssigned.class, 2, A_WHILE);
            scaleSet.offer(2);
            Optional<Told> withTwo = scaleSet.await(JobAssigned.class, 2, SOON);
            scaleSet.offer(0);
            Optional<Told> ended = scaleSet.await(JobCompleted.class, 1, A_WHILE);
            runner.report("succeeded");

            assertEquals(Optional.empty(), withOne);
            assertTrue(withTwo.isPresent(), "No second job came although 2 were offered.");
            assertEquals(Optional.empty(), ended, "Offering 0 ended the running job.");
        }
    }

    @Test
    void aPollWithCapacityZeroWithdrawsTheOffer() throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial scaleSet = scenario.scaleSet();
            scaleSet.offer(1);
            scenario.pause(UNTIL_THE_POLL_ARRIVED);
            scaleSet.offer(0);
            scenario.pause(UNTIL_THE_POLL_ARRIVED);
            scenario.queueJob();

            assertEquals(Optional.empty(), scaleSet.await(JobAssigned.class, 1, A_WHILE));
            assertEquals(0, scaleSet.assignedJobsInANewSession());
        }
    }
}
