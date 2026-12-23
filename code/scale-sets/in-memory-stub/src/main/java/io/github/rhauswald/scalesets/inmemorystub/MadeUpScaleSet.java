package io.github.rhauswald.scalesets.inmemorystub;

import io.github.rhauswald.scalesets.api.Label;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

// A scale set as the made-up GitHub keeps it: what was written, the capacity its last poll reported, its session and
// its messages. Used under the made-up GitHub's lock.
final class MadeUpScaleSet {

    private final int id;
    private final Instant createdOn;
    private final MessagesOfAScaleSet messages = new MessagesOfAScaleSet();
    private String name;
    private int runnerGroupId;
    private List<Label> labels;
    private boolean disableUpdate;
    private int reportedCapacity;
    private Optional<UUID> session = Optional.empty();

    MadeUpScaleSet(int id, String name, int runnerGroupId, List<Label> labels, boolean disableUpdate,
                   Instant createdOn) {
        this.id = id;
        this.createdOn = createdOn;
        change(name, runnerGroupId, labels, disableUpdate);
    }

    void change(String newName, int newRunnerGroupId, List<Label> newLabels, boolean newDisableUpdate) {
        name = newName;
        runnerGroupId = newRunnerGroupId;
        labels = List.copyOf(newLabels);
        disableUpdate = newDisableUpdate;
    }

    // GitHub compares labels without regard to case.
    boolean fits(List<String> jobLabels) {
        Set<String> own = labels.stream().map(label -> label.name().toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        return jobLabels.stream().allMatch(label -> own.contains(label.toLowerCase(Locale.ROOT)));
    }

    void reportCapacity(int capacity) {
        reportedCapacity = Math.max(0, capacity);
    }

    void openSession(UUID sessionId) {
        session = Optional.of(sessionId);
    }

    // The capacity stays: GitHub keeps assigning jobs to a scale set without a session (measured on 2026-12-23).
    void closeSession() {
        session = Optional.empty();
    }

    boolean hasSession(UUID sessionId) {
        return session.equals(Optional.of(sessionId));
    }

    int id() {
        return id;
    }

    String name() {
        return name;
    }

    int runnerGroupId() {
        return runnerGroupId;
    }

    List<Label> labels() {
        return labels;
    }

    boolean disableUpdate() {
        return disableUpdate;
    }

    Instant createdOn() {
        return createdOn;
    }

    int reportedCapacity() {
        return reportedCapacity;
    }

    Optional<UUID> session() {
        return session;
    }

    MessagesOfAScaleSet messages() {
        return messages;
    }
}
