package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.ActionsException;
import io.github.rhauswald.scalesets.api.KnownFailure;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.Set;

// Reads the body of a failed answer for what it says (responseErrorCause of errors.go of the Go client): the exception
// the Actions service named, or a plain text message. The body of a successful answer is never read here.
final class ErrorBodies {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final List<Named> NAMED = List.of(
            new Named("AgentExistsException", KnownFailure.RUNNER_EXISTS, ": runner exists"),
            new Named("AgentNotFoundException", KnownFailure.RUNNER_NOT_FOUND, ": runner not found"),
            new Named("JobStillRunningException", KnownFailure.JOB_STILL_RUNNING, ": job still running"));

    // An exception of the Actions service with a known meaning.
    private record Named(String typeName, KnownFailure known, String meaning) {
    }

    private ErrorBodies() {
    }

    // detail goes into the exception's message after the cause; message is what the body says, used to tell a
    // secondary rate limit, and is not put into the exception's message unless the Actions service named it.
    record Reading(String detail, String message, Optional<ActionsException> exception, Optional<KnownFailure> known) {

        static Reading nothing(String detail) {
            return new Reading(detail, "", Optional.empty(), Optional.empty());
        }

        Reading withMessage(String newMessage) {
            return new Reading(detail, newMessage, exception, known);
        }
    }

    static Reading read(Answer answer, Set<KnownFailure> alsoKnown) {
        if (answer.status() >= 200 && answer.status() <= 299) {
            return Reading.nothing("");
        }
        byte[] body = answer.body();
        if (body.length == 0) {
            return Reading.nothing(": unknown error");
        }
        String text = new String(body, StandardCharsets.UTF_8);
        // When the caller already knows what the failure means, the body is not interpreted.
        if (!alsoKnown.isEmpty()) {
            return Reading.nothing("").withMessage(text);
        }
        Optional<JsonNode> tree = objectIn(body);
        if (tree.isEmpty()) {
            if (answer.headers().firstValue("Content-Type").orElse("").contains("text/plain")) {
                return Reading.nothing("").withMessage(text);
            }
            return Reading.nothing(": failed to unmarshal error response body: the body is not an error object");
        }
        String typeName = StrictJson.field(tree.get(), "typeName").map(JsonNode::asString).orElse("");
        String message = StrictJson.field(tree.get(), "message").map(JsonNode::asString).orElse("");
        if (typeName.isEmpty() && message.isEmpty()) {
            return Reading.nothing("");
        }
        Optional<Named> named = NAMED.stream().filter(candidate -> typeName.contains(candidate.typeName())).findFirst();
        return new Reading(named.map(Named::meaning).orElse("") + ": " + typeName + ": " + message, message,
                Optional.of(new ActionsException(typeName, message)), named.map(Named::known));
    }

    // The body as an object with string fields typeName and message where present, as Go's json.Unmarshal into the
    // exception struct accepts it; null counts as an empty object.
    private static Optional<JsonNode> objectIn(byte[] body) {
        try {
            JsonNode tree = JSON.readTree(body);
            if (tree == null || tree.isMissingNode() || tree.isNull()) {
                return Optional.of(JSON.createObjectNode());
            }
            boolean usable = tree.isObject() && StrictJson.field(tree, "typeName").map(JsonNode::isString).orElse(true)
                    && StrictJson.field(tree, "message").map(JsonNode::isString).orElse(true);
            return usable ? Optional.of(tree) : Optional.empty();
        } catch (JacksonException notJson) {
            return Optional.empty();
        }
    }
}
