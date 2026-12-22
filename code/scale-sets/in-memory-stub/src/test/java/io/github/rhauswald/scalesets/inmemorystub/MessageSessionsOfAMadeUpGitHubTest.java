package io.github.rhauswald.scalesets.inmemorystub;

import io.github.rhauswald.scalesets.api.KnownFailure;
import io.github.rhauswald.scalesets.api.MessageSession;
import io.github.rhauswald.scalesets.api.RequestFailedException;
import io.github.rhauswald.scalesets.api.ScaleSetService;
import io.github.rhauswald.scalesets.api.ScaleSetStatistics;
import io.github.rhauswald.scalesets.api.ScaleSetToWrite;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MessageSessionsOfAMadeUpGitHubTest {

    private final MadeUpGitHub gitHub = new MadeUpGitHub();
    private final ScaleSetService service = gitHub.service();

    @Test
    void theSecondSessionOfAScaleSetIsRefusedAsAConflict() throws Exception {
        int id = service.createScaleSet(ScaleSetToWrite.named("macos", 1, List.of())).id();
        service.openMessageSession(id, "first");

        RequestFailedException e = assertThrows(RequestFailedException.class,
                () -> service.openMessageSession(id, "second"));

        assertTrue(e.is(KnownFailure.CONFLICT));
        assertTrue(e.getMessage().contains("already has an active session"), e.getMessage());
        assertEquals("RunnerScaleSetSessionConflictException", e.actionsException().orElseThrow().typeName());
        assertEquals(409, e.response().orElseThrow().status());
    }

    @Test
    void closingASessionFreesTheScaleSetForTheNext() throws Exception {
        int id = service.createScaleSet(ScaleSetToWrite.named("macos", 1, List.of())).id();
        MessageSession first = service.openMessageSession(id, "first");

        first.close();
        first.close();
        boolean freed = !gitHub.hasSession(id);
        MessageSession second = service.openMessageSession(id, "second");

        assertTrue(freed);
        assertTrue(gitHub.hasSession(id));
        assertEquals("second", second.session().ownerName());
    }

    @Test
    void aClosedSessionIsNotFound() throws Exception {
        int id = service.createScaleSet(ScaleSetToWrite.named("macos", 1, List.of())).id();
        MessageSession session = service.openMessageSession(id, "owner");
        session.close();

        RequestFailedException e = assertThrows(RequestFailedException.class, () -> session.nextMessage(0, 1));

        assertTrue(e.is(KnownFailure.NOT_FOUND));
    }

    @Test
    void aSessionOfAnUnknownScaleSetIsNotFound() {
        RequestFailedException e = assertThrows(RequestFailedException.class,
                () -> service.openMessageSession(7, "owner"));

        assertTrue(e.is(KnownFailure.NOT_FOUND));
    }

    @Test
    void aSessionCarriesTheStatisticsOfItsScaleSet() throws Exception {
        int id = service.createScaleSet(ScaleSetToWrite.named("macos", 1, List.of())).id();
        gitHub.queueJob(JobToQueue.labelled("macos"));
        MessageSession session = service.openMessageSession(id, "owner");
        ScaleSetStatistics none = new ScaleSetStatistics(0, 0, 0, 0, 0, 0, 0);
        Optional<ScaleSetStatistics> atOpening = session.session().statistics();

        session.nextMessage(0, 1);

        assertEquals(Optional.of(none), atOpening);
        assertEquals(Optional.of(new ScaleSetStatistics(1, 0, 0, 0, 0, 0, 0)), session.session().statistics());
        assertEquals("macos", session.session().runnerScaleSet().orElseThrow().name());
        assertFalse(session.session().messageQueueAccessToken().isEmpty());
    }
}
