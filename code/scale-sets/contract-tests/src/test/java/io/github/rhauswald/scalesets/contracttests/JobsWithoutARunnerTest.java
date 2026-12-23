package io.github.rhauswald.scalesets.contracttests;

import io.github.rhauswald.scalesets.api.JobMessage.JobAssigned;
import io.github.rhauswald.scalesets.api.JobMessage.JobCompleted;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static io.github.rhauswald.scalesets.contracttests.Scenario.A_WHILE;
import static io.github.rhauswald.scalesets.contracttests.Scenario.SOON;
import static io.github.rhauswald.scalesets.contracttests.Scenario.assertBetween;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

// What becomes of a job that was assigned and that no runner takes: GitHub waits 300 seconds and nothing shortens it.
// The range leaves room for messages that come only with the next poll.
class JobsWithoutARunnerTest {

    static final Duration LEAST = Duration.ofSeconds(240);
    static final Duration MOST = Duration.ofSeconds(390);

    @Test
    void afterFiveMinutesTheJobIsTakenBackAndAssignedAgain() throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial scaleSet = scenario.scaleSet();
            scaleSet.offer(1);
            scenario.queueJob();
            Told assigned = scaleSet.await(JobAssigned.class, 1, SOON).orElseThrow();

            Told completed = scaleSet.await(JobCompleted.class, 1, MOST).orElseThrow();
            Told again = scaleSet.await(JobAssigned.class, 2, MOST).orElseThrow();

            Duration held = Duration.between(assigned.at(), completed.at());
            scenario.note("from JobAssigned to JobCompleted", held);
            scenario.note("from JobCompleted to the next JobAssigned", Duration.between(completed.at(), again.at()));
            assertEquals("canceled", ((JobCompleted) completed.message()).result());
            assertBetween(LEAST, held, MOST);
        }
    }

    // Then the job is stuck with this scale set: nobody else gets it.
    @Test
    void theThirdAssignmentIsNotTakenBack() throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial scaleSet = scenario.scaleSet();
            ScaleSetOnTrial other = scenario.scaleSet();
            scaleSet.offer(1);
            QueuedJobs job = scenario.queueJob();
            scaleSet.await(JobAssigned.class, 3, SOON.plus(MOST).plus(MOST)).orElseThrow();
            other.offer(1);

            Optional<Told> takenBack = scaleSet.await(JobCompleted.class, 3, MOST);

            assertEquals(Optional.empty(), takenBack);
            assertEquals(List.of(), other.toldSoFar(JobAssigned.class));
            assertEquals("queued", job.onThePage().getFirst().status());
            RunnerOnTrial late = scenario.runner(scenario.jitConfig(scaleSet));
            late.connect();
            boolean sent = late.isSentAJob(SOON);
            scenario.note("a late runner is sent the job", sent);
            assertTrue(sent, "A late runner was not sent the job.");
        }
    }

    // Two Macs offer a place for the same label, and the one that got the job cannot take it.
    @Test
    void theJobGoesToAnotherScaleSetWhenTheFirstOffersZero() throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial first = scenario.scaleSet();
            ScaleSetOnTrial other = scenario.scaleSet();
            first.offer(1);
            scenario.queueJob();
            Told assigned = first.await(JobAssigned.class, 1, SOON).orElseThrow();
            first.offer(0);
            other.offer(1);

            Told moved = other.await(JobAssigned.class, 1, MOST).orElseThrow();

            Duration held = Duration.between(assigned.at(), moved.at());
            scenario.note("from the first JobAssigned to the other's", held);
            assertBetween(LEAST, held, MOST);
            assertEquals(Optional.empty(), first.await(JobAssigned.class, 2, A_WHILE));
        }
    }

    @Test
    void deletingTheScaleSetDoesNotFreeItsJobSooner() throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial first = scenario.scaleSet();
            ScaleSetOnTrial other = scenario.scaleSet();
            first.offer(1);
            scenario.queueJob();
            Told assigned = first.await(JobAssigned.class, 1, SOON).orElseThrow();
            scenario.delete(first);
            other.offer(1);

            Told moved = other.await(JobAssigned.class, 1, MOST).orElseThrow();

            Duration held = Duration.between(assigned.at(), moved.at());
            scenario.note("from the first JobAssigned to the other's", held);
            assertBetween(LEAST, held, MOST);
        }
    }

    @Test
    void removingARunnerThatNeverConnectedDoesNotFreeTheJobSooner() throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial scaleSet = scenario.scaleSet();
            scaleSet.offer(1);
            scenario.queueJob();
            Told assigned = scaleSet.await(JobAssigned.class, 1, SOON).orElseThrow();
            scenario.service().removeRunner(scenario.jitConfig(scaleSet).runner().orElseThrow().id());

            Told completed = scaleSet.await(JobCompleted.class, 1, MOST).orElseThrow();

            Duration held = Duration.between(assigned.at(), completed.at());
            scenario.note("from JobAssigned to JobCompleted", held);
            assertBetween(LEAST, held, MOST);
        }
    }
}
