package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.KnownFailure;
import io.github.rhauswald.scalesets.api.MessageSession;
import io.github.rhauswald.scalesets.api.RequestFailedException;
import io.github.rhauswald.scalesets.api.ScaleSetMessage;
import io.github.rhauswald.scalesets.api.ScaleSetStatistics;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Follows "Message token expired", "Message token refreshed" and "Concurrent expired token refreshes once" of
// session_client_test.go, and TestRefreshWithoutStatisticsKeepsThePreviousOnes.
class MessageSessionRefreshTest {

    private static final Duration LONGEST_WAIT = Duration.ofSeconds(20);
    private static final String MESSAGE = "{\"messageId\":1,\"messageType\":\"RunnerScaleSetJobMessages\"}";

    private final MadeUpClock clock = MadeUpClock.atTheStartOfTheTest();
    private final FakeGitHub gitHub = new FakeGitHub(clock);
    private final GitHubScaleSetService service = MadeUpConnections.to(gitHub, clock);
    private final AtomicInteger refreshes = new AtomicInteger();
    private volatile String refreshedSession = MessageSessionTest.session("new-token", "");
    private volatile FakeGitHub.Handler beforeRefresh = request -> null;
    private volatile CountDownLatch oldTokenRefusals = new CountDownLatch(0);

    // The queue and acquirejobs answer the new token with withNewToken and refuse the old one.
    private MessageSession opened(FakeGitHub.Handler withNewToken) throws Exception {
        gitHub.onActions(request -> {
            if (request.path().endsWith("/sessions")) {
                return FakeGitHub.Reply.ok(MessageSessionTest.session("old-token", "{\"totalAssignedJobs\":2}"));
            }
            if (request.path().contains("/sessions/")) {
                refreshes.incrementAndGet();
                beforeRefresh.answer(request);
                return FakeGitHub.Reply.ok(refreshedSession);
            }
            if (request.header("Authorization").equals("Bearer new-token")) {
                return withNewToken.answer(request);
            }
            oldTokenRefusals.countDown();
            return FakeGitHub.Reply.status(401);
        });
        return service.openMessageSession(1, "owner");
    }

    @Test
    void anExpiredTokenIsRefreshedAndThePollTriedAgain() throws Exception {
        MessageSession session = opened(request -> FakeGitHub.Reply.ok(MESSAGE));

        Optional<ScaleSetMessage> message = session.nextMessage(0, 10);

        assertEquals(Optional.of(1L), message.map(ScaleSetMessage::messageId));
        assertEquals(1, refreshes.get());
        FakeGitHub.Recorded refresh = gitHub.actionsRequests().get(2);
        assertEquals("PATCH", refresh.method());
        assertEquals("/tenant/123/_apis/runtime/runnerscalesets/1/sessions/" + MessageSessionTest.SESSION_ID,
                refresh.path());
        assertEquals("new-token", session.session().messageQueueAccessToken());
    }

    @Test
    void aTokenStillExpiredAfterTheRefreshFailsAsExpired() throws Exception {
        refreshedSession = MessageSessionTest.session("another-old-token", "");
        MessageSession session = opened(request -> FakeGitHub.Reply.ok(MESSAGE));

        RequestFailedException failure = assertThrows(RequestFailedException.class, () -> session.nextMessage(0, 10));

        assertTrue(failure.is(KnownFailure.MESSAGE_QUEUE_TOKEN_EXPIRED));
        assertEquals(1, refreshes.get());
    }

    @Test
    void aRefreshWithoutStatisticsKeepsThePreviousOnes() throws Exception {
        MessageSession session = opened(request -> FakeGitHub.Reply.status(202));

        session.nextMessage(0, 10);

        assertEquals("new-token", session.session().messageQueueAccessToken());
        assertEquals(Optional.of(new ScaleSetStatistics(0, 0, 2, 0, 0, 0, 0)), session.session().statistics());
    }

    @Test
    void aRefreshWithStatisticsTakesThem() throws Exception {
        refreshedSession = MessageSessionTest.session("new-token", "{\"totalAssignedJobs\":5}");
        MessageSession session = opened(request -> FakeGitHub.Reply.status(202));

        session.nextMessage(0, 10);

        assertEquals(5, session.session().statistics().orElseThrow().totalAssignedJobs());
    }

    @Test
    void aFailedRefreshFails() throws Exception {
        MessageSession session = opened(request -> FakeGitHub.Reply.ok(MESSAGE));
        beforeRefresh = request -> {
            throw new IOException("The connection was reset.");
        };

        assertThrows(RequestFailedException.class, () -> session.nextMessage(0, 10));
        assertEquals("old-token", session.session().messageQueueAccessToken());
    }

    @Test
    void deletingAMessageRefreshesAnExpiredToken() throws Exception {
        MessageSession session = opened(request -> FakeGitHub.Reply.status(204));

        session.deleteMessage(1);

        assertEquals(1, refreshes.get());
        assertEquals("DELETE", gitHub.actionsRequests().getLast().method());
    }

    @Test
    void acquiringJobsRefreshesAnExpiredToken() throws Exception {
        MessageSession session = opened(request -> FakeGitHub.Reply.ok("{\"count\":1,\"value\":[3]}"));

        assertEquals(List.of(3L), session.acquireJobs(List.of(3L)));
        assertEquals(1, refreshes.get());
    }

    @Test
    void concurrentCallersWithTheSameExpiredTokenRefreshOnce() throws Exception {
        int callers = 8;
        CountDownLatch allRefused = new CountDownLatch(callers);
        oldTokenRefusals = allRefused;
        MessageSession session = opened(request -> FakeGitHub.Reply.ok(MESSAGE));
        beforeRefresh = request -> {
            allRefused.await(LONGEST_WAIT.toSeconds(), TimeUnit.SECONDS);
            return null;
        };

        List<Future<Optional<ScaleSetMessage>>> polls = new ArrayList<>();
        try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int caller = 0; caller < callers; caller++) {
                polls.add(threads.submit(() -> session.nextMessage(0, 10)));
            }
            for (Future<Optional<ScaleSetMessage>> poll : polls) {
                assertEquals(Optional.of(1L), poll.get(LONGEST_WAIT.toSeconds(), TimeUnit.SECONDS)
                        .map(ScaleSetMessage::messageId));
            }
        }

        assertEquals(0, allRefused.getCount());
        assertEquals(1, refreshes.get());
    }
}
