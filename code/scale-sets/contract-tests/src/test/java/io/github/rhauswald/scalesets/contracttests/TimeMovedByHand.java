package io.github.rhauswald.scalesets.contracttests;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

// A pause passes second by second, each only after everything that polls has seen the one before. So ten minutes take
// a moment, and a slow machine changes nothing about what is measured.
final class TimeMovedByHand extends Clock implements Time {

    private static final Duration STEP = Duration.ofSeconds(1);

    private final List<Follower> followers = new CopyOnWriteArrayList<>();
    private volatile Instant now = Instant.parse("2026-12-23T12:00:00Z");

    @Override
    public Instant now() {
        return now;
    }

    @Override
    public void pause(Duration duration) throws InterruptedException {
        Instant end = now.plus(duration);
        while (now.isBefore(end)) {
            now = now.plus(STEP);
            for (Follower follower : followers) {
                follower.catchUp();
            }
        }
    }

    @Override
    public void letFollow(Follower follower) {
        followers.add(follower);
    }

    @Override
    public Instant instant() {
        return now;
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        throw new UnsupportedOperationException("The scenarios know no time zones.");
    }
}
