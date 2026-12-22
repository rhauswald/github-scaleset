package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.RunnerScaleSetSession;

import tools.jackson.databind.JsonNode;

import java.util.UUID;

// The JSON of a message session, as RunnerScaleSetSession of types.go. Reading throws
// StrictJson.AnswerCannotBeReadException.
final class SessionJson {

    // Go's uuid.Nil, which an absent session ID reads as and which a new session is sent with.
    static final UUID NO_SESSION_ID = new UUID(0, 0);

    private SessionJson() {
    }

    static RunnerScaleSetSession session(JsonNode json) {
        StrictJson.requireObject(json, "message session");
        return new RunnerScaleSetSession(sessionId(json), StrictJson.text(json, "ownerName"),
                StrictJson.object(json, "runnerScaleSet").map(ScaleSetJson::scaleSet),
                StrictJson.text(json, "messageQueueUrl"), StrictJson.text(json, "messageQueueAccessToken"),
                ScaleSetJson.statistics(json, "statistics"));
    }

    // As Go marshals a RunnerScaleSetSession with only its owner: the nil session ID is sent all the same.
    static String newSession(String owner) {
        return StrictJson.JSON.writeValueAsString(StrictJson.JSON.createObjectNode()
                .put("sessionId", NO_SESSION_ID.toString())
                .put("ownerName", owner));
    }

    private static UUID sessionId(JsonNode json) {
        String text = StrictJson.text(json, "sessionId");
        if (text.isEmpty()) {
            return NO_SESSION_ID;
        }
        try {
            return UUID.fromString(text);
        } catch (IllegalArgumentException e) {
            throw new StrictJson.AnswerCannotBeReadException("The field \"sessionId\" is not a UUID.");
        }
    }
}
