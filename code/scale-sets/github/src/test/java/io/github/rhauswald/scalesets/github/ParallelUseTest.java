package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.JitRunnerSetting;
import io.github.rhauswald.scalesets.api.MessageSession;
import io.github.rhauswald.scalesets.api.SystemInfo;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

// Follows client_benchmark_test.go: the service and a session used from many threads at once.
class ParallelUseTest {

    private static final Duration LONGEST_WAIT = Duration.ofSeconds(20);

    @Test
    void manyThreadsShareOneServiceAndOneSession() throws Exception {
        MadeUpClock clock = MadeUpClock.atTheStartOfTheTest();
        FakeGitHub gitHub = new FakeGitHub(clock).onActions(request -> {
            String path = request.path();
            if (path.endsWith("/sessions")) {
                return FakeGitHub.Reply.ok(MessageSessionTest.session("queue-token", ""));
            }
            if (path.endsWith("/generatejitconfig")) {
                return FakeGitHub.Reply.ok("{\"encodedJITConfig\":\"made-up\"}");
            }
            if (path.endsWith("/acquirejobs")) {
                return FakeGitHub.Reply.ok("{\"count\":1,\"value\":[1]}");
            }
            return path.startsWith("/queue") ? FakeGitHub.Reply.status(202) : FakeGitHub.Reply.ok(
                    "{\"count\":1,\"value\":[{\"id\":1,\"name\":\"r\"}]}");
        });
        GitHubScaleSetService service = MadeUpConnections.to(gitHub, clock);
        MessageSession session = service.openMessageSession(1, "owner");
        int rounds = 50;

        List<Future<?>> calls = new ArrayList<>();
        try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int round = 0; round < rounds; round++) {
                int scaleSetId = round;
                calls.add(threads.submit(() -> service.runnerNamed("r")));
                calls.add(threads.submit(() -> service.generateJitRunnerConfig(scaleSetId,
                        new JitRunnerSetting("r" + scaleSetId, "_work"))));
                calls.add(threads.submit(() -> session.nextMessage(scaleSetId, 1)));
                calls.add(threads.submit(() -> session.acquireJobs(List.of(1L))));
                calls.add(threads.submit(() -> {
                    service.changeSystemInfo(new SystemInfo("s", "v", "c", scaleSetId, "sub"));
                    return service.systemInfo();
                }));
            }
            for (Future<?> call : calls) {
                call.get(LONGEST_WAIT.toSeconds(), TimeUnit.SECONDS);
            }
        }

        assertEquals(1, gitHub.signIns());
        assertEquals(1 + 4 * rounds, gitHub.actionsRequests().size());
    }
}
