package io.github.rhauswald.scalesets.inmemorystub;

import io.github.rhauswald.scalesets.api.RequestFailedException;

import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

// The one lock over the whole made-up GitHub. Every call and every test control runs under it and wakes the polls
// that wait for a change; a call first throws the failure the test injected for it.
final class LockOfAMadeUpGitHub {

    @FunctionalInterface
    interface Step<T> {
        T run() throws RequestFailedException, InterruptedException;
    }

    private final ReentrantLock lock = new ReentrantLock();
    private final Condition changed = lock.newCondition();
    private final InjectedFailures failures = new InjectedFailures();

    <T> T serve(CallToAMadeUpGitHub call, Step<T> step) throws RequestFailedException, InterruptedException {
        lock.lockInterruptibly();
        try {
            failures.throwIfAny(call);
            return step.run();
        } finally {
            changed.signalAll();
            lock.unlock();
        }
    }

    <T> T forTheTest(Supplier<T> step) {
        lock.lock();
        try {
            return step.get();
        } finally {
            changed.signalAll();
            lock.unlock();
        }
    }

    void inject(CallToAMadeUpGitHub call, int times, RequestFailedException failure) {
        forTheTest(() -> {
            failures.add(call, times, failure);
            return null;
        });
    }

    // Waits under the lock until something changed or the time is up; returns the nanoseconds left.
    long awaitChange(long nanos) throws InterruptedException {
        return changed.awaitNanos(nanos);
    }
}
