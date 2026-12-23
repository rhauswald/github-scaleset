package io.github.rhauswald.scalesets.contracttests;

import io.github.rhauswald.scalesets.api.JobMessage;
import io.github.rhauswald.scalesets.api.MessageSession;
import io.github.rhauswald.scalesets.api.RunnerScaleSet;
import io.github.rhauswald.scalesets.api.ScaleSetMessage;
import io.github.rhauswald.scalesets.api.ScaleSetService;
import io.github.rhauswald.scalesets.api.ScaleSetStatistics;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

// One scale set, its session, and what GitHub told it so far. It polls in the background, as a program does.
final class ScaleSetOnTrial {

    private static final Duration BETWEEN_LOOKS = Duration.ofSeconds(1);

    private final ScaleSetService service;
    private final Time time;
    private final RunnerScaleSet scaleSet;
    private MessageSession session;

    // Guarded by told, as they are shared with the thread that polls.
    private final List<Told> told = new ArrayList<>();
    private long lastMessageId;
    private long pollsEnded;
    private int mostJobMessagesAtOnce;
    private Optional<ScaleSetStatistics> lastStatistics = Optional.empty();
    private Exception failure;
    private Thread polling;

    ScaleSetOnTrial(GitHubOnTrial gitHub, RunnerScaleSet scaleSet) throws IOException, InterruptedException {
        this.service = gitHub.service();
        this.time = gitHub.time();
        this.scaleSet = scaleSet;
        this.session = service.openMessageSession(scaleSet.id(), scaleSet.name());
        time.letFollow(this::awaitAWholePoll);
    }

    int id() {
        return scaleSet.id();
    }

    MessageSession session() {
        return session;
    }

    // Polls with this capacity from now on; a poll with another capacity is cut off first. Returns when it began.
    Instant offer(int capacity) throws InterruptedException {
        cutOffThePoll();
        MessageSession polled = session;
        Instant begun = time.now();
        synchronized (told) {
            polling = Thread.ofVirtual().start(() -> poll(polled, capacity));
        }
        return begun;
    }

    // As when the program or its network ends: GitHub is told nothing.
    void cutOffThePoll() throws InterruptedException {
        Thread ended;
        synchronized (told) {
            ended = polling;
            polling = null;
        }
        if (ended != null) {
            ended.interrupt();
            ended.join();
        }
    }

    void closeSession() throws IOException, InterruptedException {
        cutOffThePoll();
        session.close();
    }

    void openSessionAgain() throws IOException, InterruptedException {
        session = service.openMessageSession(scaleSet.id(), scaleSet.name());
        synchronized (told) {
            lastMessageId = 0;
        }
    }

    // Read off a new session, which says it without a poll; a poll would offer something.
    int assignedJobsInANewSession() throws IOException, InterruptedException {
        closeSession();
        openSessionAgain();
        return session.session().statistics().orElseThrow().totalAssignedJobs();
    }

    // Waits for the first, second, ... message of this kind.
    Optional<Told> await(Class<? extends JobMessage> kind, int number, Duration within) throws InterruptedException {
        Instant end = time.now().plus(within);
        while (true) {
            List<Told> soFar = toldSoFar(kind);
            if (soFar.size() >= number) {
                return Optional.of(soFar.get(number - 1));
            }
            if (!time.now().isBefore(end)) {
                return Optional.empty();
            }
            time.pause(BETWEEN_LOOKS);
        }
    }

    List<Told> toldSoFar(Class<? extends JobMessage> kind) {
        synchronized (told) {
            if (failure != null) {
                throw new IllegalStateException("The poll failed.", failure);
            }
            return told.stream().filter(one -> kind.isInstance(one.message())).toList();
        }
    }

    int mostJobMessagesAtOnce() {
        synchronized (told) {
            return mostJobMessagesAtOnce;
        }
    }

    int assignedJobsAsLastTold() {
        synchronized (told) {
            return lastStatistics.map(ScaleSetStatistics::totalAssignedJobs).orElse(0);
        }
    }

    private void poll(MessageSession polled, int capacity) {
        try {
            while (!Thread.currentThread().isInterrupted()) {
                long after;
                synchronized (told) {
                    after = lastMessageId;
                }
                Optional<ScaleSetMessage> message = polled.nextMessage(after, capacity);
                if (message.isPresent()) {
                    keep(message.get());
                    polled.deleteMessage(message.get().messageId());
                }
                synchronized (told) {
                    pollsEnded++;
                    told.notifyAll();
                }
            }
        } catch (InterruptedException e) {
            // Cut off, as asked.
        } catch (IOException | RuntimeException e) {
            synchronized (told) {
                failure = e;
                told.notifyAll();
            }
        }
    }

    private void keep(ScaleSetMessage message) {
        List<JobMessage> jobMessages = new ArrayList<>(message.jobsAvailable());
        jobMessages.addAll(message.jobsAssigned());
        jobMessages.addAll(message.jobsStarted());
        jobMessages.addAll(message.jobsCompleted());
        synchronized (told) {
            Instant now = time.now();
            jobMessages.forEach(one -> told.add(new Told(now, one)));
            lastMessageId = message.messageId();
            lastStatistics = message.statistics();
            mostJobMessagesAtOnce = Math.max(mostJobMessagesAtOnce, jobMessages.size());
        }
    }

    // The poll under way may have begun before the moment that has to be seen, so the one after it has to end too.
    private void awaitAWholePoll() throws InterruptedException {
        synchronized (told) {
            Thread followed = polling;
            long enough = pollsEnded + 2;
            while (followed != null && followed == polling && failure == null && pollsEnded < enough) {
                told.wait();
            }
        }
    }
}
