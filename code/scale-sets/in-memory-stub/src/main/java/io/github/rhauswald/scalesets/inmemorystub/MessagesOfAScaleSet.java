package io.github.rhauswald.scalesets.inmemorystub;

import io.github.rhauswald.scalesets.api.JobMessage;
import io.github.rhauswald.scalesets.api.ScaleSetMessage;
import io.github.rhauswald.scalesets.api.ScaleSetStatistics;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.LongSupplier;

// The message queue of one scale set. Job messages gather until a poll packs them, at most 50, into a message with
// a new ID; a message comes again to every poll after a lower ID until it is deleted. Used under the made-up GitHub's
// lock.
final class MessagesOfAScaleSet {

    static final int MOST_JOB_MESSAGES = 50;

    private final List<JobMessage> gathering = new ArrayList<>();
    private final TreeMap<Long, List<JobMessage>> undeleted = new TreeMap<>();

    void add(JobMessage message) {
        gathering.add(message);
    }

    Optional<Map.Entry<Long, List<JobMessage>>> firstAfter(long lastMessageId, LongSupplier newMessageId) {
        Map.Entry<Long, List<JobMessage>> sent = undeleted.higherEntry(lastMessageId);
        if (sent != null) {
            return Optional.of(sent);
        }
        if (gathering.isEmpty()) {
            return Optional.empty();
        }
        List<JobMessage> packed = gathering.subList(0, Math.min(MOST_JOB_MESSAGES, gathering.size()));
        long id = newMessageId.getAsLong();
        undeleted.put(id, List.copyOf(packed));
        packed.clear();
        return Optional.of(Map.entry(id, undeleted.get(id)));
    }

    void delete(long messageId) {
        undeleted.remove(messageId);
    }

    static ScaleSetMessage message(long messageId, List<JobMessage> jobMessages, ScaleSetStatistics statistics) {
        List<JobMessage.JobAvailable> available = new ArrayList<>();
        List<JobMessage.JobAssigned> assigned = new ArrayList<>();
        List<JobMessage.JobStarted> started = new ArrayList<>();
        List<JobMessage.JobCompleted> completed = new ArrayList<>();
        for (JobMessage jobMessage : jobMessages) {
            switch (jobMessage) {
                case JobMessage.JobAvailable m -> available.add(m);
                case JobMessage.JobAssigned m -> assigned.add(m);
                case JobMessage.JobStarted m -> started.add(m);
                case JobMessage.JobCompleted m -> completed.add(m);
            }
        }
        return new ScaleSetMessage(messageId, Optional.of(statistics), available, assigned, started, completed);
    }
}
