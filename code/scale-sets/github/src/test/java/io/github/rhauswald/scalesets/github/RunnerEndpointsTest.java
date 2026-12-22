package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.JitRunnerConfig;
import io.github.rhauswald.scalesets.api.JitRunnerSetting;
import io.github.rhauswald.scalesets.api.KnownFailure;
import io.github.rhauswald.scalesets.api.RequestFailedException;
import io.github.rhauswald.scalesets.api.RunnerReference;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Follows TestGetRunner, TestGetRunnerByName, TestDeleteRunner and TestGenerateJitRunnerConfig of client_test.go.
class RunnerEndpointsTest {

    private static final String RUNNERS = "/tenant/123/_apis/distributedtask/pools/0/agents";
    private static final String RUNNER = "{\"id\":1,\"name\":\"self-hosted-ubuntu\",\"runnerScaleSetId\":10}";

    private final MadeUpClock clock = MadeUpClock.atTheStartOfTheTest();
    private final FakeGitHub gitHub = new FakeGitHub(clock);
    private final GitHubScaleSetService service = MadeUpConnections.to(gitHub, clock);

    private FakeGitHub.Recorded theRequest() {
        assertEquals(1, gitHub.actionsRequests().size());
        return gitHub.actionsRequests().getFirst();
    }

    @Test
    void aRunnerIsAskedForById() throws Exception {
        gitHub.onActions(request -> FakeGitHub.Reply.ok(RUNNER));

        Optional<RunnerReference> runner = service.runnerWithId(1);

        assertEquals(Optional.of(new RunnerReference(1, "self-hosted-ubuntu", 10)), runner);
        assertEquals("GET", theRequest().method());
        assertEquals(RUNNERS + "/1", theRequest().path());
    }

    @Test
    void aRunnerAnsweredAsNullIsNone() throws Exception {
        gitHub.onActions(request -> FakeGitHub.Reply.ok("null"));

        assertEquals(Optional.empty(), service.runnerWithId(1));
    }

    @Test
    void aRunnerIsAskedForByName() throws Exception {
        gitHub.onActions(request -> FakeGitHub.Reply.ok("{\"count\":1,\"value\":[" + RUNNER + "]}"));

        Optional<RunnerReference> runner = service.runnerNamed("self-hosted-ubuntu");

        assertEquals(Optional.of(1L), runner.map(RunnerReference::id));
        assertEquals(RUNNERS, theRequest().path());
        assertEquals("agentName=self-hosted-ubuntu&api-version=6.0-preview", theRequest().uri().getRawQuery());
    }

    @Test
    void noRunnerOfThatNameIsNone() throws Exception {
        gitHub.onActions(request -> FakeGitHub.Reply.ok("{\"count\":0,\"value\":[]}"));

        assertEquals(Optional.empty(), service.runnerNamed("self-hosted-ubuntu"));
    }

    @Test
    void aNullListOrMoreThanOneRunnerOfThatNameFails() {
        for (String body : new String[] {"null", "{\"count\":2,\"value\":[" + RUNNER + "," + RUNNER + "]}",
                "{\"count\":1,\"value\":[]}"}) {
            gitHub.onActions(request -> FakeGitHub.Reply.ok(body));

            assertThrows(RequestFailedException.class, () -> service.runnerNamed("self-hosted-ubuntu"), body);
        }
    }

    @Test
    void aRunnerIsRemovedWithNoContent() throws Exception {
        gitHub.onActions(request -> FakeGitHub.Reply.status(204));

        service.removeRunner(1);

        assertEquals("DELETE", theRequest().method());
        assertEquals(RUNNERS + "/1", theRequest().path());
    }

    @Test
    void aRemovalAnsweredOtherwiseFails() {
        gitHub.onActions(request -> FakeGitHub.Reply.status(404));

        RequestFailedException failure = assertThrows(RequestFailedException.class, () -> service.removeRunner(1));

        assertTrue(failure.is(KnownFailure.NOT_FOUND));
    }

    @Test
    void aJitConfigIsGeneratedForTheRunnerSetting() throws Exception {
        gitHub.onActions(request -> FakeGitHub.Reply.ok("{\"runner\":" + RUNNER
                + ",\"encodedJITConfig\":\"made-up-jit-config\"}"));

        JitRunnerConfig config = service.generateJitRunnerConfig(1, new JitRunnerSetting("runner-1", "_work"));

        assertEquals(new JitRunnerConfig(Optional.of(new RunnerReference(1, "self-hosted-ubuntu", 10)),
                "made-up-jit-config"), config);
        assertFalse(config.toString().contains("made-up-jit-config"));
        assertEquals("POST", theRequest().method());
        assertEquals("/tenant/123/_apis/runtime/runnerscalesets/1/generatejitconfig", theRequest().path());
        assertEquals("{\"name\":\"runner-1\",\"workFolder\":\"_work\"}", theRequest().body());
    }

    @Test
    void aJitConfigAnsweredAsNullFailsWithoutShowingTheAnswer() {
        gitHub.onActions(request -> FakeGitHub.Reply.ok("null"));
        assertThrows(RequestFailedException.class, () -> service.generateJitRunnerConfig(1,
                new JitRunnerSetting("runner-1", "_work")));

        gitHub.onActions(request -> FakeGitHub.Reply.ok("{\"encodedJITConfig\":\"made-up-jit-config\"} trailing"));
        RequestFailedException failure = assertThrows(RequestFailedException.class,
                () -> service.generateJitRunnerConfig(1, new JitRunnerSetting("runner-1", "_work")));
        assertFalse(failure.getMessage().contains("made-up-jit-config"));
        assertFalse(failure.getMessage().contains("trailing"));
    }

    @Test
    void aJitConfigAnsweredWithAnotherStatusFails() {
        gitHub.onActions(request -> FakeGitHub.Reply.status(503));

        assertThrows(RequestFailedException.class, () -> service.generateJitRunnerConfig(1,
                new JitRunnerSetting("runner-1", "_work")));
    }
}
