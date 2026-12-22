package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.FailedResponse;
import io.github.rhauswald.scalesets.api.KnownFailure;
import io.github.rhauswald.scalesets.api.RateLimitedException;
import io.github.rhauswald.scalesets.api.RequestFailedException;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

// Turns a failed request into a RequestFailedException (errors.go of the Go client): the status, GitHub's request IDs,
// the exception the Actions service named, rate limits, and what the failure is known to mean. Never puts a body of a
// successful answer, a query or a token into the message.
//
// The message reads like Go's: request GET https://host/path failed(status="404", activity_id="…",
// github_request_id="…"): <cause>. A rate limit puts "rate limited (retry after …): " before it.
final class Failures {

    private static final String ACTIVITY_ID = "ActivityId";
    private static final String GITHUB_REQUEST_ID = "X-GitHub-Request-Id";

    private Failures() {
    }

    // cause says what was wrong, such as "unexpected status code: 500" or "runner scale set list missing value".
    // alsoKnown adds what the caller knows, such as MESSAGE_QUEUE_TOKEN_EXPIRED for a 401 of the message queue; the
    // body of such an answer is then not interpreted. The message of thrown is added to the cause only when it is an
    // IOException, as a failure to reach GitHub is; others, such as a JSON error, may quote the body.
    static RequestFailedException of(HttpRequest request, Answer answer, String cause) {
        return of(request, Optional.of(answer), cause, null, Set.of());
    }

    // A Retry-After given as a date is measured from when the answer came, by the client's clock.
    static RequestFailedException of(HttpRequest request, Optional<Answer> answer, String cause, Throwable thrown,
                                     Set<KnownFailure> alsoKnown) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(answer, "answer");
        Objects.requireNonNull(cause, "cause");
        Objects.requireNonNull(alsoKnown, "alsoKnown");
        String head = "request " + request.method() + " " + redacted(request.uri()) + " failed";
        String reason = thrown instanceof IOException && thrown.getMessage() != null
                ? cause + ": " + thrown.getMessage() : cause;
        if (answer.isEmpty()) {
            return new RequestFailedException(sentence(head + ": " + reason), thrown, Optional.empty(), alsoKnown,
                    Optional.empty());
        }
        Answer failed = answer.get();
        ErrorBodies.Reading reading = ErrorBodies.read(failed, alsoKnown);
        String message = head + "(status=" + quoted(String.valueOf(failed.status()))
                + failed.headers().firstValue(ACTIVITY_ID).map(id -> ", activity_id=" + quoted(id)).orElse("")
                + failed.headers().firstValue(GITHUB_REQUEST_ID).map(id -> ", github_request_id=" + quoted(id))
                        .orElse("")
                + "): " + reason + reading.detail();
        // The body of a successful answer can hold tokens or runner configs, so it is not kept.
        FailedResponse response = new FailedResponse(failed.status(), failed.headers().map(),
                successful(failed.status()) ? new byte[0] : failed.rawBody());
        Set<KnownFailure> known = alsoKnown.isEmpty() ? EnumSet.noneOf(KnownFailure.class) : EnumSet.copyOf(alsoKnown);
        reading.known().ifPresent(known::add);
        Optional<RateLimits.RateLimit> limit = RateLimits.of(failed.status(), failed.headers(), reading.message(),
                failed.at());
        if (limit.isPresent()) {
            Optional<String> wait = Optional.of(limit.get().retryAfter()).filter(after -> !after.isZero())
                    .map(after -> " (retry after " + after + ")");
            return new RateLimitedException(sentence("rate limited" + wait.orElse("") + ": " + message), thrown,
                    response, known, reading.exception(), limit.get().kind(), limit.get().retryAfter(),
                    limit.get().reset(), failed.rateLimitedRetries());
        }
        switch (failed.status()) {
            case 400 -> known.add(KnownFailure.BAD_REQUEST);
            case 401 -> known.add(KnownFailure.UNAUTHORIZED);
            case 404 -> known.add(KnownFailure.NOT_FOUND);
            case 409 -> known.add(KnownFailure.CONFLICT);
            default -> {
                // No meaning known from the status alone.
            }
        }
        return new RequestFailedException(sentence(message), thrown, Optional.of(response), known,
                reading.exception());
    }

    // The address without user, query and fragment, for messages and logs.
    static String redacted(URI address) {
        Objects.requireNonNull(address, "address");
        if (address.isOpaque() || address.getRawAuthority() == null) {
            return address.getScheme() == null ? "" : address.getScheme() + ":";
        }
        String authority = address.getRawAuthority();
        authority = authority.substring(authority.lastIndexOf('@') + 1);
        String path = address.getRawPath() == null ? "" : address.getRawPath();
        return address.getScheme() + "://" + authority + path;
    }

    private static boolean successful(int status) {
        return status >= 200 && status <= 299;
    }

    private static String sentence(String message) {
        return message.endsWith(".") ? message : message + ".";
    }

    // Quotes a header value as Go's %q does, so that it cannot break the message or a log line.
    private static String quoted(String value) {
        StringBuilder quoted = new StringBuilder("\"");
        value.codePoints().forEach(c -> {
            if (c == '"' || c == '\\') {
                quoted.append('\\').appendCodePoint(c);
            } else if (c < 0x20 || c == 0x7f) {
                quoted.append(String.format("\\x%02x", c));
            } else {
                quoted.appendCodePoint(c);
            }
        });
        return quoted.append('"').toString();
    }
}
