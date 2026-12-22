package io.github.rhauswald.scalesets.inmemorystub;

import io.github.rhauswald.scalesets.api.JitRunnerConfig;
import io.github.rhauswald.scalesets.api.JitRunnerSetting;
import io.github.rhauswald.scalesets.api.Label;
import io.github.rhauswald.scalesets.api.MessageSession;
import io.github.rhauswald.scalesets.api.ScaleSetMessage;
import io.github.rhauswald.scalesets.api.ScaleSetService;
import io.github.rhauswald.scalesets.api.ScaleSetStatistics;
import io.github.rhauswald.scalesets.api.ScaleSetToWrite;
import io.github.rhauswald.scalesets.inmemorystub.JobAsSeenByGitHub.State;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JobsAtAMadeUpGitHubTest {

    private final MadeUpGitHub gitHub = new MadeUpGitHub();
    private final ScaleSetService service = gitHub.service();

    @Test
    void aJobGoesFromAvailableToAssignedToStartedToCompleted() throws Exception {
        int id = scaleSet("macos", "macos", "arm64");
        MessageSession session = service.openMessageSession(id, "owner");
        long job = gitHub.queueJob(JobToQueue.labelled("macos").named("test"));

        ScaleSetMessage available = handled(session, 0);
        List<Long> acquired = session.acquireJobs(List.of(job));
        ScaleSetMessage assigned = handled(session, available.messageId());
        JitRunnerConfig config = service.generateJitRunnerConfig(id, new JitRunnerSetting("runner-1", "_work"));
        Optional<Long> started = gitHub.runnerConnects(config.encodedJitConfig());
        ScaleSetMessage running = handled(session, assigned.messageId());
        gitHub.jobFinishes(job, "succeeded");
        ScaleSetMessage completed = handled(session, running.messageId());

        assertEquals("test", available.jobsAvailable().getFirst().job().jobDisplayName());
        assertEquals(List.of("macos"), available.jobsAvailable().getFirst().job().requestLabels());
        assertEquals(List.of(job), acquired);
        assertEquals(job, assigned.jobsAssigned().getFirst().job().runnerRequestId());
        assertEquals(1, assigned.statistics().orElseThrow().totalAssignedJobs());
        assertEquals(Optional.of(job), started);
        assertEquals("runner-1", running.jobsStarted().getFirst().runnerName());
        assertEquals(new ScaleSetStatistics(0, 1, 1, 1, 1, 1, 0), running.statistics().orElseThrow());
        assertEquals("succeeded", completed.jobsCompleted().getFirst().result());
        assertEquals(new ScaleSetStatistics(0, 0, 0, 0, 0, 0, 0), completed.statistics().orElseThrow());
        assertEquals(List.of(), gitHub.runners());
        assertEquals(State.FINISHED, gitHub.job(job).state());
    }

    @Test
    void aJobWaitsForAScaleSetThatReportedCapacity() throws Exception {
        int id = scaleSet("macos", "macos");
        MessageSession session = service.openMessageSession(id, "owner");
        long job = gitHub.queueJob(JobToQueue.labelled("macos"));

        Optional<ScaleSetMessage> withoutCapacity = session.nextMessage(0, 0);
        List<Long> waitingBefore = gitHub.jobsWaiting();
        Optional<ScaleSetMessage> withCapacity = session.nextMessage(0, 1);

        assertEquals(Optional.empty(), withoutCapacity);
        assertEquals(List.of(job), waitingBefore);
        assertEquals(job, withCapacity.orElseThrow().jobsAvailable().getFirst().job().runnerRequestId());
        assertEquals(List.of(), gitHub.jobsWaiting());
    }

    @Test
    void aJobGoesOnlyToAScaleSetWithAllItsLabels() throws Exception {
        int linux = scaleSet("linux", "linux", "x64");
        int mac = scaleSet("mac", "macos", "arm64");
        MessageSession linuxSession = service.openMessageSession(linux, "owner");
        MessageSession macSession = service.openMessageSession(mac, "owner");
        linuxSession.nextMessage(0, 5);
        macSession.nextMessage(0, 5);

        long job = gitHub.queueJob(JobToQueue.labelled("MACOS", "arm64"));
        long nowhere = gitHub.queueJob(JobToQueue.labelled("macos", "x64"));

        assertEquals(OptionalInt.of(mac), gitHub.job(job).scaleSetId());
        assertEquals(List.of(nowhere), gitHub.jobsWaiting());
    }

    @Test
    void jobsForALabelTwoScaleSetsShareAreSpreadOverBoth() throws Exception {
        int first = scaleSet("first", "shared");
        int second = scaleSet("second", "shared");
        MessageSession firstSession = service.openMessageSession(first, "owner");
        MessageSession secondSession = service.openMessageSession(second, "owner");
        firstSession.nextMessage(0, 1);
        secondSession.nextMessage(0, 1);

        long one = gitHub.queueJob(JobToQueue.labelled("shared"));
        long two = gitHub.queueJob(JobToQueue.labelled("shared"));
        long three = gitHub.queueJob(JobToQueue.labelled("shared"));
        ScaleSetMessage toFirst = handled(firstSession, 0);
        ScaleSetMessage toSecond = handled(secondSession, 0);

        assertNotEquals(gitHub.job(one).scaleSetId(), gitHub.job(two).scaleSetId());
        assertEquals(1, toFirst.jobsAvailable().size());
        assertEquals(1, toSecond.jobsAvailable().size());
        assertEquals(List.of(three), gitHub.jobsWaiting());
    }

    @Test
    void aFinishedJobMakesRoomForTheNext() throws Exception {
        int id = scaleSet("macos", "macos");
        MessageSession session = service.openMessageSession(id, "owner");
        session.nextMessage(0, 1);
        long first = gitHub.queueJob(JobToQueue.labelled("macos"));
        long second = gitHub.queueJob(JobToQueue.labelled("macos"));
        session.acquireJobs(List.of(first));
        gitHub.runnerConnects(service.generateJitRunnerConfig(id, new JitRunnerSetting("r", "_work"))
                .encodedJitConfig());

        gitHub.jobFinishes(first, "failed");

        assertEquals(State.AVAILABLE, gitHub.job(second).state());
        assertEquals(Optional.of("failed"), gitHub.job(first).result());
    }

    @Test
    void aCanceledAssignmentIsQueuedAgainUntilItWasAssignedThreeTimes() throws Exception {
        int id = scaleSet("macos", "macos");
        MessageSession session = service.openMessageSession(id, "owner");
        session.nextMessage(0, 1);
        long job = gitHub.queueJob(JobToQueue.labelled("macos"));
        long lastMessageId = handled(session, 0).messageId();
        for (int assignment = 1; assignment <= CourseOfJobs.MOST_ASSIGNMENTS; assignment++) {
            session.acquireJobs(List.of(job));
            gitHub.cancelAssignment(job);
            ScaleSetMessage canceled = handled(session, lastMessageId);
            lastMessageId = canceled.messageId();

            assertEquals("canceled", canceled.jobsCompleted().getFirst().result());
            assertEquals(assignment, gitHub.job(job).assignments());
            assertEquals(assignment < CourseOfJobs.MOST_ASSIGNMENTS ? 1 : 0, canceled.jobsAvailable().size(),
                    "A job canceled before its third assignment is offered again.");
        }

        assertEquals(State.FINISHED, gitHub.job(job).state());
        assertEquals(Optional.of("canceled"), gitHub.job(job).result());
        assertTrue(gitHub.jobsWaiting().isEmpty());
    }

    @Test
    void aRunnerThatConnectedFirstTakesTheNextAssignedJob() throws Exception {
        int id = scaleSet("macos", "macos");
        MessageSession session = service.openMessageSession(id, "owner");
        session.nextMessage(0, 1);
        Optional<Long> nothingYet = gitHub.runnerConnects(service.generateJitRunnerConfig(id,
                new JitRunnerSetting("early", "_work")).encodedJitConfig());
        long job = gitHub.queueJob(JobToQueue.labelled("macos"));

        session.acquireJobs(List.of(job));

        assertEquals(Optional.empty(), nothingYet);
        assertEquals(State.RUNNING, gitHub.job(job).state());
        assertEquals(new ScaleSetStatistics(0, 1, 1, 1, 1, 1, 0), gitHub.statisticsOf(id));
    }

    private int scaleSet(String name, String... labels) throws Exception {
        List<Label> asLabels = Arrays.stream(labels).map(Label::named).toList();
        return service.createScaleSet(ScaleSetToWrite.named(name, 1, asLabels)).id();
    }

    private static ScaleSetMessage handled(MessageSession session, long lastMessageId) throws Exception {
        ScaleSetMessage message = session.nextMessage(lastMessageId, 1).orElseThrow();
        session.deleteMessage(message.messageId());
        return message;
    }
}
