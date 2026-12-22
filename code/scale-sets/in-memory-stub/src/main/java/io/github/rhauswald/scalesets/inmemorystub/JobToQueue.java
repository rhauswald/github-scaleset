package io.github.rhauswald.scalesets.inmemorystub;

import java.util.List;
import java.util.Objects;

// A job a test queues at the made-up GitHub, as a workflow's runs-on would: it goes to a scale set whose labels
// contain all of the job's labels.
public record JobToQueue(String ownerName, String repositoryName, String jobWorkflowRef, String jobDisplayName,
                         List<String> labels) {
    public JobToQueue {
        Objects.requireNonNull(ownerName, "ownerName");
        Objects.requireNonNull(repositoryName, "repositoryName");
        Objects.requireNonNull(jobWorkflowRef, "jobWorkflowRef");
        Objects.requireNonNull(jobDisplayName, "jobDisplayName");
        labels = List.copyOf(labels);
        if (labels.isEmpty()) {
            throw new IllegalArgumentException("A job asks for at least one label.");
        }
    }

    // A job of a made-up repository asking for these labels.
    public static JobToQueue labelled(String... labels) {
        return new JobToQueue("made-up-owner", "made-up-repository",
                "made-up-owner/made-up-repository/.github/workflows/build.yml@refs/heads/main", "build",
                List.of(labels));
    }

    public JobToQueue named(String displayName) {
        return new JobToQueue(ownerName, repositoryName, jobWorkflowRef, displayName, labels);
    }
}
