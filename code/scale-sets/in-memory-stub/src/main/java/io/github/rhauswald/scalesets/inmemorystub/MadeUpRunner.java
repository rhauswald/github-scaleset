package io.github.rhauswald.scalesets.inmemorystub;

import io.github.rhauswald.scalesets.api.RunnerReference;

import java.util.Optional;

// A runner registered with a JIT config. It is idle once it connected and until it gets a job; it is gone when its
// one job finished. Used under the made-up GitHub's lock.
final class MadeUpRunner {

    private final long id;
    private final String name;
    private final int scaleSetId;
    private final String encodedJitConfig;
    private boolean connected;
    private Optional<Long> job = Optional.empty();

    MadeUpRunner(long id, String name, int scaleSetId, String encodedJitConfig) {
        this.id = id;
        this.name = name;
        this.scaleSetId = scaleSetId;
        this.encodedJitConfig = encodedJitConfig;
    }

    void connect() {
        connected = true;
    }

    void take(long runnerRequestId) {
        job = Optional.of(runnerRequestId);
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

    boolean connected() {
        return connected;
    }

    Optional<Long> job() {
        return job;
    }
}
