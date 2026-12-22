package io.github.rhauswald.scalesets.inmemorystub;

import io.github.rhauswald.scalesets.api.JobMessage;
import io.github.rhauswald.scalesets.api.MessageSession;
import io.github.rhauswald.scalesets.api.RequestFailedException;
import io.github.rhauswald.scalesets.api.RunnerScaleSetSession;
import io.github.rhauswald.scalesets.api.ScaleSetMessage;
import io.github.rhauswald.scalesets.api.ScaleSetStatistics;

import java.util.List;
import java.util.Map;
import java.util.Optional;

// The message session of a scale set at a made-up GitHub. A poll reports the program's capacity, which may let jobs
// be offered, then waits for a message up to the made-up GitHub's hold, waking at once when one comes. Once closed,
// every call but close is refused as not found.
public final class MessageSessionOfAMadeUpGitHub implements MessageSession {

    private final PartsOfAMadeUpGitHub parts;
    private final int scaleSetId;
    private volatile RunnerScaleSetSession session;

    MessageSessionOfAMadeUpGitHub(PartsOfAMadeUpGitHub parts, int scaleSetId, RunnerScaleSetSession session) {
        this.parts = parts;
        this.scaleSetId = scaleSetId;
        this.session = session;
    }

    @Override
    public Optional<ScaleSetMessage> nextMessage(long lastMessageId, int maxCapacity)
            throws RequestFailedException, InterruptedException {
        return parts.lock().serve(CallToAMadeUpGitHub.NEXT_MESSAGE, () -> {
            parts.sessions().scaleSetOf(scaleSetId, session.sessionId()).reportCapacity(maxCapacity);
            parts.offering().offerWaitingJobs();
            long nanosLeft = parts.state().holdOfAPoll().toNanos();
            while (true) {
                MadeUpScaleSet scaleSet = parts.sessions().scaleSetOf(scaleSetId, session.sessionId());
                Optional<Map.Entry<Long, List<JobMessage>>> found = scaleSet.messages()
                        .firstAfter(lastMessageId, parts.state()::nextMessageId);
                if (found.isPresent()) {
                    ScaleSetStatistics statistics = CountsOfAScaleSet.of(parts.state(), scaleSetId);
                    session = session.withStatistics(Optional.of(statistics));
                    return Optional.of(MessagesOfAScaleSet.message(found.get().getKey(), found.get().getValue(),
                            statistics));
                }
                if (nanosLeft <= 0) {
                    return Optional.empty();
                }
                nanosLeft = parts.lock().awaitChange(nanosLeft);
            }
        });
    }

    @Override
    public void deleteMessage(long messageId) throws RequestFailedException, InterruptedException {
        parts.lock().serve(CallToAMadeUpGitHub.DELETE_MESSAGE, () -> {
            parts.sessions().scaleSetOf(scaleSetId, session.sessionId()).messages().delete(messageId);
            return null;
        });
    }

    @Override
    public List<Long> acquireJobs(List<Long> runnerRequestIds) throws RequestFailedException, InterruptedException {
        return parts.lock().serve(CallToAMadeUpGitHub.ACQUIRE_JOBS, () -> parts.course()
                .acquire(parts.sessions().scaleSetOf(scaleSetId, session.sessionId()), runnerRequestIds));
    }

    @Override
    public RunnerScaleSetSession session() {
        return session;
    }

    @Override
    public void close() throws RequestFailedException, InterruptedException {
        parts.lock().serve(CallToAMadeUpGitHub.CLOSE_MESSAGE_SESSION, () -> {
            parts.sessions().close(scaleSetId, session.sessionId());
            return null;
        });
    }
}
