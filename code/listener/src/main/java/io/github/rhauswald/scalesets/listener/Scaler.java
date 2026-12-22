package io.github.rhauswald.scalesets.listener;

import io.github.rhauswald.scalesets.api.ScaleSetMessage;

import java.io.IOException;
import java.util.Optional;

// What the program does with the messages of its scale set; the listener owns polling and deleting. It is called once
// per poll and never concurrently, and must handle:
// - no message, when the long poll ended without activity (the listener does not keep the last statistics);
// - the initial message, with ID Listener.INITIAL_MESSAGE_ID, the session's statistics and no job messages;
// - acquiring every JobAvailable it wants through MessageSession.acquireJobs, or the job stays unassigned.
// A message is deleted only after scale returns. Throwing stops the listener without deleting it, so the message comes
// again when a listener runs next, and so does any work done before the throw: keep each step idempotent. When the
// listener's thread is interrupted, scale may see the interrupt; the deletion after it does not.
@FunctionalInterface
public interface Scaler {

    void scale(Optional<ScaleSetMessage> message) throws IOException, InterruptedException;
}
