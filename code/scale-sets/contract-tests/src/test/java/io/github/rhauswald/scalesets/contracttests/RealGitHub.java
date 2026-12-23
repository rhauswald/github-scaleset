package io.github.rhauswald.scalesets.contracttests;

import io.github.rhauswald.scalesets.api.ConnectionsToScaleSets;
import io.github.rhauswald.scalesets.api.JitRunnerConfig;
import io.github.rhauswald.scalesets.api.PlaceOfTheRunners;
import io.github.rhauswald.scalesets.api.RunnerGroup;
import io.github.rhauswald.scalesets.api.RunnerScaleSet;
import io.github.rhauswald.scalesets.api.ScaleSetService;
import io.github.rhauswald.scalesets.api.SettingsOfAConnection;
import io.github.rhauswald.scalesets.api.SignIn;
import io.github.rhauswald.scalesets.api.SystemInfo;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;

// The real GitHub, signed in once for all scenarios. Set by environment variables:
// - CONTRACT_TESTS_REPOSITORY: owner/name of the repository whose jobs are used;
// - CONTRACT_TESTS_TOKEN: may register runners at the place;
// - CONTRACT_TESTS_JOBS_TOKEN: may start and end workflow runs; without it, the one above does that too;
// - CONTRACT_TESTS_REF: the branch whose contract-test-jobs.yml is started, otherwise main;
// - CONTRACT_TESTS_PLACE: the address the scale sets belong to, otherwise the repository.
final class RealGitHub implements GitHubOnTrial {

    // Older than any run of the suite can be: a job on GitHub's runners ends after six hours.
    private static final Duration AGE_OF_LEFTOVERS = Duration.ofHours(7);
    private static RealGitHub connected;

    private final ScaleSetService service;
    private final JobsWorkflow jobs;
    private final Time time = Time.real();

    private RealGitHub() throws IOException, InterruptedException {
        String repository = required("CONTRACT_TESTS_REPOSITORY");
        String token = required("CONTRACT_TESTS_TOKEN");
        service = connect(place(), token);
        jobs = new JobsWorkflow(repository, setting("CONTRACT_TESTS_REF", "main"),
                setting("CONTRACT_TESTS_JOBS_TOKEN", token));
        removeLeftovers();
    }

    static synchronized RealGitHub connected() throws IOException, InterruptedException {
        if (connected == null) {
            connected = new RealGitHub();
        }
        return connected;
    }

    static ScaleSetService connect(String place, String token) throws IOException, InterruptedException {
        return ConnectionsToScaleSets.theInstalledOne().connect(new SettingsOfAConnection(
                PlaceOfTheRunners.at(place), new SignIn.PersonalAccessToken(token), SystemInfo.unnamed()));
    }

    static String place() {
        return setting("CONTRACT_TESTS_PLACE", "https://github.com/" + required("CONTRACT_TESTS_REPOSITORY"));
    }

    @Override
    public ScaleSetService service() {
        return service;
    }

    @Override
    public Time time() {
        return time;
    }

    @Override
    public QueuedJobs queueJobs(String label, int howMany, int timeoutMinutes)
            throws IOException, InterruptedException {
        return jobs.start(label, howMany, timeoutMinutes);
    }

    @Override
    public RunnerOnTrial runner(JitRunnerConfig config) {
        return new PretendRunner(config.encodedJitConfig());
    }

    @Override
    public boolean outlivesTheScenario() {
        return true;
    }

    @Override
    public synchronized void note(String scenario, String what, Object value) {
        String text = value instanceof Duration duration ? "%.1f s".formatted(duration.toMillis() / 1000.0)
                : value.toString();
        System.out.println("MEASURED | " + scenario + " | " + what + " | " + text);
        String summary = setting("GITHUB_STEP_SUMMARY", "");
        if (summary.isEmpty()) {
            return;
        }
        try {
            Path file = Path.of(summary);
            String head = Files.exists(file) && Files.size(file) > 0 ? ""
                    : "Measured on " + Instant.now() + "\n\n| Scenario | What | Measured |\n|---|---|---|\n";
            Files.writeString(file, head + "| " + scenario + " | " + what + " | " + text + " |\n",
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new IllegalStateException("The summary cannot be written.", e);
        }
    }

    // Of runs of the suite that were ended hard; what others made has other names.
    private void removeLeftovers() throws IOException, InterruptedException {
        Instant then = Instant.now().minus(AGE_OF_LEFTOVERS);
        jobs.removeRunsStartedBefore(then);
        int group = service.runnerGroupNamed(RunnerGroup.DEFAULT_GROUP_NAME).id();
        for (RunnerScaleSet scaleSet : service.scaleSetsInGroup(group)) {
            if (Names.madeBefore(scaleSet.name(), then)) {
                service.deleteScaleSet(scaleSet.id());
            }
        }
    }

    private static String required(String name) {
        String value = setting(name, "");
        if (value.isEmpty()) {
            throw new IllegalStateException("The environment variable " + name + " is not set.");
        }
        return value;
    }

    private static String setting(String name, String otherwise) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? otherwise : value.strip();
    }
}
