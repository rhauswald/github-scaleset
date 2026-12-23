package io.github.rhauswald.scalesets.contracttests;

import io.github.rhauswald.scalesets.api.JitRunnerConfig;
import io.github.rhauswald.scalesets.api.ScaleSetService;

import java.io.IOException;

// The GitHub a scenario runs against: the real one, or the made-up one that has to behave the same.
interface GitHubOnTrial {

    ScaleSetService service();

    Time time();

    // Starts a workflow run of this many jobs, each asking for the label. The jobs may be queued a little later.
    QueuedJobs queueJobs(String label, int howMany, int timeoutMinutes) throws IOException, InterruptedException;

    RunnerOnTrial runner(JitRunnerConfig config);

    // Whether what a scenario made stays there until it is taken away.
    boolean outlivesTheScenario();

    // Writes down a number or a fixed word, never a name, an address or a message: the logs are public.
    void note(String scenario, String what, Object value);

    static GitHubOnTrial forAScenario() throws IOException, InterruptedException {
        String against = System.getProperty("contract.tests.against", "made-up-github");
        return switch (against) {
            case "github" -> RealGitHub.connected();
            case "made-up-github" -> new MadeUpGitHubOnTrial();
            default -> throw new IllegalStateException("There is no GitHub called " + against + ".");
        };
    }
}
