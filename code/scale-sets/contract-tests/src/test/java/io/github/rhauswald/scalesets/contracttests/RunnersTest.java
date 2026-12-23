package io.github.rhauswald.scalesets.contracttests;

import io.github.rhauswald.scalesets.api.JitRunnerConfig;
import io.github.rhauswald.scalesets.api.JobMessage.JobAssigned;
import io.github.rhauswald.scalesets.api.JobMessage.JobCompleted;
import io.github.rhauswald.scalesets.api.JobMessage.JobStarted;
import io.github.rhauswald.scalesets.api.KnownFailure;
import io.github.rhauswald.scalesets.api.RequestFailedException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static io.github.rhauswald.scalesets.contracttests.JobsWithoutARunnerTest.LEAST;
import static io.github.rhauswald.scalesets.contracttests.JobsWithoutARunnerTest.MOST;
import static io.github.rhauswald.scalesets.contracttests.Scenario.A_WHILE;
import static io.github.rhauswald.scalesets.contracttests.Scenario.SOON;
import static io.github.rhauswald.scalesets.contracttests.Scenario.assertBetween;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

// What GitHub does with a job once a runner is there for it.
class RunnersTest {

    @ParameterizedTest
    @CsvSource({"succeeded, succeeded, success", "failed, failed, failure", "canceled, canceled, cancelled",
            "skipped, skipped, skipped", "abandoned, failed, failure"})
    void theResultARunnerReportsIsFinal(String reported, String told, String shown) throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial scaleSet = scenario.scaleSet();
            scaleSet.offer(1);
            QueuedJobs job = scenario.queueJob();
            RunnerOnTrial runner = scenario.runnerWithAJob(scaleSet);
            runner.accept();
            Instant accepted = scenario.now();
            Told started = scaleSet.await(JobStarted.class, 1, SOON).orElseThrow();
            runner.report(reported);
            Instant ended = scenario.now();

            Told completed = scaleSet.await(JobCompleted.class, 1, SOON).orElseThrow();

            scenario.note("from accepting to JobStarted", Duration.between(accepted, started.at()));
            scenario.note("from reporting " + reported + " to JobCompleted", Duration.between(ended, completed.at()));
            assertEquals(told, ((JobCompleted) completed.message()).result());
            assertEquals(new QueuedJobs.JobOnThePage("completed", Optional.of(shown)),
                    scenario.awaitStatus(job, "completed", SOON));
            assertEquals(Optional.empty(), scaleSet.await(JobAssigned.class, 2, A_WHILE));
        }
    }

    @Test
    void aRunnerThatWasSentAJobCannotBeRemovedEvenIfItNeverAccepted() throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial scaleSet = scenario.scaleSet();
            scaleSet.offer(1);
            scenario.queueJob();
            JitRunnerConfig config = scenario.jitConfig(scaleSet);
            scenario.runnerWithAJob(scaleSet, config);

            RequestFailedException refused = assertThrows(RequestFailedException.class,
                    () -> scenario.service().removeRunner(config.runner().orElseThrow().id()));

            assertTrue(refused.is(KnownFailure.JOB_STILL_RUNNING));
            assertEquals(400, refused.response().orElseThrow().status());
        }
    }

    // Being sent to a runner does not start the job: the 300 seconds bring it back as without a runner.
    @Test
    void aJobSentToARunnerThatNeverAcceptsIsTakenBackToo() throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial scaleSet = scenario.scaleSet();
            scaleSet.offer(1);
            QueuedJobs job = scenario.queueJob();
            scenario.runnerWithAJob(scaleSet).disconnect();

            Told completed = scaleSet.await(JobCompleted.class, 1, MOST).orElseThrow();
            Told assigned = scaleSet.toldSoFar(JobAssigned.class).getFirst();

            Duration held = Duration.between(assigned.at(), completed.at());
            scenario.note("from JobAssigned to JobCompleted", held);
            assertEquals("canceled", ((JobCompleted) completed.message()).result());
            assertBetween(LEAST, held, MOST);
            assertTrue(scaleSet.await(JobAssigned.class, 2, SOON).isPresent(), "The job was not assigned again.");
            assertEquals("queued", job.onThePage().getFirst().status());
        }
    }

    @Test
    @Tag("only-at-github")
    void aJobOfFiveMinutesWhoseRunnerFallsSilentIsCancelledAfterTen() throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial scaleSet = scenario.scaleSet();
            scaleSet.offer(1);
            QueuedJobs job = scenario.queueJob(5);
            scenario.runnerWithAJob(scaleSet).accept();
            Instant accepted = scenario.now();

            QueuedJobs.JobOnThePage ended = scenario.awaitStatus(job, "completed", Duration.ofMinutes(15));

            Duration held = Duration.between(accepted, scenario.now());
            scenario.note("from accepting to the end", held);
            assertEquals(new QueuedJobs.JobOnThePage("completed", Optional.of("cancelled")), ended);
            assertBetween(Duration.ofSeconds(570), held, Duration.ofSeconds(690));
        }
    }
}
