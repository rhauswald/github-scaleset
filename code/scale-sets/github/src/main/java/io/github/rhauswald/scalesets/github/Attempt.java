package io.github.rhauswald.scalesets.github;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

// What the retry hooks see of one attempt: the method and the address without its query, the status, headers and
// buffered body of its answer, or the IOException that ended it, or both when an answer came but its body could not be
// read (then the body is empty). The hooks are the program's code, so they never see the request's headers, which
// carry its token, nor the body of a successful answer, which can hold tokens or runner configs: that body is empty
// here. number counts the attempts of a request from zero; at is when the attempt ended, by the client's clock, so that
// a Retry-After given as a date is measured from it.
public record Attempt(String method, URI address, int number, Instant at, OptionalInt status, HttpHeaders headers,
                      byte[] body, Optional<IOException> failure) {

    private static final HttpHeaders NO_HEADERS = HttpHeaders.of(Map.of(), (name, value) -> true);
    private static final byte[] NO_BODY = new byte[0];

    public Attempt {
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(address, "address");
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(headers, "headers");
        Objects.requireNonNull(failure, "failure");
        if (number < 0) {
            throw new IllegalArgumentException("The number of an attempt counts from zero.");
        }
        if (status.isEmpty() && failure.isEmpty()) {
            throw new IllegalArgumentException("An attempt without an answer has a failure.");
        }
        body = successful(status) ? NO_BODY : body.clone();
    }

    static Attempt answered(HttpRequest request, int number, Instant at, int status, HttpHeaders headers,
                            byte[] body) {
        return new Attempt(request.method(), redacted(request), number, at, OptionalInt.of(status), headers, body,
                Optional.empty());
    }

    static Attempt failed(HttpRequest request, int number, Instant at, IOException failure) {
        return new Attempt(request.method(), redacted(request), number, at, OptionalInt.empty(), NO_HEADERS, NO_BODY,
                Optional.of(failure));
    }

    static Attempt answeredWithoutBody(HttpRequest request, int number, Instant at, int status, HttpHeaders headers,
                                       IOException failure) {
        return new Attempt(request.method(), redacted(request), number, at, OptionalInt.of(status), headers, NO_BODY,
                Optional.of(failure));
    }

    public boolean answered() {
        return status.isPresent();
    }

    @Override
    public byte[] body() {
        return body.clone();
    }

    // The same attempt as the hooks of a request without an attempt timeout see it: a body that failed to arrive
    // after its answer is no reason to repeat a request that reached GitHub.
    Attempt withoutBodyFailure() {
        return answered() ? new Attempt(method, address, number, at, status, headers, body, Optional.empty()) : this;
    }

    @Override
    public String toString() {
        return "Attempt[" + method + " " + address + ", number=" + number + ", at=" + at + ", status=" + status
                + ", body=" + body.length + " bytes, failure=" + failure + "]";
    }

    private static boolean successful(OptionalInt status) {
        return status.isPresent() && status.getAsInt() >= 200 && status.getAsInt() <= 299;
    }

    private static URI redacted(HttpRequest request) {
        return URI.create(Failures.redacted(request.uri()));
    }
}
