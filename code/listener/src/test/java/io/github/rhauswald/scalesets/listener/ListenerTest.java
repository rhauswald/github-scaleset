package io.github.rhauswald.scalesets.listener;

import io.github.rhauswald.scalesets.api.ScaleSetMessage;
import io.github.rhauswald.scalesets.api.ScaleSetStatistics;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

// Follows listener/listener_test.go of the Go client.
class ListenerTest {

    private static final SettingsOfAListener SETTINGS = new SettingsOfAListener(1, 10);

    @Test
    void theScaleSetIdIsRequiredAndTheMostRunnersCannotBeNegative() {
        assertThrows(IllegalArgumentException.class, () -> new SettingsOfAListener(0, 10));
        assertThrows(IllegalArgumentException.class, () -> new SettingsOfAListener(1, -1));
        assertEquals(0, new SettingsOfAListener(1, 0).maxRunners());
        assertEquals(Integer.MAX_VALUE, new SettingsOfAListener(1, Integer.MAX_VALUE).maxRunners());
    }

    @Test
    void theScalerFirstGetsTheStatisticsOfTheSessionAsTheInitialMessage() {
        FakeMessageSession session = new FakeMessageSession(Optional.of(assignedJobs(2)));
        Listener listener = new Listener(session, SETTINGS);

        assertThrows(InterruptedException.class, () -> listener.run(message -> {
            session.events.add("scale " + describe(message));
            Thread.currentThread().interrupt();
        }));

        assertEquals(List.of("scale -1 with 2 assigned jobs"), session.events);
        assertFalse(Thread.currentThread().isInterrupted());
    }

    @Test
    void aSessionWithoutStatisticsIsRefusedBeforeTheScalerIsCalled() {
        FakeMessageSession session = new FakeMessageSession(Optional.empty());
        Listener listener = new Listener(session, SETTINGS);

        assertThrows(TheSessionHasNoStatisticsException.class,
                () -> listener.run(message -> session.events.add("scale " + describe(message))));

        assertEquals(List.of(), session.events);
    }

    @Test
    void aMessageIsDeletedAfterItIsScaledAndItsIdIsUsedForTheNextPoll() {
        FakeMessageSession session = new FakeMessageSession(Optional.of(assignedJobs(0)))
                .thenAnswer(() -> Optional.of(ScaleSetMessage.onlyStatistics(1, assignedJobs(3))))
                .thenAnswer(() -> {
                    Thread.currentThread().interrupt();
                    return Optional.empty();
                });
        Listener listener = new Listener(session, SETTINGS);

        assertThrows(InterruptedException.class,
                () -> listener.run(message -> session.events.add("scale " + describe(message))));

        assertEquals(List.of("scale -1 with 0 assigned jobs", "poll after 0 for 10", "scale 1 with 3 assigned jobs",
                "delete 1", "poll after 1 for 10", "scale nothing"), session.events);
    }

    @Test
    void aMessageThatCameWhileTheThreadWasInterruptedIsScaledAndDeletedBeforeTheRunEnds() {
        FakeMessageSession session = new FakeMessageSession(Optional.of(assignedJobs(2)))
                .thenAnswer(() -> {
                    Thread.currentThread().interrupt();
                    return Optional.of(ScaleSetMessage.onlyStatistics(1, assignedJobs(3)));
                });
        Listener listener = new Listener(session, SETTINGS);

        assertThrows(InterruptedException.class,
                () -> listener.run(message -> session.events.add("scale " + describe(message))));

        assertEquals(List.of("scale -1 with 2 assigned jobs", "poll after 0 for 10", "scale 1 with 3 assigned jobs",
                "delete 1"), session.events);
        assertFalse(Thread.currentThread().isInterrupted());
    }

    @Test
    void anInterruptDuringTheDeletionEndsTheRunWithoutLeavingTheThreadInterrupted() {
        FakeMessageSession session = new FakeMessageSession(Optional.of(assignedJobs(2)))
                .thenAnswer(() -> {
                    Thread.currentThread().interrupt();
                    return Optional.of(ScaleSetMessage.onlyStatistics(1, assignedJobs(3)));
                })
                .deletingWith(() -> {
                    throw new InterruptedException("Interrupted again while deleting.");
                });
        Listener listener = new Listener(session, SETTINGS);

        InterruptedException interrupted = assertThrows(InterruptedException.class,
                () -> listener.run(message -> session.events.add("scale " + describe(message))));

        assertEquals("Interrupted again while deleting.", interrupted.getMessage());
        assertFalse(Thread.currentThread().isInterrupted());
    }

    @Test
    void aSessionWithoutIdIsRefusedBeforeTheScalerIsCalled() {
        FakeMessageSession session = new FakeMessageSession(new UUID(0, 0), Optional.of(assignedJobs(2)));
        Listener listener = new Listener(session, SETTINGS);

        assertThrows(TheSessionHasNoIdException.class,
                () -> listener.run(message -> session.events.add("scale " + describe(message))));

        assertEquals(List.of(), session.events);
    }

    @Test
    void aMessageIsNotDeletedWhenScalingItFails() {
        IOException scaleFailed = new IOException("Scaling failed.");
        FakeMessageSession session = new FakeMessageSession(Optional.of(assignedJobs(0)))
                .thenAnswer(() -> Optional.of(ScaleSetMessage.onlyStatistics(1, assignedJobs(3))));
        Listener listener = new Listener(session, SETTINGS);

        IOException failed = assertThrows(IOException.class, () -> listener.run(message -> {
            session.events.add("scale " + describe(message));
            if (message.orElseThrow().messageId() == 1) {
                throw scaleFailed;
            }
        }));

        assertSame(scaleFailed, failed);
        assertEquals(List.of("scale -1 with 0 assigned jobs", "poll after 0 for 10", "scale 1 with 3 assigned jobs"),
                session.events);
    }

    @Test
    void aFailedPollEndsTheRunWithItsFailure() {
        IOException pollFailed = new IOException("The poll failed.");
        FakeMessageSession session = new FakeMessageSession(Optional.of(assignedJobs(0)))
                .thenAnswer(() -> {
                    throw pollFailed;
                });
        Listener listener = new Listener(session, SETTINGS);

        IOException failed = assertThrows(IOException.class,
                () -> listener.run(message -> session.events.add("scale " + describe(message))));

        assertSame(pollFailed, failed);
        assertEquals(List.of("scale -1 with 0 assigned jobs", "poll after 0 for 10"), session.events);
    }

    @Test
    void aFailedDeletionEndsTheRunWithItsFailure() {
        IOException deletionFailed = new IOException("The deletion failed.");
        FakeMessageSession session = new FakeMessageSession(Optional.of(assignedJobs(0)))
                .thenAnswer(() -> Optional.of(ScaleSetMessage.onlyStatistics(7, assignedJobs(1))))
                .deletingWith(() -> {
                    throw deletionFailed;
                });
        Listener listener = new Listener(session, SETTINGS);

        IOException failed = assertThrows(IOException.class,
                () -> listener.run(message -> session.events.add("scale " + describe(message))));

        assertSame(deletionFailed, failed);
        assertEquals(List.of("scale -1 with 0 assigned jobs", "poll after 0 for 10", "scale 7 with 1 assigned jobs",
                "delete 7"), session.events);
    }

    @Test
    void theMostRunnersChangedDuringTheRunAreToldAtTheNextPoll() {
        FakeMessageSession session = new FakeMessageSession(Optional.of(assignedJobs(0)))
                .thenAnswer(Optional::empty)
                .thenAnswer(() -> {
                    Thread.currentThread().interrupt();
                    return Optional.empty();
                });
        Listener listener = new Listener(session, new SettingsOfAListener(1, 5));

        assertThrows(InterruptedException.class, () -> listener.run(message -> listener.changeMaxRunners(3)));

        assertEquals(List.of("poll after 0 for 3", "poll after 0 for 3"), session.events);
        assertThrows(IllegalArgumentException.class, () -> listener.changeMaxRunners(-1));
    }

    @Test
    void theMostRunnersOfTheSettingsAreToldAtTheFirstPoll() {
        FakeMessageSession session = new FakeMessageSession(Optional.of(assignedJobs(0)))
                .thenAnswer(() -> {
                    Thread.currentThread().interrupt();
                    return Optional.empty();
                });
        Listener listener = new Listener(session, new SettingsOfAListener(1, 5));

        assertThrows(InterruptedException.class, () -> listener.run(message -> {
        }));

        assertEquals(List.of("poll after 0 for 5"), session.events);
    }

    private static ScaleSetStatistics assignedJobs(int count) {
        return new ScaleSetStatistics(0, 0, count, 0, 0, 0, 0);
    }

    private static String describe(Optional<ScaleSetMessage> message) {
        return message.map(m -> m.messageId() + " with "
                + m.statistics().orElseThrow().totalAssignedJobs() + " assigned jobs").orElse("nothing");
    }
}
