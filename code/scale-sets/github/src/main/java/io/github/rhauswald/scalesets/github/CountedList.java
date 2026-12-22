package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.RequestFailedException;

import tools.jackson.databind.JsonNode;

import java.util.List;

// The lists the Actions service answers with: {"count": n, "value": [...]}. The Go client trusts count over the
// length of value, and so does this.
record CountedList(int count, List<JsonNode> values) {

    CountedList {
        values = List.copyOf(values);
    }

    // A null answer is an empty list when nullIsEmpty, else an error. Throws StrictJson.AnswerCannotBeReadException.
    static CountedList of(byte[] body, boolean nullIsEmpty) {
        JsonNode json = StrictJson.oneValue(body);
        if (json == null) {
            if (nullIsEmpty) {
                return new CountedList(0, List.of());
            }
            throw new StrictJson.AnswerCannotBeReadException("The list is null.");
        }
        StrictJson.requireObject(json, "list");
        return new CountedList(StrictJson.number(json, "count"), StrictJson.array(json, "value"));
    }

    // The first value, for a count of 1.
    JsonNode first(Answer answer, String what) throws RequestFailedException {
        if (values.isEmpty()) {
            throw Answers.failure(answer, what + " missing value");
        }
        return values.getFirst();
    }
}
