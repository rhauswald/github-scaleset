package io.github.rhauswald.scalesets.inmemorystub;

import io.github.rhauswald.scalesets.api.RequestFailedException;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

// The failures a test asked for, per call, in the order asked. Used under the made-up GitHub's lock.
final class InjectedFailures {

    private final Map<CallToAMadeUpGitHub, Deque<RequestFailedException>> waiting =
            new EnumMap<>(CallToAMadeUpGitHub.class);

    void add(CallToAMadeUpGitHub call, int times, RequestFailedException failure) {
        Objects.requireNonNull(call, "call");
        Objects.requireNonNull(failure, "failure");
        if (times < 1) {
            throw new IllegalArgumentException("A failure is injected at least once, not " + times + " times.");
        }
        Deque<RequestFailedException> failures = waiting.computeIfAbsent(call, ignored -> new ArrayDeque<>());
        for (int i = 0; i < times; i++) {
            failures.addLast(failure);
        }
    }

    void throwIfAny(CallToAMadeUpGitHub call) throws RequestFailedException {
        Deque<RequestFailedException> failures = waiting.get(call);
        if (failures != null && !failures.isEmpty()) {
            throw failures.removeFirst();
        }
    }
}
