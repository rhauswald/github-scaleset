package io.github.rhauswald.scalesets.contracttests;

import io.github.rhauswald.scalesets.api.JobMessage;

import java.time.Instant;

// A job message and when it came. Shown without what the message says, as a failed assertion lands in public logs.
record Told(Instant at, JobMessage message) {
    @Override
    public String toString() {
        return message.getClass().getSimpleName() + " at " + at;
    }
}
