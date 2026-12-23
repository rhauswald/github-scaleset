package io.github.rhauswald.scalesets.contracttests;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

// The jobs of one workflow run, as GitHub's page shows them.
interface QueuedJobs {

    // The status is queued, in_progress or completed; the conclusion comes with completed.
    record JobOnThePage(String status, Optional<String> conclusion) {
    }

    List<JobOnThePage> onThePage() throws IOException, InterruptedException;

    // As somebody does who presses "Cancel workflow".
    void cancel() throws IOException, InterruptedException;

    // Ends the jobs, whatever they do, and leaves nothing of them.
    void remove() throws IOException, InterruptedException;
}
