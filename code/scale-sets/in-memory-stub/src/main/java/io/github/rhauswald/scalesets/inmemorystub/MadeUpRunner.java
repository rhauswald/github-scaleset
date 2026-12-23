package io.github.rhauswald.scalesets.inmemorystub;

import io.github.rhauswald.scalesets.api.RunnerReference;

import java.util.Optional;

// A runner registered with a JIT config. It is idle once it connected and until it is sent a job, which it accepts at
// once or not; it is gone when its one job finished. Used under the made-up GitHub's lock.
final class MadeUpRunner {

    private final long id;
    private final String name;
    private final int scaleSetId;
    private final String encodedJitConfig;
    private boolean connected;
    private boolean accepts;
    private Optional<Long> job = Optional.empty();

    MadeUpRunner(long id, String name, int scaleSetId, String encodedJitConfig) {
        this.id = id;
        this.name = name;
        this.scaleSetId = scaleSetId;
        this.encodedJitConfig = encodedJitConfig;
    }

    void connect(boolean acceptsItsJob) {
        connected = true;
        accepts = acceptsItsJob;
    }

    void take(long runnerRequestId) {
        job = Optional.of(runnerRequestId);
    }

    // It did not accept in time. It can be removed now, and is sent nothing more until it connects again.
    void loseTheJob() {
        job = Optional.empty();
        connected = false;
    }

    boolean isIdle() {
        return connected && job.isEmpty();
    }

    RunnerReference reference() {
        return new RunnerReference(id, name, scaleSetId);
    }

    long id() {
        return id;
    }

    String name() {
        return name;
    }

    int scaleSetId() {
        return scaleSetId;
    }

    String encodedJitConfig() {
        return encodedJitConfig;
    }

    boolean accepts() {
        return accepts;
    }

    boolean connected() {
        return connected;
    }

    Optional<Long> job() {
        return job;
    }
}
