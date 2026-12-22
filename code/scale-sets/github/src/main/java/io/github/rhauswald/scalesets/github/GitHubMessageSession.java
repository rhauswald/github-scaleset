package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.KnownFailure;
import io.github.rhauswald.scalesets.api.MessageSession;
import io.github.rhauswald.scalesets.api.RequestFailedException;
import io.github.rhauswald.scalesets.api.RunnerScaleSetSession;
import io.github.rhauswald.scalesets.api.ScaleSetMessage;

import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;

// The message session of one scale set. A request that finds the queue token expired refreshes the session, once for
// all callers that found the same token expired, and is tried once more. Follows session_client.go of the Go client.
final class GitHubMessageSession implements MessageSession {

    private final ActionsService service;
    // The session's requests to its queue keep the user agent it was opened with, as in the Go client.
    private final UserAgent userAgent;
    private final int scaleSetId;
    private final ReentrantLock refresh = new ReentrantLock();
    private volatile RunnerScaleSetSession session;

    private GitHubMessageSession(ActionsService service, int scaleSetId, RunnerScaleSetSession session) {
        this.service = service;
        this.userAgent = service.userAgent();
        this.scaleSetId = scaleSetId;
        this.session = session;
    }

    static GitHubMessageSession open(ActionsService service, int scaleSetId, String owner)
            throws IOException, InterruptedException {
        Objects.requireNonNull(owner, "owner");
        Answer answer = service.send(service.request("POST", "/" + ActionsService.SCALE_SETS + "/" + scaleSetId
                + "/sessions", Optional.of(SessionJson.newSession(owner))), 200);
        return new GitHubMessageSession(service, scaleSetId, sessionIn(answer));
    }

    @Override
    public Optional<ScaleSetMessage> nextMessage(long lastMessageId, int maxCapacity)
            throws IOException, InterruptedException {
        return refreshingOnce(current -> MessageQueue.next(service.exchanges(), userAgent, current, lastMessageId,
                maxCapacity));
    }

    @Override
    public void deleteMessage(long messageId) throws IOException, InterruptedException {
        refreshingOnce(current -> {
            MessageQueue.delete(service.exchanges(), userAgent, current, messageId);
            return null;
        });
    }

    @Override
    public List<Long> acquireJobs(List<Long> runnerRequestIds) throws IOException, InterruptedException {
        List<Long> ids = List.copyOf(runnerRequestIds);
        return refreshingOnce(current -> MessageQueue.acquireJobs(service, scaleSetId, current, ids));
    }

    @Override
    public RunnerScaleSetSession session() {
        return session;
    }

    @Override
    public void close() throws IOException, InterruptedException {
        service.send(service.request("DELETE", sessionPath(session), Optional.empty()), 204);
    }

    @FunctionalInterface
    private interface WithSession<T> {
        T call(RunnerScaleSetSession current) throws IOException, InterruptedException;
    }

    private <T> T refreshingOnce(WithSession<T> request) throws IOException, InterruptedException {
        RunnerScaleSetSession used = session;
        try {
            return request.call(used);
        } catch (RequestFailedException e) {
            if (!e.is(KnownFailure.MESSAGE_QUEUE_TOKEN_EXPIRED)) {
                throw e;
            }
        }
        refreshUnlessDone(used);
        return request.call(session);
    }

    // Callers that found the same token expired wait for one refresh; who comes after it finds it done.
    private void refreshUnlessDone(RunnerScaleSetSession expired) throws IOException, InterruptedException {
        refresh.lockInterruptibly();
        try {
            RunnerScaleSetSession current = session;
            if (!current.sessionId().equals(expired.sessionId())
                    || !current.messageQueueAccessToken().equals(expired.messageQueueAccessToken())) {
                return;
            }
            Answer answer = service.send(service.request("PATCH", sessionPath(current), Optional.empty()), 200);
            RunnerScaleSetSession refreshed = sessionIn(answer);
            session = refreshed.statistics().isPresent() ? refreshed : refreshed.withStatistics(current.statistics());
        } finally {
            refresh.unlock();
        }
    }

    private String sessionPath(RunnerScaleSetSession current) {
        return "/" + ActionsService.SCALE_SETS + "/" + scaleSetId + "/sessions/" + current.sessionId();
    }

    private static RunnerScaleSetSession sessionIn(Answer answer) throws RequestFailedException {
        JsonNode json = Answers.read(answer, "message session", StrictJson::oneValue);
        if (json == null) {
            throw Answers.failure(answer, "message session is null");
        }
        return Answers.read(answer, "message session", any -> SessionJson.session(json));
    }
}
