package io.github.rhauswald.scalesets.github;

import java.time.Duration;

// How the retries wait between attempts. Tests replace it, so that no test waits for real.
@FunctionalInterface
interface Pause {

    Pause SLEEPING = Thread::sleep;

    void pause(Duration duration) throws InterruptedException;
}
