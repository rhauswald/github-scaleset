package io.github.rhauswald.scalesets.github;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

// Reads answers as the Go client decodes them: exactly one JSON value per body, a field that is absent or null has
// Go's zero value, and a field of the wrong kind is an error. Jackson's own messages quote the body, which can hold
// tokens, so they never leave this class.
final class StrictJson {

    static final JsonMapper JSON = JsonMapper.builder().build();

    // Go's zero time, which GitHub sends for a time it does not know.
    private static final Instant ZERO_TIME = Instant.parse("0001-01-01T00:00:00Z");

    private StrictJson() {
    }

    // Null when the body is JSON's null.
    static JsonNode oneValue(byte[] body) {
        JsonNode value;
        try {
            value = JSON.readTree(body);
        } catch (JacksonException e) {
            String where = e.getLocation() == null ? "" : " (at byte " + e.getLocation().getByteOffset() + ")";
            throw new AnswerCannotBeReadException("The answer is not exactly one JSON value" + where + ".");
        }
        if (value.isMissingNode()) {
            throw new AnswerCannotBeReadException("The answer is empty instead of one JSON value.");
        }
        return value.isNull() ? null : value;
    }

    static JsonNode oneObject(byte[] body, String what) {
        JsonNode value = oneValue(body);
        if (value == null) {
            throw new AnswerCannotBeReadException("The " + what + " is null.");
        }
        return requireObject(value, what);
    }

    static JsonNode requireObject(JsonNode value, String what) {
        if (!value.isObject()) {
            throw new AnswerCannotBeReadException("The " + what + " is not a JSON object.");
        }
        return value;
    }

    // As Go's encoding/json, a field is found by its exact name, else by its name in any case: the Actions service
    // writes some names in another case than the Go client's struct tags (such as "runnerSetting").
    static Optional<JsonNode> field(JsonNode object, String name) {
        JsonNode value = object.get(name);
        if (value == null) {
            value = object.properties().stream().filter(property -> property.getKey().equalsIgnoreCase(name))
                    .map(Map.Entry::getValue).findFirst().orElse(null);
        }
        return value == null || value.isNull() ? Optional.empty() : Optional.of(value);
    }

    static String text(JsonNode object, String name) {
        return field(object, name).map(value -> {
            if (!value.isString()) {
                throw wrongKind(name, "a string");
            }
            return value.asString();
        }).orElse("");
    }

    static long longNumber(JsonNode object, String name) {
        return field(object, name).map(value -> {
            if (!value.isIntegralNumber() || !value.canConvertToLong()) {
                throw wrongKind(name, "a whole number");
            }
            return value.asLong();
        }).orElse(0L);
    }

    static int number(JsonNode object, String name) {
        long value = longNumber(object, name);
        if (value != (int) value) {
            throw wrongKind(name, "a whole number of 32 bits");
        }
        return (int) value;
    }

    static boolean bool(JsonNode object, String name) {
        return field(object, name).map(value -> {
            if (!value.isBoolean()) {
                throw wrongKind(name, "true or false");
            }
            return value.asBoolean();
        }).orElse(false);
    }

    // Empty for an absent time and for Go's zero time.
    static Optional<Instant> time(JsonNode object, String name) {
        String text = text(object, name);
        if (text.isEmpty()) {
            return Optional.empty();
        }
        try {
            Instant time = OffsetDateTime.parse(text).toInstant();
            return time.equals(ZERO_TIME) ? Optional.empty() : Optional.of(time);
        } catch (DateTimeParseException e) {
            throw wrongKind(name, "a time in RFC 3339");
        }
    }

    static Optional<JsonNode> object(JsonNode object, String name) {
        return field(object, name).map(value -> {
            if (!value.isObject()) {
                throw wrongKind(name, "an object");
            }
            return value;
        });
    }

    static List<JsonNode> array(JsonNode object, String name) {
        return field(object, name).map(value -> {
            if (!value.isArray()) {
                throw wrongKind(name, "an array");
            }
            List<JsonNode> elements = new ArrayList<>();
            value.forEach(elements::add);
            return elements;
        }).orElse(List.of());
    }

    private static AnswerCannotBeReadException wrongKind(String name, String kind) {
        return new AnswerCannotBeReadException("The field \"" + name + "\" is not " + kind + ".");
    }

    // The answer came, but cannot be read as what the endpoint answers. The message names the field, never a value.
    static final class AnswerCannotBeReadException extends RuntimeException {
        AnswerCannotBeReadException(String message) {
            super(message);
        }
    }
}
