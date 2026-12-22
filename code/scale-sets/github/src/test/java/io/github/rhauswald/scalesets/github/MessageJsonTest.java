package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.JobDetails;
import io.github.rhauswald.scalesets.api.JobMessage;
import io.github.rhauswald.scalesets.api.ScaleSetMessage;
import io.github.rhauswald.scalesets.api.ScaleSetStatistics;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

// Follows parseRunnerScaleSetMessageResponse of client.go and the message tests of session_client_test.go.
class MessageJsonTest {

    private static final String JOB = "\"runnerRequestId\":%d,\"repositoryName\":\"repo\",\"ownerName\":\"owner\","
            + "\"jobId\":\"job-%d\",\"jobWorkflowRef\":\"owner/repo/.github/workflows/ci.yml@refs/heads/main\","
            + "\"jobDisplayName\":\"build\",\"workflowRunId\":99,\"eventName\":\"push\","
            + "\"requestLabels\":[\"self-hosted\",\"macos\"],\"queueTime\":\"2026-12-22T09:00:00Z\","
            + "\"scaleSetAssignTime\":\"0001-01-01T00:00:00Z\",\"runnerAssignTime\":\"2026-12-22T09:00:01.25Z\"";

    private static ScaleSetMessage read(String json) {
        return MessageJson.message(json.getBytes(StandardCharsets.UTF_8));
    }

    private static String messageWithBody(String jobs) {
        return "{\"messageId\":5,\"messageType\":\"RunnerScaleSetJobMessages\",\"body\":"
                + StrictJson.JSON.writeValueAsString(jobs) + ",\"statistics\":{\"totalAssignedJobs\":3}}";
    }

    private static JobDetails details(long runnerRequestId) {
        return new JobDetails(runnerRequestId, "repo", "owner", "job-" + runnerRequestId,
                "owner/repo/.github/workflows/ci.yml@refs/heads/main", "build", 99, "push",
                List.of("self-hosted", "macos"), Optional.of(Instant.parse("2026-12-22T09:00:00Z")), Optional.empty(),
                Optional.of(Instant.parse("2026-12-22T09:00:01.25Z")), Optional.empty());
    }

    @Test
    void aMessageWithoutBodyHasOnlyItsIdAndStatistics() {
        ScaleSetMessage message = read("{\"messageId\":1,\"messageType\":\"RunnerScaleSetJobMessages\"}");

        assertEquals(new ScaleSetMessage(1, Optional.empty(), List.of(), List.of(), List.of(), List.of()), message);
    }

    @Test
    void theFourKindsOfJobMessagesAreRead() {
        String jobs = "[{\"messageType\":\"JobAvailable\",\"acquireJobUrl\":\"https://x.example/acquire\","
                + JOB.formatted(1, 1) + "},{\"messageType\":\"JobAssigned\"," + JOB.formatted(2, 2) + "},"
                + "{\"messageType\":\"JobStarted\",\"runnerId\":7,\"runnerName\":\"runner-7\"," + JOB.formatted(3, 3)
                + "},{\"messageType\":\"JobCompleted\",\"result\":\"succeeded\",\"runnerId\":8,"
                + "\"runnerName\":\"runner-8\"," + JOB.formatted(4, 4) + "}]";

        ScaleSetMessage message = read(messageWithBody(jobs));

        assertEquals(5, message.messageId());
        assertEquals(Optional.of(new ScaleSetStatistics(0, 0, 3, 0, 0, 0, 0)), message.statistics());
        assertEquals(List.of(new JobMessage.JobAvailable("https://x.example/acquire", details(1))),
                message.jobsAvailable());
        assertEquals(List.of(new JobMessage.JobAssigned(details(2))), message.jobsAssigned());
        assertEquals(List.of(new JobMessage.JobStarted(7, "runner-7", details(3))), message.jobsStarted());
        assertEquals(List.of(new JobMessage.JobCompleted("succeeded", 8, "runner-8", details(4))),
                message.jobsCompleted());
    }

    @Test
    void jobMessagesOfUnknownTypesAreLeftOut() {
        ScaleSetMessage message = read(messageWithBody("[{\"messageType\":\"JobSomethingNew\",\"x\":[1]},"
                + "{\"messageType\":\"JobAssigned\"," + JOB.formatted(2, 2) + "}]"));

        assertEquals(1, message.jobsAssigned().size());
        assertEquals(List.of(), message.jobsAvailable());
    }

    @Test
    void aMessageOfAnotherTypeIsRefused() {
        assertThrows(StrictJson.AnswerCannotBeReadException.class,
                () -> read("{\"messageId\":1,\"messageType\":\"SomethingElse\"}"));
        assertThrows(StrictJson.AnswerCannotBeReadException.class, () -> read("{\"messageId\":1}"));
        assertThrows(StrictJson.AnswerCannotBeReadException.class, () -> read("null"));
    }

    @Test
    void aBodyThatIsNoArrayOfJobMessagesIsRefused() {
        for (String body : new String[] {"{}", "[1]", "[{\"messageType\":\"JobAssigned\"}] []", "[",
                "[{\"messageType\":\"JobAssigned\",\"queueTime\":\"yesterday\"}]",
                "[{\"messageType\":\"JobAssigned\",\"requestLabels\":[1]}]"}) {
            assertThrows(StrictJson.AnswerCannotBeReadException.class, () -> read(messageWithBody(body)), body);
        }
    }

    @Test
    void aNullBodyHasNoJobs() {
        assertEquals(List.of(), read(messageWithBody("null")).jobsStarted());
    }

    @Test
    void timesWithOffsetsAreInstants() {
        ScaleSetMessage message = read(messageWithBody("[{\"messageType\":\"JobAssigned\","
                + "\"finishTime\":\"2026-12-22T10:00:00+01:00\"}]"));

        assertEquals(Optional.of(Instant.parse("2026-12-22T09:00:00Z")),
                message.jobsAssigned().getFirst().job().finishTime());
    }
}
