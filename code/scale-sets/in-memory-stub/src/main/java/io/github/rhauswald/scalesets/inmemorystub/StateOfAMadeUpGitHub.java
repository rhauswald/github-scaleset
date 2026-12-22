package io.github.rhauswald.scalesets.inmemorystub;

import io.github.rhauswald.scalesets.api.RunnerGroup;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

// What the made-up GitHub knows: runner groups, scale sets, jobs in the order queued, runners, and the counters its
// IDs come from. Used under the made-up GitHub's lock.
final class StateOfAMadeUpGitHub {

    static final String ADDRESS = "https://made-up.github.invalid/_apis/runtime";

    private final Clock clock;
    private final Duration holdOfAPoll;
    private final Map<Integer, RunnerGroup> runnerGroups = new TreeMap<>();
    private final Map<Integer, MadeUpScaleSet> scaleSets = new TreeMap<>();
    private final Map<Long, MadeUpJob> jobs = new LinkedHashMap<>();
    private final Map<Long, MadeUpRunner> runners = new TreeMap<>();
    private int lastScaleSetId;
    private long lastRunnerRequestId;
    private long lastRunnerId;
    private long lastMessageId;

    StateOfAMadeUpGitHub(Clock clock, Duration holdOfAPoll) {
        this.clock = clock;
        this.holdOfAPoll = holdOfAPoll;
        runnerGroups.put(1, new RunnerGroup(1, RunnerGroup.DEFAULT_GROUP_NAME, 0, true));
    }

    Instant now() {
        return clock.instant();
    }

    Duration holdOfAPoll() {
        return holdOfAPoll;
    }

    Map<Integer, RunnerGroup> runnerGroups() {
        return runnerGroups;
    }

    Map<Integer, MadeUpScaleSet> scaleSets() {
        return scaleSets;
    }

    Map<Long, MadeUpJob> jobs() {
        return jobs;
    }

    Map<Long, MadeUpRunner> runners() {
        return runners;
    }

    int nextScaleSetId() {
        return ++lastScaleSetId;
    }

    long nextRunnerRequestId() {
        return ++lastRunnerRequestId;
    }

    long nextRunnerId() {
        return ++lastRunnerId;
    }

    long nextMessageId() {
        return ++lastMessageId;
    }
}
