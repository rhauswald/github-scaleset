package io.github.rhauswald.scalesets.api;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

// A message session as GitHub answered it. Its access token lets anyone read and acquire the scale set's jobs, so
// toString does not show it, nor the query of the queue's address, which may carry a token too.
public record RunnerScaleSetSession(UUID sessionId, String ownerName, Optional<RunnerScaleSet> runnerScaleSet,
                                    String messageQueueUrl, String messageQueueAccessToken,
                                    Optional<ScaleSetStatistics> statistics) {
    public RunnerScaleSetSession {
        Objects.requireNonNull(sessionId, "sessionId");
        Objects.requireNonNull(ownerName, "ownerName");
        Objects.requireNonNull(runnerScaleSet, "runnerScaleSet");
        Objects.requireNonNull(messageQueueUrl, "messageQueueUrl");
        Objects.requireNonNull(messageQueueAccessToken, "messageQueueAccessToken");
        Objects.requireNonNull(statistics, "statistics");
    }

    public RunnerScaleSetSession withStatistics(Optional<ScaleSetStatistics> newStatistics) {
        return new RunnerScaleSetSession(sessionId, ownerName, runnerScaleSet, messageQueueUrl,
                messageQueueAccessToken, newStatistics);
    }

    @Override
    public String toString() {
        return "RunnerScaleSetSession[sessionId=" + sessionId + ", ownerName=" + ownerName + ", runnerScaleSet="
                + runnerScaleSet + ", messageQueueUrl=" + messageQueueUrl.replaceFirst("[?#].*$", "")
                + ", messageQueueAccessToken=…, statistics="
                + statistics + "]";
    }
}
