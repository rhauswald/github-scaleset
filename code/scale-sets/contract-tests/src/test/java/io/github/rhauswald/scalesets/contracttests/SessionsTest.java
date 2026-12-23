package io.github.rhauswald.scalesets.contracttests;

import io.github.rhauswald.scalesets.api.JobMessage;
import io.github.rhauswald.scalesets.api.JobMessage.JobAssigned;
import io.github.rhauswald.scalesets.api.KnownFailure;
import io.github.rhauswald.scalesets.api.MessageSession;
import io.github.rhauswald.scalesets.api.RequestFailedException;
import io.github.rhauswald.scalesets.api.ScaleSetMessage;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static io.github.rhauswald.scalesets.contracttests.Scenario.LONG_TIMEOUT_MINUTES;
import static io.github.rhauswald.scalesets.contracttests.Scenario.SOON;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Sessions and their messages.
class SessionsTest {

    @Test
    void aSecondSessionIsRefusedUntilTheFirstIsClosed() throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial scaleSet = scenario.scaleSet();

            RequestFailedException refused = assertThrows(RequestFailedException.class,
                    () -> scenario.service().openMessageSession(scaleSet.id(), "second"));
            scaleSet.closeSession();
            scaleSet.openSessionAgain();

            assertTrue(refused.is(KnownFailure.CONFLICT));
            assertEquals(409, refused.response().orElseThrow().status());
        }
    }

    @Test
    void aMessageComesAgainUntilItIsDeleted() throws Exception {
        try (Scenario scenario = new Scenario()) {
            MessageSession session = scenario.scaleSet().session();
            session.nextMessage(0, 1);
            scenario.queueJob();

            ScaleSetMessage first = firstMessage(scenario, session);
            ScaleSetMessage again = firstMessage(scenario, session);
            session.deleteMessage(first.messageId());
            Optional<ScaleSetMessage> afterDeleting = session.nextMessage(0, 1);

            assertEquals(1, first.jobsAssigned().size());
            assertEquals(first.messageId(), again.messageId());
            assertEquals(jobsIn(first), jobsIn(again));
            assertTrue(afterDeleting.isEmpty(), "A deleted message came again.");
        }
    }

    @Test
    void sixtyJobsAtOnceAreAllAssignedWithAtMostFiftyMessagesAtATime() throws Exception {
        try (Scenario scenario = new Scenario()) {
            ScaleSetOnTrial scaleSet = scenario.scaleSet();
            scaleSet.offer(100);
            scenario.startJobs(60, LONG_TIMEOUT_MINUTES);

            scaleSet.await(JobAssigned.class, 60, SOON);

            scenario.note("jobs told with JobAssigned, of 60", scaleSet.toldSoFar(JobAssigned.class).size());
            scenario.note("most job messages at once", scaleSet.mostJobMessagesAtOnce());
            assertEquals(60, scaleSet.assignedJobsAsLastTold());
            assertTrue(scaleSet.mostJobMessagesAtOnce() <= 50);
        }
    }

    private static ScaleSetMessage firstMessage(Scenario scenario, MessageSession session) throws Exception {
        Instant end = scenario.now().plus(SOON);
        while (true) {
            Optional<ScaleSetMessage> message = session.nextMessage(0, 1);
            if (message.isPresent()) {
                return message.get();
            }
            assertTrue(scenario.now().isBefore(end), "No message came.");
        }
    }

    private static List<Long> jobsIn(ScaleSetMessage message) {
        return message.jobsAssigned().stream().map(JobMessage::job).map(job -> job.runnerRequestId()).toList();
    }
}
