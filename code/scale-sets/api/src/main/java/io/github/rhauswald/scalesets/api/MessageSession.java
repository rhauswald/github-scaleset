package io.github.rhauswald.scalesets.api;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

// The message session of one scale set. Each call that finds the session's token expired renews the session once and
// tries again. Safe to use from several threads.
public interface MessageSession extends AutoCloseable {

    // The next message after lastMessageId (0 for the first), waiting up to about 50 seconds; empty when none came.
    // maxCapacity tells GitHub how many runners the program could start now. A message comes again until it is deleted.
    Optional<ScaleSetMessage> nextMessage(long lastMessageId, int maxCapacity) throws IOException, InterruptedException;

    // Acknowledges a handled message.
    void deleteMessage(long messageId) throws IOException, InterruptedException;

    // Returns the IDs of the jobs this scale set got.
    List<Long> acquireJobs(List<Long> runnerRequestIds) throws IOException, InterruptedException;

    // The session as last answered by GitHub.
    RunnerScaleSetSession session();

    // Deletes the session at GitHub.
    @Override
    void close() throws IOException, InterruptedException;
}
