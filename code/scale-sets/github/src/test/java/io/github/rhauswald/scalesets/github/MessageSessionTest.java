package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.KnownFailure;
import io.github.rhauswald.scalesets.api.MessageSession;
import io.github.rhauswald.scalesets.api.RequestFailedException;
import io.github.rhauswald.scalesets.api.RunnerScaleSetSession;
import io.github.rhauswald.scalesets.api.ScaleSetMessage;
import io.github.rhauswald.scalesets.api.ScaleSetStatistics;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Follows TestCreateMessageSession, TestDoSessionRequest, TestGetMessage, TestDeleteMessage and TestAcquireJobs of
// session_client_test.go. The refresh of an expired token is in MessageSessionRefreshTest.
class MessageSessionTest {

    static final UUID SESSION_ID = UUID.fromString("5ddf2050-dae0-013c-9159-04421ad31b68");
    static final String QUEUE = "https://broker.actions.example/queue/1";
    private static final String SESSIONS = "/tenant/123/_apis/runtime/runnerscalesets/1/sessions";

    private final MadeUpClock clock = MadeUpClock.atTheStartOfTheTest();
    private final FakeGitHub gitHub = new FakeGitHub(clock);
    private final GitHubScaleSetService service = MadeUpConnections.to(gitHub, clock);

    static String session(String queueToken, String statistics) {
        return "{\"sessionId\":\"" + SESSION_ID + "\",\"ownerName\":\"owner\",\"runnerScaleSet\":{\"id\":1,"
                + "\"name\":\"ScaleSet\"},\"messageQueueUrl\":\"" + QUEUE + "?scope=x\",\"messageQueueAccessToken\":\""
                + queueToken + "\"" + (statistics.isEmpty() ? "" : ",\"statistics\":" + statistics) + "}";
    }

    private MessageSession openedWith(FakeGitHub.Handler queue) throws Exception {
        gitHub.onActions(request -> {
            if (request.path().equals(SESSIONS)) {
                return FakeGitHub.Reply.ok(session("queue-token", "{\"totalAssignedJobs\":2}"));
            }
            return queue.answer(request);
        });
        return service.openMessageSession(1, "owner");
    }

    private FakeGitHub.Recorded lastRequest() {
        return gitHub.actionsRequests().getLast();
    }

    @Test
    void aSessionIsCreatedForTheOwner() throws Exception {
        MessageSession session = openedWith(request -> FakeGitHub.Reply.status(404));

        FakeGitHub.Recorded create = lastRequest();
        assertEquals("POST", create.method());
        assertEquals(SESSIONS, create.path());
        assertEquals("{\"sessionId\":\"00000000-0000-0000-0000-000000000000\",\"ownerName\":\"owner\"}",
                create.body());
        RunnerScaleSetSession created = session.session();
        assertEquals(SESSION_ID, created.sessionId());
        assertEquals("owner", created.ownerName());
        assertEquals(Optional.of("ScaleSet"), created.runnerScaleSet().map(scaleSet -> scaleSet.name()));
        assertEquals(QUEUE + "?scope=x", created.messageQueueUrl());
        assertEquals("queue-token", created.messageQueueAccessToken());
        assertEquals(Optional.of(new ScaleSetStatistics(0, 0, 2, 0, 0, 0, 0)), created.statistics());
        assertFalse(created.toString().contains("queue-token"));
    }

    @Test
    void aSessionAnswerMustBeOneObject() throws Exception {
        gitHub.onActions(request -> FakeGitHub.Reply.ok("{}"));
        assertEquals(new UUID(0, 0), service.openMessageSession(1, "owner").session().sessionId());

        for (String body : new String[] {"null", "", "{\"ownerName\":\"new owner\",", "{\"ownerName\":\"o\"} {}",
                "{\"ownerName\":\"o\"} garbage", "{\"sessionId\":\"no-uuid\"}"}) {
            gitHub.onActions(request -> FakeGitHub.Reply.ok(body));

            assertThrows(RequestFailedException.class, () -> service.openMessageSession(1, "owner"), body);
        }
    }

    @Test
    void aRefusedSessionFailsWithTheAnswer() {
        gitHub.onActions(request -> FakeGitHub.Reply.of(409,
                "{\"typeName\":\"TaskAgentSessionConflictException\",\"message\":\"in use\"}"));

        RequestFailedException failure = assertThrows(RequestFailedException.class,
                () -> service.openMessageSession(1, "owner"));

        assertTrue(failure.is(KnownFailure.CONFLICT));
    }

    @Test
    void theNextMessageIsPolledWithTheQueueToken() throws Exception {
        MessageSession session = openedWith(request -> FakeGitHub.Reply.ok(
                "{\"messageId\":1,\"messageType\":\"RunnerScaleSetJobMessages\"}"));

        Optional<ScaleSetMessage> message = session.nextMessage(0, 10);

        assertEquals(Optional.of(1L), message.map(ScaleSetMessage::messageId));
        FakeGitHub.Recorded poll = lastRequest();
        assertEquals("GET", poll.method());
        assertEquals(QUEUE + "?scope=x", poll.uri().toString());
        assertEquals("application/json; api-version=6.0-preview", poll.header("Accept"));
        assertEquals("Bearer queue-token", poll.header("Authorization"));
        assertEquals("10", poll.header("X-ScaleSetMaxCapacity"));
        assertEquals(UserAgent.of(MadeUpConnections.SYSTEM_INFO).header(), poll.header("User-Agent"));
    }

    @Test
    void theLastMessageIdIsSentWhenThereIsOne() throws Exception {
        MessageSession session = openedWith(request -> FakeGitHub.Reply.status(202));

        session.nextMessage(7, 0);

        assertEquals(QUEUE + "?lastMessageId=7&scope=x", lastRequest().uri().toString());
        assertEquals("0", lastRequest().header("X-ScaleSetMaxCapacity"));
    }

    @Test
    void noMessageWithinThePollIsEmpty() throws Exception {
        MessageSession session = openedWith(request -> FakeGitHub.Reply.status(202));

        assertEquals(Optional.empty(), session.nextMessage(0, 10));
    }

    @Test
    void aPollAnsweredOtherwiseFailsWithoutShowingTheBody() throws Exception {
        MessageSession session = openedWith(request -> FakeGitHub.Reply.of(400, "capacity error"));

        RequestFailedException failure = assertThrows(RequestFailedException.class, () -> session.nextMessage(0, 0));

        assertTrue(failure.is(KnownFailure.BAD_REQUEST));
        assertFalse(failure.is(KnownFailure.MESSAGE_QUEUE_TOKEN_EXPIRED));
        assertFalse(failure.getMessage().contains("capacity error"));
        assertEquals("capacity error", new String(failure.response().orElseThrow().body()));
    }

    @Test
    void aMessageThatCannotBeReadFails() throws Exception {
        MessageSession session = openedWith(request -> FakeGitHub.Reply.ok("{\"messageId\":1,\"messageType\":\"x\"}"));

        assertThrows(RequestFailedException.class, () -> session.nextMessage(0, 10));
    }

    @Test
    void aMessageIsDeletedOnTheQueue() throws Exception {
        MessageSession session = openedWith(request -> FakeGitHub.Reply.status(204));

        session.deleteMessage(1);

        FakeGitHub.Recorded delete = lastRequest();
        assertEquals("DELETE", delete.method());
        assertEquals(QUEUE + "/1?scope=x", delete.uri().toString());
        assertEquals("Bearer queue-token", delete.header("Authorization"));
        assertEquals("application/json", delete.header("Content-Type"));
    }

    @Test
    void aDeletionAnsweredOtherwiseFails() throws Exception {
        MessageSession session = openedWith(request -> FakeGitHub.Reply.status(404));

        RequestFailedException failure = assertThrows(RequestFailedException.class, () -> session.deleteMessage(1));

        assertTrue(failure.is(KnownFailure.NOT_FOUND));
    }

    @Test
    void jobsAreAcquiredOnTheActionsServiceWithTheQueueToken() throws Exception {
        MessageSession session = openedWith(request -> FakeGitHub.Reply.ok("{\"count\":2,\"value\":[1,2]}"));

        List<Long> acquired = session.acquireJobs(List.of(1L, 2L));

        assertEquals(List.of(1L, 2L), acquired);
        FakeGitHub.Recorded acquire = lastRequest();
        assertEquals("POST", acquire.method());
        assertEquals("/tenant/123/_apis/runtime/runnerscalesets/1/acquirejobs", acquire.path());
        assertEquals("api-version=6.0-preview", acquire.uri().getRawQuery());
        assertEquals("Bearer queue-token", acquire.header("Authorization"));
        assertEquals("[1,2]", acquire.body());
    }

    @Test
    void noJobsToAcquireIsAnEmptyList() throws Exception {
        MessageSession session = openedWith(request -> FakeGitHub.Reply.ok("{\"count\":0,\"value\":[]}"));

        assertEquals(List.of(), session.acquireJobs(List.of()));
        assertEquals("[]", lastRequest().body());
    }

    @Test
    void anAcquisitionAnsweredOtherwiseFails() throws Exception {
        MessageSession session = openedWith(request -> FakeGitHub.Reply.status(500));

        assertThrows(RequestFailedException.class, () -> session.acquireJobs(List.of(1L)));
    }

    @Test
    void closingDeletesTheSession() throws Exception {
        MessageSession session = openedWith(request -> FakeGitHub.Reply.status(204));

        session.close();

        FakeGitHub.Recorded close = lastRequest();
        assertEquals("DELETE", close.method());
        assertEquals(SESSIONS + "/" + SESSION_ID, close.path());
        assertTrue(close.header("Authorization").startsWith("Bearer "));
        assertFalse(close.header("Authorization").contains("queue-token"));
    }

    @Test
    void closingAnsweredOtherwiseFails() throws Exception {
        MessageSession session = openedWith(request -> FakeGitHub.Reply.status(200));

        assertThrows(RequestFailedException.class, session::close);
    }
}
