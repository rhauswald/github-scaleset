package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.JitRunnerConfig;
import io.github.rhauswald.scalesets.api.JitRunnerSetting;
import io.github.rhauswald.scalesets.api.MessageSession;
import io.github.rhauswald.scalesets.api.RunnerGroup;
import io.github.rhauswald.scalesets.api.RunnerReference;
import io.github.rhauswald.scalesets.api.RunnerScaleSet;
import io.github.rhauswald.scalesets.api.ScaleSetService;
import io.github.rhauswald.scalesets.api.ScaleSetToWrite;
import io.github.rhauswald.scalesets.api.SystemInfo;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.UnaryOperator;

// The scale sets of one place over GitHub's HTTP APIs. Follows client.go of the Go client.
public final class GitHubScaleSetService implements ScaleSetService {

    private final ActionsService service;

    GitHubScaleSetService(ActionsService service) {
        this.service = Objects.requireNonNull(service, "service");
    }

    // The same connection with a retry policy adjusted from this one's: it shares the admin token, its renewal and the
    // system info, and its message sessions use the adjusted policy too (WithRequestRetry of the Go client).
    public GitHubScaleSetService withRetryPolicy(UnaryOperator<RetryPolicy> adjust) {
        return new GitHubScaleSetService(service.withRetryPolicy(Objects.requireNonNull(adjust, "adjust")));
    }

    @Override
    public Optional<RunnerScaleSet> scaleSetNamed(int runnerGroupId, String name)
            throws IOException, InterruptedException {
        return ScaleSetEndpoints.scaleSetNamed(service, runnerGroupId, Objects.requireNonNull(name, "name"));
    }

    @Override
    public List<RunnerScaleSet> scaleSetsInGroup(int runnerGroupId) throws IOException, InterruptedException {
        return ScaleSetEndpoints.scaleSetsInGroup(service, runnerGroupId);
    }

    @Override
    public Optional<RunnerScaleSet> scaleSetWithId(int scaleSetId) throws IOException, InterruptedException {
        return ScaleSetEndpoints.scaleSetWithId(service, scaleSetId);
    }

    @Override
    public RunnerGroup runnerGroupNamed(String name) throws IOException, InterruptedException {
        return ScaleSetEndpoints.runnerGroupNamed(service, Objects.requireNonNull(name, "name"));
    }

    @Override
    public RunnerScaleSet createScaleSet(ScaleSetToWrite scaleSet) throws IOException, InterruptedException {
        return ScaleSetEndpoints.createScaleSet(service, Objects.requireNonNull(scaleSet, "scaleSet"));
    }

    @Override
    public RunnerScaleSet updateScaleSet(int scaleSetId, ScaleSetToWrite scaleSet)
            throws IOException, InterruptedException {
        return ScaleSetEndpoints.updateScaleSet(service, scaleSetId, Objects.requireNonNull(scaleSet, "scaleSet"));
    }

    @Override
    public void deleteScaleSet(int scaleSetId) throws IOException, InterruptedException {
        ScaleSetEndpoints.deleteScaleSet(service, scaleSetId);
    }

    @Override
    public JitRunnerConfig generateJitRunnerConfig(int scaleSetId, JitRunnerSetting setting)
            throws IOException, InterruptedException {
        return RunnerEndpoints.generateJitRunnerConfig(service, scaleSetId, Objects.requireNonNull(setting, "setting"));
    }

    @Override
    public Optional<RunnerReference> runnerWithId(long runnerId) throws IOException, InterruptedException {
        return RunnerEndpoints.runnerWithId(service, runnerId);
    }

    @Override
    public Optional<RunnerReference> runnerNamed(String name) throws IOException, InterruptedException {
        return RunnerEndpoints.runnerNamed(service, Objects.requireNonNull(name, "name"));
    }

    @Override
    public void removeRunner(long runnerId) throws IOException, InterruptedException {
        RunnerEndpoints.removeRunner(service, runnerId);
    }

    @Override
    public MessageSession openMessageSession(int scaleSetId, String owner) throws IOException, InterruptedException {
        return GitHubMessageSession.open(service, scaleSetId, owner);
    }

    @Override
    public SystemInfo systemInfo() {
        return service.systemInfo();
    }

    @Override
    public void changeSystemInfo(SystemInfo systemInfo) {
        service.changeSystemInfo(Objects.requireNonNull(systemInfo, "systemInfo"));
    }
}
