package io.github.rhauswald.scalesets.contracttests;

import java.io.IOException;
import java.time.Duration;

// A runner made from a JIT config that runs nothing: the scenario decides each of its steps.
interface RunnerOnTrial {

    void connect() throws IOException, InterruptedException;

    // Being sent a job is not yet accepting it.
    boolean isSentAJob(Duration within) throws IOException, InterruptedException;

    void accept() throws IOException, InterruptedException;

    // Tells GitHub that the job still runs, as a real runner does every minute.
    void renew() throws IOException, InterruptedException;

    // One of succeeded, failed, canceled, skipped and abandoned.
    void report(String result) throws IOException, InterruptedException;

    void disconnect() throws IOException, InterruptedException;
}
