package io.github.rhauswald.scalesets.api;

// How many jobs and runners a scale set has now. Scale on totalAssignedJobs: it counts the jobs waiting for a runner
// and the jobs running.
public record ScaleSetStatistics(int totalAvailableJobs, int totalAcquiredJobs, int totalAssignedJobs,
                                 int totalRunningJobs, int totalRegisteredRunners, int totalBusyRunners,
                                 int totalIdleRunners) {
}
