package io.github.rhauswald.scalesets.github;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

// Waits without waiting: records each pause and moves the made-up clock on by it.
final class FakePause implements Pause {

    private final MadeUpClock clock;
    private final List<Duration> pauses = new CopyOnWriteArrayList<>();

    FakePause(MadeUpClock clock) {
        this.clock = clock;
    }

    @Override
    public void pause(Duration duration) throws InterruptedException {
        if (Thread.interrupted()) {
            throw new InterruptedException("Interrupted while pausing.");
        }
        pauses.add(duration);
        clock.advance(duration);
    }

    List<Duration> pauses() {
        return List.copyOf(pauses);
    }
}
