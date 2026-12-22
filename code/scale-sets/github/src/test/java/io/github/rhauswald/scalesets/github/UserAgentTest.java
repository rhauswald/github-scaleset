package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.SystemInfo;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

// Follows TestUserAgent of common_client_test.go and "populates header" of client_test.go.
class UserAgentTest {

    private static final SystemInfo CONTROLLER = new SystemInfo("actions-runner-controller", "0.1.0",
            "1234567890abcdef", 10, "test");

    @Test
    void theUserAgentIsTheSystemInfoWithTheBuildAsJson() {
        assertEquals("{\"system\":\"actions-runner-controller\",\"version\":\"0.1.0\",\"commit_sha\":"
                + "\"1234567890abcdef\",\"scale_set_id\":10,\"subsystem\":\"test\",\"build_version\":\""
                + UserAgent.BUILD_VERSION + "\",\"build_commit_sha\":\"unknown\",\"kind\":\"scaleset\"}",
                UserAgent.of(CONTROLLER).header());
    }

    @Test
    void changedSystemInfoIsSentFromTheNextRequestOn() throws Exception {
        MadeUpClock clock = MadeUpClock.atTheStartOfTheTest();
        FakeGitHub gitHub = new FakeGitHub(clock).onActions(request -> FakeGitHub.Reply.ok("null"));
        GitHubScaleSetService service = MadeUpConnections.to(gitHub, clock);
        GitHubScaleSetService view = service.withRetryPolicy(policy -> policy);

        service.runnerWithId(1);
        service.changeSystemInfo(CONTROLLER);
        view.runnerWithId(2);

        assertEquals(UserAgent.of(MadeUpConnections.SYSTEM_INFO).header(),
                gitHub.actionsRequests().get(0).header("User-Agent"));
        assertEquals(UserAgent.of(CONTROLLER).header(), gitHub.actionsRequests().get(1).header("User-Agent"));
        assertEquals(CONTROLLER, view.systemInfo());
    }
}
