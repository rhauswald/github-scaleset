package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.KnownFailure;
import io.github.rhauswald.scalesets.api.RequestFailedException;
import io.github.rhauswald.scalesets.api.RunnerScaleSetSession;
import io.github.rhauswald.scalesets.api.ScaleSetMessage;

import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;

// The requests of one message session with its queue token, once each: a 401 means the token expired. Follows
// getMessage, deleteMessage and acquireJobs of session_client.go.
final class MessageQueue {

    // Each attempt of the long poll, reading the answer included (MessagePollTimeout of the Go client).
    static final Duration POLL_ATTEMPT_WINDOW = Duration.ofMinutes(2);

    private MessageQueue() {
    }

    static Optional<ScaleSetMessage> next(Exchanges exchanges, UserAgent userAgent, RunnerScaleSetSession session,
                                          long lastMessageId, int maxCapacity)
            throws IOException, InterruptedException {
        URI queue = URI.create(session.messageQueueUrl());
        if (lastMessageId > 0) {
            SortedMap<String, List<String>> query = QueryStrings.parse(queue.getRawQuery());
            query.put("lastMessageId", List.of(Long.toString(lastMessageId)));
            queue = withRawQuery(queue, QueryStrings.encode(query));
        }
        HttpRequest request = HttpRequest.newBuilder(queue).GET()
                .header("Accept", "application/json; api-version=6.0-preview")
                .header("Authorization", "Bearer " + session.messageQueueAccessToken())
                .header("User-Agent", userAgent.header())
                .header("X-ScaleSetMaxCapacity", Integer.toString(maxCapacity))
                .build();
        Answer answer = exchanges.send(request, ForThisRequest.eachAttemptWithin(POLL_ATTEMPT_WINDOW));
        return switch (answer.status()) {
            case 202 -> Optional.empty();
            case 200 -> Optional.of(Answers.read(answer, "message", MessageJson::message));
            case 401 -> throw tokenExpired(answer);
            default -> throw Answers.unexpectedStatus(answer);
        };
    }

    static void delete(Exchanges exchanges, UserAgent userAgent, RunnerScaleSetSession session, long messageId)
            throws IOException, InterruptedException {
        URI queue = URI.create(session.messageQueueUrl());
        URI message = withRawQuery(URI.create(withRawQuery(queue, null) + "/" + messageId), queue.getRawQuery());
        HttpRequest request = HttpRequest.newBuilder(message)
                .DELETE()
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + session.messageQueueAccessToken())
                .header("User-Agent", userAgent.header())
                .build();
        Answer answer = exchanges.send(request, ForThisRequest.NOTHING);
        switch (answer.status()) {
            case 204 -> {
            }
            case 401 -> throw tokenExpired(answer);
            default -> throw Answers.unexpectedStatus(answer);
        }
    }

    static List<Long> acquireJobs(ActionsService service, int scaleSetId, RunnerScaleSetSession session,
                                  List<Long> runnerRequestIds) throws IOException, InterruptedException {
        String body = StrictJson.JSON.writeValueAsString(runnerRequestIds);
        HttpRequest request = service.request("POST", "/" + ActionsService.SCALE_SETS + "/" + scaleSetId
                        + "/acquirejobs", Map.of(), Optional.of(body))
                .setHeader("Authorization", "Bearer " + session.messageQueueAccessToken())
                .build();
        Answer answer = service.send(request);
        if (answer.status() == 401) {
            throw tokenExpired(answer);
        }
        Answers.expecting(200, answer);
        return Answers.read(answer, "acquire jobs response", bytes -> {
            JsonNode json = StrictJson.oneValue(bytes);
            List<JsonNode> values = json == null ? List.of()
                    : StrictJson.array(StrictJson.requireObject(json, "acquire jobs response"), "value");
            return values.stream().map(value -> {
                if (!value.isIntegralNumber() || !value.canConvertToLong()) {
                    throw new StrictJson.AnswerCannotBeReadException("An acquired job is not a whole number.");
                }
                return value.asLong();
            }).toList();
        });
    }

    private static RequestFailedException tokenExpired(Answer answer) {
        return Failures.of(answer.request(), Optional.of(answer), "message queue token expired", null,
                Set.of(KnownFailure.MESSAGE_QUEUE_TOKEN_EXPIRED));
    }

    private static URI withRawQuery(URI address, String rawQuery) {
        String withoutQuery = address.toString().replaceFirst("[?#].*$", "");
        return URI.create(rawQuery == null || rawQuery.isEmpty() ? withoutQuery : withoutQuery + "?" + rawQuery);
    }
}
