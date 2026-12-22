package io.github.rhauswald.scalesets.inmemorystub;

import io.github.rhauswald.scalesets.api.MessageSession;
import io.github.rhauswald.scalesets.api.RateLimitedException;
import io.github.rhauswald.scalesets.api.RequestFailedException;
import io.github.rhauswald.scalesets.api.ScaleSetService;
import io.github.rhauswald.scalesets.api.ScaleSetToWrite;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FailuresInjectedIntoAMadeUpGitHubTest {

    private final MadeUpGitHub gitHub = new MadeUpGitHub();
    private final ScaleSetService service = gitHub.service();

    @Test
    void theNextCallsFailAsAskedAndThenTheCallWorksAgain() throws Exception {
        int id = service.createScaleSet(ScaleSetToWrite.named("macos", 1, List.of())).id();
        MessageSession session = service.openMessageSession(id, "owner");
        RequestFailedException serverError = RefusalsOfAMadeUpGitHub.withStatus(500);
        gitHub.failNext(CallToAMadeUpGitHub.NEXT_MESSAGE, 2, serverError);

        RequestFailedException first = assertThrows(RequestFailedException.class, () -> session.nextMessage(0, 1));
        RequestFailedException second = assertThrows(RequestFailedException.class, () -> session.nextMessage(0, 1));
        Optional<?> third = session.nextMessage(0, 1);

        assertSame(serverError, first);
        assertSame(serverError, second);
        assertEquals(500, first.response().orElseThrow().status());
        assertEquals(Optional.empty(), third);
    }

    @Test
    void aRateLimitIsInjectedWithItsWait() {
        gitHub.failNext(CallToAMadeUpGitHub.CREATE_SCALE_SET, RefusalsOfAMadeUpGitHub.rateLimited(
                Duration.ofSeconds(30)));

        RateLimitedException e = assertThrows(RateLimitedException.class,
                () -> service.createScaleSet(ScaleSetToWrite.named("macos", 1, List.of())));

        assertEquals(429, e.status());
        assertEquals(Duration.ofSeconds(30), e.retryAfter());
    }

    @Test
    void anInjectedFailureChangesNothing() throws Exception {
        gitHub.failNext(CallToAMadeUpGitHub.CREATE_SCALE_SET, RefusalsOfAMadeUpGitHub.unreachable());

        assertThrows(RequestFailedException.class,
                () -> service.createScaleSet(ScaleSetToWrite.named("macos", 1, List.of())));

        assertTrue(service.scaleSetsInGroup(1).isEmpty());
        assertEquals(1, service.createScaleSet(ScaleSetToWrite.named("macos", 1, List.of())).id());
    }
}
