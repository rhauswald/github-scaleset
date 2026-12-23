package io.github.rhauswald.scalesets.contracttests;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;

// Reads fields whatever their case: GitHub's services do not agree on one.
final class Json {

    static final ObjectMapper MAPPER = new ObjectMapper();

    private Json() {
    }

    static JsonNode read(String text) {
        try {
            return MAPPER.readTree(text);
        } catch (RuntimeException e) {
            // Without the cause: its message can quote the text, and the text can hold a token.
            throw new IllegalStateException("An answer of " + text.length() + " characters is not JSON.");
        }
    }

    static String write(Object value) {
        return MAPPER.writeValueAsString(value);
    }

    static JsonNode field(JsonNode object, String name) {
        for (Map.Entry<String, JsonNode> entry : object.properties()) {
            if (entry.getKey().equalsIgnoreCase(name)) {
                return entry.getValue();
            }
        }
        throw new IllegalStateException("The answer has no field " + name + ".");
    }

    static String text(JsonNode object, String name) {
        return field(object, name).asString();
    }
}
