package io.github.rhauswald.scalesets.inmemorystub;

import io.github.rhauswald.scalesets.api.ConnectionsToScaleSets;
import io.github.rhauswald.scalesets.api.RequestFailedException;
import io.github.rhauswald.scalesets.api.RunnerGroup;
import io.github.rhauswald.scalesets.api.RunnerReference;
import io.github.rhauswald.scalesets.api.ScaleSetStatistics;
import io.github.rhauswald.scalesets.api.SettingsOfAConnection;
import io.github.rhauswald.scalesets.api.SystemInfo;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

// A GitHub with runner groups, scale sets, jobs and runners in memory, behaving as GitHub's scale set service does
// for a program that uses the contract. The test plays the rest of the world: it queues jobs, connects runners, ends
// jobs and makes calls fail. Safe to use from several threads; opens no port.
public final class MadeUpGitHub implements ConnectionsToScaleSets {

    private static final Duration DEFAULT_HOLD_OF_A_POLL = Duration.ofMillis(100);
    private static final Duration LONGEST_HOLD_OF_A_POLL = Duration.ofHours(1);

    private final PartsOfAMadeUpGitHub parts;

    public MadeUpGitHub() {
        this(Clock.systemUTC(), DEFAULT_HOLD_OF_A_POLL);
    }

    // holdOfAPoll is how long nextMessage waits for a message; GitHub's is about 50 seconds.
    public MadeUpGitHub(Clock clock, Duration holdOfAPoll) {
        if (!holdOfAPoll.isPositive() || holdOfAPoll.compareTo(LONGEST_HOLD_OF_A_POLL) > 0) {
            throw new IllegalArgumentException("The hold of a poll is positive and at most an hour.");
        }
        parts = PartsOfAMadeUpGitHub.of(clock, holdOfAPoll);
    }

    public ScaleSetServiceOfAMadeUpGitHub service() {
        return new ScaleSetServiceOfAMadeUpGitHub(parts, SystemInfo.unnamed());
    }

    // Any sign-in is accepted.
    @Override
    public ScaleSetServiceOfAMadeUpGitHub connect(SettingsOfAConnection settings) {
        return new ScaleSetServiceOfAMadeUpGitHub(parts, settings.systemInfo());
    }

    public RunnerGroup addRunnerGroup(String name) {
        return parts.lock().forTheTest(() -> parts.scaleSets().addRunnerGroup(name));
    }

    // Returns the job's runner request ID.
    public long queueJob(JobToQueue job) {
        return parts.lock().forTheTest(() -> parts.offering().queue(job));
    }

    // The runner made from this JIT config connects to GitHub. Returns the job it started, if one was assigned.
    public Optional<Long> runnerConnects(String encodedJitConfig) {
        return parts.lock().forTheTest(() -> parts.course().connect(parts.runners().withJitConfig(encodedJitConfig)));
    }

    // A running job ends with "succeeded", "failed" or "canceled"; its runner goes.
    public void jobFinishes(long runnerRequestId, String result) {
        parts.lock().forTheTest(() -> {
            parts.course().finish(runnerRequestId, result);
            return null;
        });
    }

    // An assigned job no runner took is canceled; it waits again unless it was assigned three times.
    public void cancelAssignment(long runnerRequestId) {
        parts.lock().forTheTest(() -> {
            parts.course().cancelAssignment(runnerRequestId);
            return null;
        });
    }

    public void failNext(CallToAMadeUpGitHub call, RequestFailedException failure) {
        failNext(call, 1, failure);
    }

    public void failNext(CallToAMadeUpGitHub call, int times, RequestFailedException failure) {
        parts.lock().inject(call, times, failure);
    }

    // The runner request IDs of the jobs no scale set got yet, in the order queued.
    public List<Long> jobsWaiting() {
        return parts.lock().forTheTest(() -> parts.offering().waiting());
    }

    public JobAsSeenByGitHub job(long runnerRequestId) {
        return parts.lock().forTheTest(() -> Optional.ofNullable(parts.state().jobs().get(runnerRequestId))
                .orElseThrow(() -> new IllegalArgumentException("There is no job " + runnerRequestId + "."))
                .seen());
    }

    public ScaleSetStatistics statisticsOf(int scaleSetId) {
        return parts.lock().forTheTest(() -> CountsOfAScaleSet.of(parts.state(), scaleSetId));
    }

    public boolean hasSession(int scaleSetId) {
        return parts.lock().forTheTest(() -> Optional.ofNullable(parts.state().scaleSets().get(scaleSetId))
                .flatMap(MadeUpScaleSet::session).isPresent());
    }

    public List<RunnerReference> runners() {
        return parts.lock().forTheTest(() -> parts.state().runners().values().stream()
                .map(MadeUpRunner::reference).toList());
    }
}
