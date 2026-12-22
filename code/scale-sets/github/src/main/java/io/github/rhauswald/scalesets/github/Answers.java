package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.RequestFailedException;

import java.util.Optional;
import java.util.Set;

// Turns answers into results or into failures: the expected status, and a body read strictly (decodeJSONBody of
// common_client.go).
final class Answers {

    private Answers() {
    }

    @FunctionalInterface
    interface Reading<T> {
        T from(byte[] body);
    }

    static Answer expecting(int status, Answer answer) throws RequestFailedException {
        if (answer.status() != status) {
            throw unexpectedStatus(answer);
        }
        return answer;
    }

    static RequestFailedException unexpectedStatus(Answer answer) {
        return failure(answer, "unexpected status code: " + answer.status());
    }

    // reading may throw StrictJson.AnswerCannotBeReadException.
    static <T> T read(Answer answer, String what, Reading<T> reading) throws RequestFailedException {
        try {
            return reading.from(answer.body());
        } catch (StrictJson.AnswerCannotBeReadException e) {
            throw Failures.of(answer.request(), Optional.of(answer), "failed to decode " + what + ": "
                    + e.getMessage(), e, Set.of());
        }
    }

    static RequestFailedException failure(Answer answer, String cause) {
        return Failures.of(answer.request(), answer, cause);
    }
}
