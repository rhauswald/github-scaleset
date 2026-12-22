package io.github.rhauswald.scalesets.inmemorystub;

import io.github.rhauswald.scalesets.api.JitRunnerConfig;
import io.github.rhauswald.scalesets.api.JitRunnerSetting;
import io.github.rhauswald.scalesets.api.MessageSession;
import io.github.rhauswald.scalesets.api.RequestFailedException;
import io.github.rhauswald.scalesets.api.RunnerGroup;
import io.github.rhauswald.scalesets.api.RunnerReference;
import io.github.rhauswald.scalesets.api.RunnerScaleSet;
import io.github.rhauswald.scalesets.api.ScaleSetService;
import io.github.rhauswald.scalesets.api.ScaleSetToWrite;
import io.github.rhauswald.scalesets.api.SystemInfo;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

// The scale set service of a made-up GitHub, signed in whatever the sign-in.
public final class ScaleSetServiceOfAMadeUpGitHub implements ScaleSetService {

    private final PartsOfAMadeUpGitHub parts;
    private volatile SystemInfo systemInfo;

    ScaleSetServiceOfAMadeUpGitHub(PartsOfAMadeUpGitHub parts, SystemInfo systemInfo) {
        this.parts = parts;
        this.systemInfo = Objects.requireNonNull(systemInfo, "systemInfo");
    }

    @Override
    public Optional<RunnerScaleSet> scaleSetNamed(int runnerGroupId, String name)
            throws RequestFailedException, InterruptedException {
        return parts.lock().serve(CallToAMadeUpGitHub.SCALE_SET_NAMED, () -> parts.scaleSets()
                .named(runnerGroupId, name).map(parts.scaleSets()::asGitHubAnswers));
    }

    @Override
    public List<RunnerScaleSet> scaleSetsInGroup(int runnerGroupId)
            throws RequestFailedException, InterruptedException {
        return parts.lock().serve(CallToAMadeUpGitHub.SCALE_SETS_IN_GROUP, () -> parts.scaleSets()
                .inGroup(runnerGroupId).stream().map(parts.scaleSets()::asGitHubAnswers).toList());
    }

    // A scale set that is not there is empty, as the contract allows; GitHub's 404 would do the same to the program.
    @Override
    public Optional<RunnerScaleSet> scaleSetWithId(int scaleSetId) throws RequestFailedException, InterruptedException {
        return parts.lock().serve(CallToAMadeUpGitHub.SCALE_SET_WITH_ID, () -> Optional
                .ofNullable(parts.state().scaleSets().get(scaleSetId)).map(parts.scaleSets()::asGitHubAnswers));
    }

    @Override
    public RunnerGroup runnerGroupNamed(String name) throws RequestFailedException, InterruptedException {
        return parts.lock().serve(CallToAMadeUpGitHub.RUNNER_GROUP_NAMED, () -> parts.scaleSets()
                .runnerGroupNamed(name));
    }

    @Override
    public RunnerScaleSet createScaleSet(ScaleSetToWrite scaleSet) throws RequestFailedException, InterruptedException {
        return parts.lock().serve(CallToAMadeUpGitHub.CREATE_SCALE_SET, () -> parts.scaleSets()
                .asGitHubAnswers(parts.scaleSets().create(scaleSet)));
    }

    @Override
    public RunnerScaleSet updateScaleSet(int scaleSetId, ScaleSetToWrite scaleSet)
            throws RequestFailedException, InterruptedException {
        return parts.lock().serve(CallToAMadeUpGitHub.UPDATE_SCALE_SET, () -> parts.scaleSets()
                .asGitHubAnswers(parts.scaleSets().update(scaleSetId, scaleSet)));
    }

    @Override
    public void deleteScaleSet(int scaleSetId) throws RequestFailedException, InterruptedException {
        parts.lock().serve(CallToAMadeUpGitHub.DELETE_SCALE_SET, () -> {
            parts.scaleSets().delete(scaleSetId);
            return null;
        });
    }

    @Override
    public JitRunnerConfig generateJitRunnerConfig(int scaleSetId, JitRunnerSetting setting)
            throws RequestFailedException, InterruptedException {
        return parts.lock().serve(CallToAMadeUpGitHub.GENERATE_JIT_RUNNER_CONFIG, () -> parts.runners()
                .register(parts.scaleSets().withId(scaleSetId), setting));
    }

    @Override
    public Optional<RunnerReference> runnerWithId(long runnerId) throws RequestFailedException, InterruptedException {
        return parts.lock().serve(CallToAMadeUpGitHub.RUNNER_WITH_ID, () -> Optional.of(parts.runners()
                .withId(runnerId).reference()));
    }

    @Override
    public Optional<RunnerReference> runnerNamed(String name) throws RequestFailedException, InterruptedException {
        return parts.lock().serve(CallToAMadeUpGitHub.RUNNER_NAMED, () -> parts.runners().named(name)
                .map(MadeUpRunner::reference));
    }

    @Override
    public void removeRunner(long runnerId) throws RequestFailedException, InterruptedException {
        parts.lock().serve(CallToAMadeUpGitHub.REMOVE_RUNNER, () -> {
            parts.runners().remove(runnerId);
            return null;
        });
    }

    @Override
    public MessageSession openMessageSession(int scaleSetId, String owner)
            throws RequestFailedException, InterruptedException {
        return parts.lock().serve(CallToAMadeUpGitHub.OPEN_MESSAGE_SESSION, () -> new MessageSessionOfAMadeUpGitHub(
                parts, scaleSetId, parts.sessions().open(scaleSetId, owner)));
    }

    @Override
    public SystemInfo systemInfo() {
        return systemInfo;
    }

    @Override
    public void changeSystemInfo(SystemInfo newSystemInfo) {
        systemInfo = Objects.requireNonNull(newSystemInfo, "systemInfo");
    }
}
