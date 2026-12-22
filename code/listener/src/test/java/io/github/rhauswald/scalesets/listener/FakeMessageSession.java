package io.github.rhauswald.scalesets.listener;

import io.github.rhauswald.scalesets.api.MessageSession;
import io.github.rhauswald.scalesets.api.RunnerScaleSetSession;
import io.github.rhauswald.scalesets.api.ScaleSetMessage;
import io.github.rhauswald.scalesets.api.ScaleSetStatistics;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

// A message session that answers polls from a script and writes every call into events, which the tests' scalers
// share, so a test can check the order of polls, scaling and deletions.
final class FakeMessageSession implements MessageSession {

    @FunctionalInterface
    interface Poll {
        Optional<ScaleSetMessage> answer() throws IOException, InterruptedException;
    }

    @FunctionalInterface
    interface Deletion {
        void delete() throws IOException, InterruptedException;
    }

    final List<String> events = new ArrayList<>();
    private final RunnerScaleSetSession session;
    private final Deque<Poll> polls = new ArrayDeque<>();
    private Deletion deletion = () -> {
    };

    FakeMessageSession(Optional<ScaleSetStatistics> statistics) {
        this(UUID.randomUUID(), statistics);
    }

    FakeMessageSession(UUID sessionId, Optional<ScaleSetStatistics> statistics) {
        this.session = new RunnerScaleSetSession(sessionId, "example", Optional.empty(),
                "https://example.com/queue", "made-up-queue-token", statistics);
    }

    FakeMessageSession thenAnswer(Poll poll) {
        polls.add(poll);
        return this;
    }

    FakeMessageSession deletingWith(Deletion deletion) {
        this.deletion = deletion;
        return this;
    }

    @Override
    public Optional<ScaleSetMessage> nextMessage(long lastMessageId, int maxCapacity)
            throws IOException, InterruptedException {
        events.add("poll after " + lastMessageId + " for " + maxCapacity);
        if (polls.isEmpty()) {
            throw new AssertionError("The listener polled more often than the test expected.");
        }
        return polls.remove().answer();
    }

    @Override
    public void deleteMessage(long messageId) throws IOException, InterruptedException {
        events.add("delete " + messageId + (Thread.currentThread().isInterrupted() ? " while interrupted" : ""));
        deletion.delete();
    }

    @Override
    public List<Long> acquireJobs(List<Long> runnerRequestIds) {
        throw new AssertionError("The listener acquires no jobs.");
    }

    @Override
    public RunnerScaleSetSession session() {
        return session;
    }

    @Override
    public void close() {
        events.add("close");
    }
}
