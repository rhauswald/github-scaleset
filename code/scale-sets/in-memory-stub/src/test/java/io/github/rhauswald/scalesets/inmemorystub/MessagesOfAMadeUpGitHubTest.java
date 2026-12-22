package io.github.rhauswald.scalesets.inmemorystub;

import io.github.rhauswald.scalesets.api.MessageSession;
import io.github.rhauswald.scalesets.api.ScaleSetMessage;
import io.github.rhauswald.scalesets.api.ScaleSetService;
import io.github.rhauswald.scalesets.api.ScaleSetToWrite;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MessagesOfAMadeUpGitHubTest {

    private static final Duration LONGEST_WAIT = Duration.ofSeconds(20);

    @Test
    void aMessageComesAgainUntilItIsDeleted() throws Exception {
        MessageSession session = sessionAt(new MadeUpGitHub(), "macos");
        session.nextMessage(0, 1);

        ScaleSetMessage first = session.nextMessage(0, 1).orElseThrow();
        ScaleSetMessage again = session.nextMessage(0, 1).orElseThrow();
        session.deleteMessage(first.messageId());
        Optional<ScaleSetMessage> afterDeleting = session.nextMessage(0, 1);

        assertEquals(first, again);
        assertEquals(Optional.empty(), afterDeleting);
    }

    @Test
    void messageIdsIncreaseAndAPollSkipsTheMessagesUpToTheLastId() throws Exception {
        MadeUpGitHub gitHub = new MadeUpGitHub();
        MessageSession session = sessionAt(gitHub, "macos");
        ScaleSetMessage first = session.nextMessage(0, 2).orElseThrow();
        gitHub.queueJob(JobToQueue.labelled("macos"));

        ScaleSetMessage second = session.nextMessage(first.messageId(), 2).orElseThrow();
        ScaleSetMessage firstAgain = session.nextMessage(0, 2).orElseThrow();

        assertTrue(second.messageId() > first.messageId());
        assertEquals(first.messageId(), firstAgain.messageId());
        assertEquals(first.jobsAvailable(), firstAgain.jobsAvailable());
        assertEquals(2, firstAgain.statistics().orElseThrow().totalAvailableJobs(), "Statistics are always current.");
    }

    @Test
    void aMessageCarriesAtMostFiftyJobMessages() throws Exception {
        MadeUpGitHub gitHub = new MadeUpGitHub();
        MessageSession session = sessionAt(gitHub, "macos");
        for (int i = 1; i < 60; i++) {
            gitHub.queueJob(JobToQueue.labelled("macos"));
        }

        ScaleSetMessage first = session.nextMessage(0, 100).orElseThrow();
        ScaleSetMessage second = session.nextMessage(first.messageId(), 100).orElseThrow();

        assertEquals(MessagesOfAScaleSet.MOST_JOB_MESSAGES, first.jobsAvailable().size());
        assertEquals(10, second.jobsAvailable().size());
        assertEquals(60, second.statistics().orElseThrow().totalAvailableJobs());
    }

    @Test
    void theHoldOfAPollIsPositiveAndAtMostAnHour() {
        for (Duration hold : List.of(Duration.ZERO, Duration.ofSeconds(-1), Duration.ofHours(1).plusNanos(1),
                Duration.ofSeconds(Long.MAX_VALUE))) {
            assertThrows(IllegalArgumentException.class, () -> new MadeUpGitHub(Clock.systemUTC(), hold),
                    hold.toString());
        }
        new MadeUpGitHub(Clock.systemUTC(), Duration.ofHours(1));
    }

    @Test
    void aPollWithoutMessagesEndsEmptyAfterTheHold() throws Exception {
        MadeUpGitHub gitHub = new MadeUpGitHub(Clock.systemUTC(), Duration.ofMillis(30));
        int id = gitHub.service().createScaleSet(ScaleSetToWrite.named("idle", 1, List.of())).id();
        MessageSession session = gitHub.service().openMessageSession(id, "owner");
        long start = System.nanoTime();

        Optional<ScaleSetMessage> none = session.nextMessage(0, 1);

        assertEquals(Optional.empty(), none);
        assertTrue(System.nanoTime() - start >= Duration.ofMillis(30).toNanos());
    }

    @Test
    void aWaitingPollWakesWhenAJobIsQueued() throws Exception {
        MadeUpGitHub gitHub = new MadeUpGitHub(Clock.systemUTC(), LONGEST_WAIT.multipliedBy(3));
        int id = gitHub.service().createScaleSet(ScaleSetToWrite.named("macos", 1, List.of())).id();
        MessageSession session = gitHub.service().openMessageSession(id, "owner");
        CompletableFuture<Optional<ScaleSetMessage>> poll = poll(session);
        Thread.sleep(50);

        long job = gitHub.queueJob(JobToQueue.labelled("macos"));
        ScaleSetMessage message = poll.get(LONGEST_WAIT.toMillis(), TimeUnit.MILLISECONDS).orElseThrow();

        assertEquals(job, message.jobsAvailable().getFirst().job().runnerRequestId());
    }

    @Test
    void interruptingAWaitingPollEndsItWithInterruptedException() throws Exception {
        MadeUpGitHub gitHub = new MadeUpGitHub(Clock.systemUTC(), LONGEST_WAIT.multipliedBy(3));
        int id = gitHub.service().createScaleSet(ScaleSetToWrite.named("macos", 1, List.of())).id();
        MessageSession session = gitHub.service().openMessageSession(id, "owner");
        CompletableFuture<Thread> poller = new CompletableFuture<>();
        CompletableFuture<Optional<ScaleSetMessage>> poll = poll(session, poller);
        Thread.sleep(50);

        poller.get().interrupt();
        ExecutionException e = assertThrows(ExecutionException.class,
                () -> poll.get(LONGEST_WAIT.toMillis(), TimeUnit.MILLISECONDS));

        assertInstanceOf(InterruptedException.class, e.getCause());
    }

    private static CompletableFuture<Optional<ScaleSetMessage>> poll(MessageSession session) {
        return poll(session, new CompletableFuture<>());
    }

    private static CompletableFuture<Optional<ScaleSetMessage>> poll(MessageSession session,
                                                                     CompletableFuture<Thread> poller) {
        CompletableFuture<Optional<ScaleSetMessage>> result = new CompletableFuture<>();
        poller.complete(Thread.ofVirtual().start(() -> {
            try {
                result.complete(session.nextMessage(0, 1));
            } catch (Exception e) {
                result.completeExceptionally(e);
            }
        }));
        return result;
    }

    // A scale set with a session and one job queued for it.
    private static MessageSession sessionAt(MadeUpGitHub gitHub, String label) throws Exception {
        ScaleSetService service = gitHub.service();
        int id = service.createScaleSet(ScaleSetToWrite.named(label, 1, List.of())).id();
        MessageSession session = service.openMessageSession(id, "owner");
        gitHub.queueJob(JobToQueue.labelled(label));
        return session;
    }
}
