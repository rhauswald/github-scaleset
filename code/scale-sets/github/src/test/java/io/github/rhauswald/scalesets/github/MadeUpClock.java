package io.github.rhauswald.scalesets.github;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

// A clock that stands still until the test moves it, also from several threads.
final class MadeUpClock extends Clock {

    private final AtomicReference<Instant> now;

    MadeUpClock(Instant start) {
        now = new AtomicReference<>(start);
    }

    static MadeUpClock atTheStartOfTheTest() {
        return new MadeUpClock(Instant.parse("2026-12-22T09:00:00Z"));
    }

    void advance(Duration duration) {
        now.updateAndGet(instant -> instant.plus(duration));
    }

    @Override
    public Instant instant() {
        return now.get();
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return this;
    }
}
