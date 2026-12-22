package io.github.rhauswald.scalesets.listener;

import io.github.rhauswald.scalesets.api.MessageSession;
import io.github.rhauswald.scalesets.api.ScaleSetMessage;
import io.github.rhauswald.scalesets.api.ScaleSetStatistics;

import java.io.IOException;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

// Polls the message session of one scale set, hands each answer to the scaler and deletes each handled message, until
// its thread is interrupted or a call fails. Follows listener/listener.go of the Go client.
public final class Listener {

    // The ID of the synthetic first message, made of the session's statistics. GitHub numbers its messages from 0.
    public static final long INITIAL_MESSAGE_ID = -1;

    // Go's uuid.Nil, which a session GitHub answered without an ID has.
    private static final UUID NO_SESSION_ID = new UUID(0, 0);

    private static final System.Logger LOG = System.getLogger(Listener.class.getName());

    private final MessageSession session;
    private final int scaleSetId;
    private final AtomicInteger maxRunners;

    public Listener(MessageSession session, SettingsOfAListener settings) {
        this.session = Objects.requireNonNull(session, "session");
        this.scaleSetId = settings.scaleSetId();
        this.maxRunners = new AtomicInteger(settings.maxRunners());
    }

    // Takes effect at the next poll; safe to call while run runs.
    public void changeMaxRunners(int count) {
        if (count < 0) {
            throw new IllegalArgumentException("The most runners must be between 0 and " + Integer.MAX_VALUE + ".");
        }
        maxRunners.set(count);
    }

    // Returns only by throwing: InterruptedException when its thread was interrupted, or the failure of the scaler or
    // the session, unchanged.
    public void run(Scaler scaler) throws IOException, InterruptedException {
        Objects.requireNonNull(scaler, "scaler");
        if (session.session().sessionId().equals(NO_SESSION_ID)) {
            throw new TheSessionHasNoIdException();
        }
        ScaleSetStatistics statistics = session.session().statistics()
                .orElseThrow(TheSessionHasNoStatisticsException::new);
        scaler.scale(Optional.of(ScaleSetMessage.onlyStatistics(INITIAL_MESSAGE_ID, statistics)));
        LOG.log(System.Logger.Level.INFO, "Handled the initial statistics of scale set " + scaleSetId + ": "
                + statistics.totalAssignedJobs() + " assigned jobs.");
        long lastMessageId = 0;
        while (true) {
            if (Thread.interrupted()) {
                throw new InterruptedException("The listener of scale set " + scaleSetId + " was stopped.");
            }
            LOG.log(System.Logger.Level.INFO, "Getting the next message after message " + lastMessageId + ".");
            Optional<ScaleSetMessage> message = session.nextMessage(lastMessageId, maxRunners.get());
            scaler.scale(message);
            if (message.isPresent()) {
                lastMessageId = message.get().messageId();
                deleteEvenIfInterrupted(lastMessageId);
            }
        }
    }

    // A handled message is deleted even when the thread was interrupted meanwhile, or the work would be repeated; the
    // interrupt is kept for the loop to end on. An interrupt that comes during the deletion ends it with an
    // InterruptedException, which has used up the interrupt; the message then comes again. The deletion retries
    // under the session's retry policy without an interrupt to stop it, so a program that wants its listener to stop
    // promptly gives the session a policy with a bounded longest time in all.
    private void deleteEvenIfInterrupted(long messageId) throws IOException, InterruptedException {
        boolean interrupted = Thread.interrupted();
        session.deleteMessage(messageId);
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
