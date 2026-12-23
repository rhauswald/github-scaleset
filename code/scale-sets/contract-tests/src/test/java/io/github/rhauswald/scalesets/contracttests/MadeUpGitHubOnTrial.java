package io.github.rhauswald.scalesets.contracttests;

import io.github.rhauswald.scalesets.api.JitRunnerConfig;
import io.github.rhauswald.scalesets.api.ScaleSetService;
import io.github.rhauswald.scalesets.inmemorystub.JobAsSeenByGitHub;
import io.github.rhauswald.scalesets.inmemorystub.JobToQueue;
import io.github.rhauswald.scalesets.inmemorystub.MadeUpGitHub;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

// A made-up GitHub for one scenario alone, in a time moved by hand.
final class MadeUpGitHubOnTrial implements GitHubOnTrial {

    private static final Duration HOLD_OF_A_POLL = Duration.ofMillis(1);

    private final TimeMovedByHand time = new TimeMovedByHand();
    private final MadeUpGitHub gitHub = new MadeUpGitHub(time, HOLD_OF_A_POLL);

    @Override
    public ScaleSetService service() {
        return gitHub.service();
    }

    @Override
    public Time time() {
        return time;
    }

    @Override
    public QueuedJobs queueJobs(String label, int howMany, int timeoutMinutes) {
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < howMany; i++) {
            ids.add(gitHub.queueJob(JobToQueue.labelled(label)));
        }
        return new QueuedJobs() {
            @Override
            public List<JobOnThePage> onThePage() {
                return ids.stream().map(id -> onThePageAs(gitHub.job(id))).toList();
            }

            @Override
            public void cancel() {
                throw new UnsupportedOperationException("The made-up GitHub has no button to cancel a workflow.");
            }

            @Override
            public void remove() {
                // It goes with the made-up GitHub.
            }
        };
    }

    @Override
    public RunnerOnTrial runner(JitRunnerConfig config) {
        return new RunnerOnTrial() {
            private Optional<Long> job = Optional.empty();

            @Override
            public void connect() {
                job = gitHub.runnerConnectsWithoutAccepting(config.encodedJitConfig());
            }

            @Override
            public boolean isSentAJob(Duration within) {
                return job.isPresent();
            }

            @Override
            public void accept() {
                gitHub.runnerAccepts(config.encodedJitConfig());
            }

            @Override
            public void renew() {
                // The made-up GitHub does not mind a silent runner.
            }

            @Override
            public void report(String result) {
                gitHub.jobFinishes(job.orElseThrow(), result);
            }

            @Override
            public void disconnect() {
                // The made-up GitHub does not notice.
            }
        };
    }

    @Override
    public boolean outlivesTheScenario() {
        return false;
    }

    @Override
    public void note(String scenario, String what, Object value) {
        // Nothing made up is a measurement.
    }

    private static QueuedJobs.JobOnThePage onThePageAs(JobAsSeenByGitHub job) {
        return new QueuedJobs.JobOnThePage(switch (job.state()) {
            case WAITING, AVAILABLE, ASSIGNED, SENT -> "queued";
            case RUNNING -> "in_progress";
            case FINISHED -> "completed";
        }, job.result().map(result -> switch (result) {
            case "succeeded" -> "success";
            case "failed", "abandoned" -> "failure";
            case "canceled" -> "cancelled";
            default -> result;
        }));
    }
}
