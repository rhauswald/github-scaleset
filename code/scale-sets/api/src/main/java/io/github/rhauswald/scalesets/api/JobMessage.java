package io.github.rhauswald.scalesets.api;

import java.util.Objects;

// The job messages a scale set gets. A JobAvailable must be acquired (MessageSession.acquireJobs) or it stays
// unassigned. A job can be assigned, completed with result "canceled" and assigned again, up to three times.
public sealed interface JobMessage {

    JobDetails job();

    record JobAvailable(String acquireJobUrl, JobDetails job) implements JobMessage {
        public JobAvailable {
            Objects.requireNonNull(acquireJobUrl, "acquireJobUrl");
            Objects.requireNonNull(job, "job");
        }
    }

    record JobAssigned(JobDetails job) implements JobMessage {
        public JobAssigned {
            Objects.requireNonNull(job, "job");
        }
    }

    record JobStarted(long runnerId, String runnerName, JobDetails job) implements JobMessage {
        public JobStarted {
            Objects.requireNonNull(runnerName, "runnerName");
            Objects.requireNonNull(job, "job");
        }
    }

    record JobCompleted(String result, long runnerId, String runnerName, JobDetails job) implements JobMessage {
        public JobCompleted {
            Objects.requireNonNull(result, "result");
            Objects.requireNonNull(runnerName, "runnerName");
            Objects.requireNonNull(job, "job");
        }
    }
}
