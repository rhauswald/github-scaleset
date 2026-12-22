package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.RateLimitedException;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

// A Retry-After given as a date is measured from the client's clock, not from the system's, also in the exception
// the caller gets.
class RetryAfterDatesFollowTheClientsClockTest {

    private final MadeUpClock clock = new MadeUpClock(Instant.parse("2031-06-01T12:00:00Z"));
    private final FakeGitHub gitHub = new FakeGitHub(clock);

    @Test
    void theWaitOfARateLimitIsMeasuredFromTheClientsClock() {
        String inThirtySeconds = DateTimeFormatter.RFC_1123_DATE_TIME.format(
                clock.instant().plusSeconds(30).atOffset(ZoneOffset.UTC));
        gitHub.onActions(request -> new FakeGitHub.Reply(429, "", Map.of("Retry-After", inThirtySeconds)));
        GitHubScaleSetService service = MadeUpConnections.to(gitHub, clock)
                .withRetryPolicy(policy -> policy.withMaxRetries(0));

        RateLimitedException limit = assertThrows(RateLimitedException.class, () -> service.runnerWithId(1));

        assertEquals(Duration.ofSeconds(30), limit.retryAfter());
    }
}
