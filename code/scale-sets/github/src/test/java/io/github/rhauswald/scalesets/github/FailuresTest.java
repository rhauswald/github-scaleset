package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.ActionsException;
import io.github.rhauswald.scalesets.api.KnownFailure;
import io.github.rhauswald.scalesets.api.RateLimitedException;
import io.github.rhauswald.scalesets.api.RequestFailedException;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static io.github.rhauswald.scalesets.github.MadeUpAnswers.answer;
import static io.github.rhauswald.scalesets.github.MadeUpAnswers.get;
import static io.github.rhauswald.scalesets.github.MadeUpAnswers.post;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Follows errors_test.go, the error parts of rate_limit_test.go, url_redaction_test.go and errors_example_test.go of
// the Go client: what a failed request's exception says and is known to mean.
class FailuresTest {

    private static final HttpRequest REQUEST = get("https://example.com/org/repo");
    private static final String JIT = "https://example.com/_apis/runtime/runnerscalesets/1/generatejitconfig";

    @Test
    void anAddressLosesItsUserQueryAndFragmentButKeepsItsEncoding() {
        for (String raw : List.of("https://example.com/path%2Fsegment?",
                "https://example.com/path%2Fsegment#fragment%2Fvalue",
                "https://sensitive-user:sensitive-password@example.com/path%2Fsegment?token=sensitive-query"
                        + "#sensitive-fragment")) {
            assertEquals("https://example.com/path%2Fsegment", Failures.redacted(URI.create(raw)), raw);
        }
        assertEquals("http://localhost:8080/a", Failures.redacted(URI.create("http://u@localhost:8080/a?b")));
    }

    @Test
    void withoutAnAnswerTheMessageNamesTheRequestAndTheFailure() {
        IOException cause = new IOException("transport failed");
        HttpRequest request = get("https://sensitive-user:sensitive-password@actions.example/queue"
                + "?token=sensitive-query#sensitive-fragment");

        RequestFailedException failure = Failures.of(request, Optional.empty(), "failed to send request", cause,
                Set.of());

        assertEquals("request GET https://actions.example/queue failed: failed to send request: transport failed.",
                failure.getMessage());
        assertSame(cause, failure.getCause());
        assertEquals(Optional.empty(), failure.response());
        assertEquals(Set.of(), failure.knownFailures());
    }

    @Test
    void anEmptyBodyIsAnUnknownErrorWithTheRequestIds() {
        RequestFailedException failure = Failures.of(REQUEST, answer(REQUEST, 404, "", "ActivityId", "activity-id",
                "X-GitHub-Request-Id", "request-id"), "unexpected status code: 404");

        assertEquals("request GET https://example.com/org/repo failed(status=\"404\", activity_id=\"activity-id\", "
                + "github_request_id=\"request-id\"): unexpected status code: 404: unknown error.",
                failure.getMessage());
        assertTrue(failure.is(KnownFailure.NOT_FOUND));
        assertEquals(404, failure.response().orElseThrow().status());
        assertEquals(Optional.of("request-id"), failure.response().orElseThrow().header("X-GitHub-Request-Id"));
    }

    @Test
    void aPlainTextBodyIsKeptButNotPrinted() {
        String body = "example plain text error";

        RequestFailedException failure = Failures.of(REQUEST, answer(REQUEST, 400, body, "Content-Type",
                "text/plain"), "unexpected status code: 400");

        assertFalse(failure.getMessage().contains(body));
        assertTrue(failure.is(KnownFailure.BAD_REQUEST));
        assertArrayEquals(body.getBytes(StandardCharsets.UTF_8), failure.response().orElseThrow().body());
    }

    @Test
    void whatTheCallerKnowsSkipsReadingTheBody() {
        String body = "{\"typeName\":\"AgentExistsException\",\"message\":\"should not be parsed\"}";

        RequestFailedException failure = Failures.of(REQUEST, Optional.of(answer(REQUEST, 401, body)),
                "unexpected status code: 401", null, Set.of(KnownFailure.MESSAGE_QUEUE_TOKEN_EXPIRED));

        assertEquals(Set.of(KnownFailure.MESSAGE_QUEUE_TOKEN_EXPIRED, KnownFailure.UNAUTHORIZED),
                failure.knownFailures());
        assertFalse(failure.getMessage().contains("should not be parsed"));
        assertEquals(Optional.empty(), failure.actionsException());
    }

    @Test
    void theExceptionsOfTheActionsServiceHaveKnownMeanings() {
        assertNamed(409, "AgentExistsException", "runner already exists", KnownFailure.RUNNER_EXISTS,
                KnownFailure.CONFLICT);
        assertNamed(404, "AgentNotFoundException", "missing", KnownFailure.RUNNER_NOT_FOUND, KnownFailure.NOT_FOUND);
        assertNamed(409, "JobStillRunningException", "still running", KnownFailure.JOB_STILL_RUNNING,
                KnownFailure.CONFLICT);
        assertNamed(500, "SomeException", "example error message");
    }

    @Test
    void aBodyThatIsNoErrorObjectIsKeptButNotPrinted() {
        for (String bad : List.of("not-json", "[1]", "{\"typeName\":1}")) {
            RequestFailedException failure = Failures.of(REQUEST, answer(REQUEST, 400, bad, "Content-Type",
                    "application/json"), "unexpected status code: 400");

            assertTrue(failure.getMessage().contains("failed to unmarshal error response body"), bad);
            assertFalse(failure.getMessage().contains(bad), bad);
            assertArrayEquals(bad.getBytes(StandardCharsets.UTF_8), failure.response().orElseThrow().body());
        }
    }

    @Test
    void theBodyOfASuccessfulAnswerIsNeverReadNorPrinted() {
        String body = "{\"typeName\":\"AgentExistsException\",\"message\":\"secret-token\"}";
        IllegalStateException decoding = new IllegalStateException("Unexpected token 'secret-token'");

        RequestFailedException failure = Failures.of(REQUEST, Optional.of(answer(REQUEST, 200, body)),
                "failed to decode the answer", decoding, Set.of());

        assertEquals("request GET https://example.com/org/repo failed(status=\"200\"): failed to decode the answer.",
                failure.getMessage());
        assertEquals(Set.of(), failure.knownFailures());
        assertEquals(Optional.empty(), failure.actionsException());
        assertSame(decoding, failure.getCause());
    }

    @Test
    void aByteOrderMarkBeforeTheBodyIsSkipped() {
        String body = "\uFEFF{\"typeName\":\"AgentNotFoundException\",\"message\":\"missing\"}";

        RequestFailedException failure = Failures.of(REQUEST, answer(REQUEST, 404, body), "unexpected status");

        assertTrue(failure.is(KnownFailure.RUNNER_NOT_FOUND));
    }

    @Test
    void aHeaderValueCannotBreakTheMessage() {
        RequestFailedException failure = Failures.of(REQUEST, answer(REQUEST, 500, "", "ActivityId",
                "a\"b\nc"), "unexpected status code: 500");

        assertTrue(failure.getMessage().contains("activity_id=\"a\\\"b\\x0ac\""), failure.getMessage());
    }

    @Test
    void a429BecomesARateLimitThatKeepsTheWholeContext() {
        HttpRequest request = post(JIT);
        String exception = "{\"typeName\":\"ConfigureTooManyRunnersException\",\"message\":\"too many runners\"}";

        RequestFailedException failure = Failures.of(request, answer(request, 429, exception, 2, "Retry-After", "30",
                "ActivityId", "activity-id"), "unexpected status code: 429");

        RateLimitedException limit = assertInstanceOf(RateLimitedException.class, failure);
        assertEquals(RateLimitedException.Kind.SECONDARY, limit.kind());
        assertEquals(429, limit.status());
        assertEquals(Duration.ofSeconds(30), limit.retryAfter());
        assertEquals(2, limit.retries());
        assertEquals("ConfigureTooManyRunnersException", limit.actionsException().orElseThrow().typeName());
        assertTrue(limit.getMessage().startsWith("rate limited (retry after PT30S): request POST " + JIT
                + " failed(status=\"429\", activity_id=\"activity-id\")"), limit.getMessage());
        assertTrue(limit.getMessage().contains("too many runners"));
    }

    @Test
    void aRateLimited403BecomesARateLimit() {
        HttpRequest request = post(JIT);

        RequestFailedException failure = Failures.of(request, answer(request, 403,
                "{\"message\":\"API rate limit exceeded\"}", "X-RateLimit-Remaining", "0"), "unexpected status");

        RateLimitedException limit = assertInstanceOf(RateLimitedException.class, failure);
        assertEquals(RateLimitedException.Kind.PRIMARY, limit.kind());
        assertEquals(403, limit.status());
    }

    @Test
    void aSecondaryLimitIsFoundInTheMessageOfTheBodyOnly() {
        assertSecondary("{\"message\":\"You have exceeded a secondary rate limit. Please wait.\"}", "application/json",
                true);
        assertSecondary("{\"message\":\"You have exceeded a SECONDARY RATE LIMIT.\"}", "application/json", true);
        assertSecondary("{\"message\":\"You have exceeded a secondary \\u0072ate limit.\"}", "application/json", true);
        assertSecondary("You have exceeded a secondary rate limit.", "text/plain; charset=utf-8", true);
        assertSecondary("{\"message\":\"Resource not accessible by integration\",\"documentation\":"
                + "\"secondary rate limits\"}", "application/json", false);
        assertSecondary("{\"message\":\"You have exceeded a secondary rate limit.\"", "application/json", false);
    }

    @Test
    void otherStatusesKeepTheirMeaningEvenWithRetryAfter() {
        RequestFailedException failure = Failures.of(REQUEST, answer(REQUEST, 404, "{\"message\":\"missing\"}",
                "Retry-After", "30"), "unexpected status code: 404");

        assertFalse(failure instanceof RateLimitedException);
        assertTrue(failure.is(KnownFailure.NOT_FOUND));
    }

    @Test
    void anUnrelated403IsNoRateLimit() {
        RequestFailedException failure = Failures.of(REQUEST, answer(REQUEST, 403,
                "{\"typeName\":\"AccessDeniedException\",\"message\":\"forbidden\"}"), "unexpected status code: 403");

        assertFalse(failure instanceof RateLimitedException);
        assertFalse(failure.getMessage().contains("rate limited"));
        assertEquals(Set.of(), failure.knownFailures());
    }

    @Test
    void a401WithARequestIdIsUnauthorized() {
        RequestFailedException failure = Failures.of(REQUEST, answer(REQUEST, 401, "", "X-GitHub-Request-Id",
                "request-123"), "unexpected status code: 401");

        assertTrue(failure.is(KnownFailure.UNAUTHORIZED));
        assertEquals(Optional.of("request-123"), failure.response().orElseThrow().header("x-github-request-id"));
    }

    private static void assertNamed(int status, String typeName, String message, KnownFailure... known) {
        String body = "{\"typeName\":\"" + typeName + "\",\"message\":\"" + message + "\"}";

        RequestFailedException failure = Failures.of(REQUEST, answer(REQUEST, status, body, "Content-Type",
                "application/json"), "unexpected status code: " + status);

        assertEquals(Set.of(known), failure.knownFailures(), typeName);
        assertEquals(Optional.of(new ActionsException(typeName, message)), failure.actionsException());
        assertTrue(failure.getMessage().contains(typeName + ": " + message), failure.getMessage());
    }

    private static void assertSecondary(String body, String contentType, boolean limited) {
        HttpRequest request = post(JIT);

        RequestFailedException failure = Failures.of(request, answer(request, 403, body, "Content-Type",
                contentType, "ActivityId", "activity-id", "X-GitHub-Request-Id", "request-id"), "unexpected status");

        assertEquals(limited, failure instanceof RateLimitedException, body);
        if (failure instanceof RateLimitedException limit) {
            assertEquals(RateLimitedException.Kind.SECONDARY, limit.kind());
            assertEquals(Duration.ZERO, limit.retryAfter());
            assertEquals(Optional.empty(), limit.reset());
            assertTrue(limit.getMessage().contains("request POST " + JIT + " failed(status=\"403\", "
                    + "activity_id=\"activity-id\", github_request_id=\"request-id\")"), limit.getMessage());
        }
    }
}
