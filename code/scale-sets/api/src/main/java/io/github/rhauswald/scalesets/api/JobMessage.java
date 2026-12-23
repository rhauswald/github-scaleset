package io.github.rhauswald.scalesets.api;

import java.util.Objects;

// The job messages a scale set gets.
// Measured on 2026-12-23, for the scale sets of a repository: a job comes with JobAssigned at once, and JobAvailable
// never came. A job no runner accepts for 300 seconds is told as JobCompleted with result "canceled" and queued again,
// but not after its third assignment, which stays.
// JobStarted comes up to 49 seconds after the runner accepted.
// Assumed, from the Go client: a JobAvailable must be acquired (MessageSession.acquireJobs) or it stays unassigned.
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
