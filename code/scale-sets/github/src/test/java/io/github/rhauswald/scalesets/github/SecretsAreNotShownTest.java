package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.RequestFailedException;
import io.github.rhauswald.scalesets.api.RunnerScaleSetSession;
import io.github.rhauswald.scalesets.api.SignIn;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Tokens, JIT configs and the bodies of successful answers stay out of toString and of failure messages.
class SecretsAreNotShownTest {

    private final MadeUpClock clock = MadeUpClock.atTheStartOfTheTest();
    private final FakeGitHub gitHub = new FakeGitHub(clock);

    private static void assertShowsNone(String text, List<String> secrets) {
        secrets.forEach(secret -> assertFalse(text.contains(secret), secret + " is shown in: " + text));
    }

    @Test
    void credentialsAndTokensDoNotShowTheirSecret() {
        assertShowsNone(new GitHubCredentials.PersonalAccessToken("made-up-pat").toString(), List.of("made-up-pat"));
        assertShowsNone(new AdminToken("made-up-admin-token", "https://x.example/", Instant.EPOCH).toString(),
                List.of("made-up-admin-token"));
    }

    @Test
    void aSessionShowsNeitherItsTokenNorTheQueryOfItsQueue() {
        String shown = new RunnerScaleSetSession(UUID.randomUUID(), "owner", Optional.empty(),
                "https://queue.example/messages?sessionToken=made-up-query-token", "made-up-queue-token",
                Optional.empty()).toString();

        assertShowsNone(shown, List.of("made-up-query-token", "made-up-queue-token"));
        assertTrue(shown.contains("messageQueueUrl=https://queue.example/messages,"), shown);
    }

    @Test
    void aFailedSignInShowsNoToken() {
        gitHub.onAdminConnection(request -> FakeGitHub.Reply.of(401, "{\"message\":\"Bad credentials\"}"));

        RequestFailedException failure = assertThrows(RequestFailedException.class,
                () -> MadeUpConnections.to(gitHub, clock).runnerWithId(1));

        assertShowsNone(failure.getMessage(), List.of(MadeUpConnections.PERSONAL_ACCESS_TOKEN,
                FakeGitHub.REGISTRATION_TOKEN));
    }

    @Test
    void anUnreadableAnswerIsNotQuoted() {
        String token = "made-up-installation-token-in-a-broken-answer";
        gitHub.onInstallationToken(request -> FakeGitHub.Reply.of(201, "{\"token\":" + token + "}"));
        GitHubScaleSetService service = GitHubScaleSets.connect(MadeUpConnections.settings(
                        "https://github.com/my-org", new SignIn.GitHubAppSigningElsewhere(1, () -> "made-up-jwt")),
                gitHub.http(), RetryPolicy.defaults(), clock, false);

        RequestFailedException failure = assertThrows(RequestFailedException.class, () -> service.runnerWithId(1));

        assertShowsNone(failure.getMessage(), List.of(token, "made-up-jwt"));
        assertShowsNone(String.valueOf(failure.getCause()), List.of(token));
    }

    @Test
    void anAdminConnectionThatIsNoJwtIsNotQuoted() {
        gitHub.onAdminConnection(request -> FakeGitHub.Reply.ok(
                "{\"url\":\"https://x.example/\",\"token\":\"made-up-token-that-is-no-jwt\"}"));

        RequestFailedException failure = assertThrows(RequestFailedException.class,
                () -> MadeUpConnections.to(gitHub, clock).runnerWithId(1));

        assertShowsNone(failure.getMessage(), List.of("made-up-token-that-is-no-jwt"));
        assertEquals(200, failure.response().orElseThrow().status());
        assertEquals(0, failure.response().orElseThrow().body().length);
    }

    @Test
    void aSuccessfulAnswerThatCannotBeUsedKeepsNoBody() {
        gitHub.onRegistrationToken(request -> FakeGitHub.Reply.of(200, "{\"token\":\"made-up-token-of-a-200\"}"));

        RequestFailedException failure = assertThrows(RequestFailedException.class,
                () -> MadeUpConnections.to(gitHub, clock).runnerWithId(1));

        assertShowsNone(new String(failure.response().orElseThrow().body(), StandardCharsets.UTF_8),
                List.of("made-up-token-of-a-200"));
    }

    @Test
    void theRetryHooksSeeNeitherTheRequestsTokenNorASuccessfulBodyNorTheQuery() throws Exception {
        List<Attempt> seen = new CopyOnWriteArrayList<>();
        gitHub.onActions(request -> FakeGitHub.Reply.ok("{\"id\":1,\"name\":\"made-up-runner\"}"));
        GitHubScaleSetService service = MadeUpConnections.to(gitHub, clock).withRetryPolicy(policy ->
                policy.withWhetherToRetry(attempt -> {
                    seen.add(attempt);
                    return false;
                }));

        service.runnerWithId(1);

        assertEquals(3, seen.size());
        for (Attempt attempt : seen) {
            assertEquals(0, attempt.body().length, attempt.toString());
            assertNull(attempt.address().getRawQuery(), attempt.toString());
            assertShowsNone(attempt.toString(), List.of(MadeUpConnections.PERSONAL_ACCESS_TOKEN,
                    FakeGitHub.REGISTRATION_TOKEN, gitHub.lastAdminToken()));
        }
        assertEquals("https://pipelines.actions.example/tenant/123/_apis/distributedtask/pools/0/agents/1",
                seen.get(2).address().toString());
        assertEquals("GET", seen.get(2).method());
    }
}
