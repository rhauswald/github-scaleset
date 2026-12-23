package io.github.rhauswald.scalesets.api;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

// The message session of one scale set. Each call that finds the session's token expired renews the session once and
// tries again. Safe to use from several threads.
public interface MessageSession extends AutoCloseable {

    // The next message after lastMessageId (0 for the first), waiting up to about 50 seconds; empty when none came.
    // maxCapacity tells GitHub how many jobs the program could run in all, those running included. A message comes
    // again until it is deleted.
    // Measured on 2026-12-23: GitHub keeps the capacity of the last poll. Only a new poll with a lower one withdraws an
    // offer; ending a poll early or closing the session does not, and jobs are still assigned.
    Optional<ScaleSetMessage> nextMessage(long lastMessageId, int maxCapacity) throws IOException, InterruptedException;

    // Acknowledges a handled message.
    void deleteMessage(long messageId) throws IOException, InterruptedException;

    // Returns the IDs of the jobs this scale set got. Only for a JobAvailable, which was never seen (2026-12-23).
    List<Long> acquireJobs(List<Long> runnerRequestIds) throws IOException, InterruptedException;

    // The session as last answered by GitHub.
    RunnerScaleSetSession session();

    // Deletes the session at GitHub. This withdraws no offer: poll with capacity 0 before.
    @Override
    void close() throws IOException, InterruptedException;
}
