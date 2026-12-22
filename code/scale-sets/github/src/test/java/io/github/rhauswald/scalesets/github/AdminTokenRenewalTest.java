package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.KnownFailure;
import io.github.rhauswald.scalesets.api.RequestFailedException;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Follows "manages authentication" of TestNewActionsServiceRequest in client_test.go and updateTokenIfNeeded of
// client.go.
class AdminTokenRenewalTest {

    private static final Duration LONGEST_WAIT = Duration.ofSeconds(20);

    private final MadeUpClock clock = MadeUpClock.atTheStartOfTheTest();
    private final FakeGitHub gitHub = new FakeGitHub(clock).onActions(request -> FakeGitHub.Reply.ok("null"));
    private final GitHubScaleSetService service = MadeUpConnections.to(gitHub, clock);

    private String authorizationOfTheLastRequest() {
        List<FakeGitHub.Recorded> actions = gitHub.actionsRequests();
        return actions.getLast().header("Authorization");
    }

    @Test
    void aValidTokenIsUsedAgainWithoutSigningIn() throws Exception {
        service.runnerWithId(1);
        String first = authorizationOfTheLastRequest();
        clock.advance(Duration.ofMinutes(8));
        service.runnerWithId(2);

        assertEquals(1, gitHub.signIns());
        assertEquals(first, authorizationOfTheLastRequest());
    }

    @Test
    void aTokenWithLessThanAMinuteLeftIsRenewed() throws Exception {
        service.runnerWithId(1);
        String first = authorizationOfTheLastRequest();
        clock.advance(Duration.ofMinutes(9).plusSeconds(1));
        service.runnerWithId(2);

        assertEquals(2, gitHub.signIns());
        assertEquals("Bearer " + gitHub.lastAdminToken(), authorizationOfTheLastRequest());
        assertNotEquals(first, authorizationOfTheLastRequest());
    }

    @Test
    void anExpiredTokenIsRenewed() throws Exception {
        service.runnerWithId(1);
        clock.advance(Duration.ofHours(1));
        service.runnerWithId(2);

        assertEquals(2, gitHub.signIns());
        assertEquals("Bearer " + gitHub.lastAdminToken(), authorizationOfTheLastRequest());
    }

    @Test
    void aFailedRenewalSendsNothingAndIsTriedAgainByTheNextRequest() throws Exception {
        service.runnerWithId(1);
        clock.advance(Duration.ofMinutes(9).plusSeconds(1));
        gitHub.onRegistrationToken(request -> FakeGitHub.Reply.of(401, "{\"message\":\"test\"}"));

        assertThrows(RequestFailedException.class, () -> service.runnerWithId(2));
        assertEquals(1, gitHub.actionsRequests().size());

        gitHub.onRegistrationToken(request -> FakeGitHub.Reply.of(201, "{\"token\":\"again\"}"));
        service.runnerWithId(3);

        assertEquals(2, gitHub.signIns());
        assertEquals("Bearer " + gitHub.lastAdminToken(), authorizationOfTheLastRequest());
    }

    @Test
    void concurrentCallersShareOneRenewal() throws Exception {
        int callers = 8;
        CountDownLatch allStarted = new CountDownLatch(callers);
        gitHub.onRegistrationToken(request -> {
            allStarted.await(LONGEST_WAIT.toSeconds(), TimeUnit.SECONDS);
            Thread.sleep(50);
            return FakeGitHub.Reply.of(201, "{\"token\":\"shared\"}");
        });

        List<Future<?>> calls = new ArrayList<>();
        try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int caller = 0; caller < callers; caller++) {
                calls.add(threads.submit(() -> {
                    allStarted.countDown();
                    return service.runnerWithId(1);
                }));
            }
            for (Future<?> call : calls) {
                call.get(LONGEST_WAIT.toSeconds(), TimeUnit.SECONDS);
            }
        }

        assertEquals(1, gitHub.signIns());
        assertEquals(callers, gitHub.actionsRequests().size());
        gitHub.actionsRequests().forEach(request ->
                assertEquals("Bearer " + gitHub.lastAdminToken(), request.header("Authorization")));
    }

    @Test
    void callersThatWaitedForAFailedRenewalGetItsFailureInsteadOfRenewingAgain() throws Exception {
        int callers = 8;
        List<Thread> threads = new CopyOnWriteArrayList<>();
        CountDownLatch allStarted = new CountDownLatch(callers);
        AtomicBoolean first = new AtomicBoolean(true);
        gitHub.onRegistrationToken(request -> {
            if (!first.getAndSet(false)) {
                return FakeGitHub.Reply.of(401, "{\"message\":\"Bad credentials\"}");
            }
            allStarted.await(LONGEST_WAIT.toSeconds(), TimeUnit.SECONDS);
            long end = System.nanoTime() + LONGEST_WAIT.toNanos();
            while (threads.stream().filter(thread -> thread.getState() == Thread.State.WAITING).count() < callers - 1
                    && System.nanoTime() < end) {
                Thread.sleep(1);
            }
            return FakeGitHub.Reply.of(401, "{\"message\":\"Bad credentials\"}");
        });
        List<Throwable> failures = new CopyOnWriteArrayList<>();

        for (int caller = 0; caller < callers; caller++) {
            threads.add(Thread.ofVirtual().start(() -> {
                allStarted.countDown();
                try {
                    service.runnerWithId(1);
                } catch (Exception e) {
                    failures.add(e);
                }
            }));
        }
        for (Thread thread : threads) {
            assertTrue(thread.join(LONGEST_WAIT));
        }

        assertEquals(1, gitHub.requestsTo("/runners/registration-token").size());
        assertEquals(callers, failures.size());
        failures.forEach(failure -> assertTrue(failure instanceof RequestFailedException failed
                && failed.is(KnownFailure.UNAUTHORIZED), failure::toString));
        assertTrue(gitHub.actionsRequests().isEmpty());
    }

    @Test
    void aViewWithAnotherRetryPolicySharesTheTokenAndItsRenewal() throws Exception {
        GitHubScaleSetService view = service.withRetryPolicy(policy -> policy);

        service.runnerWithId(1);
        view.runnerWithId(2);
        clock.advance(Duration.ofHours(1));
        view.runnerWithId(3);
        service.runnerWithId(4);

        assertEquals(2, gitHub.signIns());
    }
}
