package io.github.rhauswald.scalesets.contracttests;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

// The time a scenario waits in: the real one at GitHub, one moved by hand at the made-up GitHub.
interface Time {

    // Something that polls in the background and has to have seen a moment before the next one comes.
    @FunctionalInterface
    interface Follower {
        void catchUp() throws InterruptedException;
    }

    Instant now();

    void pause(Duration duration) throws InterruptedException;

    void letFollow(Follower follower);

    static Time real() {
        Clock clock = Clock.systemUTC();
        return new Time() {
            @Override
            public Instant now() {
                return clock.instant();
            }

            @Override
            public void pause(Duration duration) throws InterruptedException {
                Thread.sleep(duration);
            }

            @Override
            public void letFollow(Follower follower) {
                // Real time waits for nobody.
            }
        };
    }
}
