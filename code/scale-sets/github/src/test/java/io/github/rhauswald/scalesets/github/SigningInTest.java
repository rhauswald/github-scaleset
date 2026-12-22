package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.KnownFailure;
import io.github.rhauswald.scalesets.api.RequestFailedException;
import io.github.rhauswald.scalesets.api.SignIn;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Follows TestNewActionsServiceRequest and TestNewClientWithJWTProvider of client_test.go.
class SigningInTest {

    private final MadeUpClock clock = MadeUpClock.atTheStartOfTheTest();
    private final FakeGitHub gitHub = new FakeGitHub(clock).onActions(request -> FakeGitHub.Reply.ok("null"));

    private GitHubScaleSetService connect(String address, SignIn signIn) {
        return GitHubScaleSets.connect(MadeUpConnections.settings(address, signIn), gitHub.http(),
                RetryPolicy.defaults(), clock, false);
    }

    @Test
    void aPersonalAccessTokenGetsARegistrationTokenWhichGetsTheAdminConnection() throws Exception {
        MadeUpConnections.to(gitHub, clock).runnerWithId(7);

        List<FakeGitHub.Recorded> requests = gitHub.requests();
        assertEquals(3, requests.size());
        FakeGitHub.Recorded registration = requests.get(0);
        assertEquals("POST", registration.method());
        assertEquals("https://api.github.com/orgs/my-org/actions/runners/registration-token",
                registration.uri().toString());
        assertEquals("Bearer " + MadeUpConnections.PERSONAL_ACCESS_TOKEN, registration.header("Authorization"));
        assertEquals("application/vnd.github.v3+json", registration.header("Content-Type"));
        assertEquals(UserAgent.of(MadeUpConnections.SYSTEM_INFO).header(), registration.header("User-Agent"));
        FakeGitHub.Recorded admin = requests.get(1);
        assertEquals("POST", admin.method());
        assertEquals("https://api.github.com/actions/runner-registration", admin.uri().toString());
        assertEquals("RemoteAuth " + FakeGitHub.REGISTRATION_TOKEN, admin.header("Authorization"));
        assertEquals("application/json", admin.header("Content-Type"));
        assertEquals("{\"url\":\"https://github.com/my-org\",\"runner_event\":\"register\"}\n", admin.body());
        FakeGitHub.Recorded actions = requests.get(2);
        assertEquals("https://pipelines.actions.example/tenant/123/_apis/distributedtask/pools/0/agents/7"
                + "?api-version=6.0-preview", actions.uri().toString());
        assertEquals("Bearer " + gitHub.lastAdminToken(), actions.header("Authorization"));
        assertEquals("application/json", actions.header("Content-Type"));
        assertEquals(UserAgent.of(MadeUpConnections.SYSTEM_INFO).header(), actions.header("User-Agent"));
    }

    @Test
    void aGitHubAppGetsAnInstallationAccessTokenWithItsJwtFirst() throws Exception {
        SignIn app = new SignIn.GitHubAppSigningElsewhere(42, () -> "made-up-app-jwt");
        GitHubScaleSetService service = connect("https://github.com/my-org/my-repo", app);

        service.runnerWithId(7);

        FakeGitHub.Recorded installation = gitHub.requests().get(0);
        assertEquals("POST", installation.method());
        assertEquals("https://api.github.com/app/installations/42/access_tokens", installation.uri().toString());
        assertEquals("Bearer made-up-app-jwt", installation.header("Authorization"));
        assertEquals("application/vnd.github+json", installation.header("Content-Type"));
        FakeGitHub.Recorded registration = gitHub.requests().get(1);
        assertEquals("https://api.github.com/repos/my-org/my-repo/actions/runners/registration-token",
                registration.uri().toString());
        assertEquals("Bearer " + FakeGitHub.INSTALLATION_TOKEN, registration.header("Authorization"));
        assertEquals(4, gitHub.requests().size());
    }

    @Test
    void aGitHubAppWithAPemKeySignsItsJwtAndUsesTheInstallationTokenForTheRegistrationToken() throws Exception {
        SignIn app = new SignIn.GitHubApp("Iv1.made-up-client", 42, MadeUpRsaKeys.pkcs1Pem());
        GitHubScaleSetService service = connect("https://github.com/my-org", app);

        service.runnerWithId(7);

        FakeGitHub.Recorded installation = gitHub.requests().get(0);
        assertEquals("POST", installation.method());
        assertEquals("https://api.github.com/app/installations/42/access_tokens", installation.uri().toString());
        assertEquals("application/vnd.github+json", installation.header("Content-Type"));
        assertEquals("", installation.header("Accept"));
        assertEquals(UserAgent.of(MadeUpConnections.SYSTEM_INFO).header(), installation.header("User-Agent"));
        String authorization = installation.header("Authorization");
        assertTrue(authorization.startsWith("Bearer "), authorization);
        AppJwtOnTrial jwt = AppJwtOnTrial.checkedWith(MadeUpRsaKeys.KEYS.getPublic(),
                authorization.substring("Bearer ".length()));
        assertEquals("RS256", jwt.header().path("alg").asString());
        assertEquals("Iv1.made-up-client", jwt.claims().path("iss").asString());
        long aMinuteAgo = clock.instant().minusSeconds(60).getEpochSecond();
        assertEquals(aMinuteAgo, jwt.claims().path("iat").longValue());
        assertEquals(aMinuteAgo + 9 * 60, jwt.claims().path("exp").longValue());
        FakeGitHub.Recorded registration = gitHub.requests().get(1);
        assertEquals("POST", registration.method());
        assertEquals("https://api.github.com/orgs/my-org/actions/runners/registration-token",
                registration.uri().toString());
        assertEquals("Bearer " + FakeGitHub.INSTALLATION_TOKEN, registration.header("Authorization"));
        assertEquals("application/vnd.github.v3+json", registration.header("Content-Type"));
        assertEquals("RemoteAuth " + FakeGitHub.REGISTRATION_TOKEN, gitHub.requests().get(2).header("Authorization"));
        assertEquals(4, gitHub.requests().size());
    }

    @Test
    void aGitHubAppKeyThatCannotBeReadIsRefusedWhenConnecting() {
        SignIn app = new SignIn.GitHubApp("Iv1.made-up-client", 42, "-----BEGIN RSA PRIVATE KEY-----\nno key\n"
                + "-----END RSA PRIVATE KEY-----\n");

        assertThrows(IllegalArgumentException.class, () -> connect("https://github.com/my-org", app));
        assertTrue(gitHub.requests().isEmpty());
    }

    @Test
    void aFailingAppJwtFailsTheRequest() {
        SignIn app = new SignIn.GitHubAppSigningElsewhere(42, () -> {
            throw new IOException("The key store is locked.");
        });
        GitHubScaleSetService service = connect("https://github.com/my-org", app);

        IOException failure = assertThrows(IOException.class, () -> service.runnerWithId(7));

        assertEquals("The key store is locked.", failure.getMessage());
        assertTrue(gitHub.requests().isEmpty());
    }

    @Test
    void anInstallationTokenThatIsNotCreatedFailsTheSignIn() {
        gitHub.onInstallationToken(request -> FakeGitHub.Reply.of(401, "{\"message\":\"Bad credentials\"}"));
        SignIn app = new SignIn.GitHubAppSigningElsewhere(42, () -> "made-up-app-jwt");
        GitHubScaleSetService service = connect("https://github.com/my-org", app);

        RequestFailedException failure = assertThrows(RequestFailedException.class, () -> service.runnerWithId(7));

        assertTrue(failure.is(KnownFailure.UNAUTHORIZED));
        assertEquals(1, gitHub.requests().size());
    }

    @Test
    void gitHubEnterpriseServerIsAskedUnderApiV3() throws Exception {
        MadeUpConnections.to(gitHub, clock, "https://ghes.example/my-org").runnerWithId(7);

        assertEquals("https://ghes.example/api/v3/orgs/my-org/actions/runners/registration-token",
                gitHub.requests().get(0).uri().toString());
        assertEquals("https://ghes.example/api/v3/actions/runner-registration",
                gitHub.requests().get(1).uri().toString());
        assertEquals("{\"url\":\"https://ghes.example/my-org\",\"runner_event\":\"register\"}\n",
                gitHub.requests().get(1).body());
    }

    @Test
    void forcingGhesSendsEvenGheComToApiV3() throws Exception {
        GitHubScaleSets.connect(MadeUpConnections.settings("https://test.ghe.com/my-org",
                        new SignIn.PersonalAccessToken("made-up-pat")), gitHub.http(), RetryPolicy.defaults(), clock,
                        true)
                .runnerWithId(7);

        assertEquals("https://test.ghe.com/api/v3/orgs/my-org/actions/runners/registration-token",
                gitHub.requests().get(0).uri().toString());
    }

    @Test
    void aRegistrationTokenThatIsNotCreatedFailsWithGitHubsAnswer() {
        gitHub.onRegistrationToken(request -> FakeGitHub.Reply.of(200, "{\"token\":\"t\"}"));

        RequestFailedException failure = assertThrows(RequestFailedException.class,
                () -> MadeUpConnections.to(gitHub, clock).runnerWithId(7));

        assertEquals(200, failure.response().orElseThrow().status());
        assertEquals(1, gitHub.requests().size());
    }

    @Test
    void aRegistrationAnswerWithoutTokenFails() {
        for (String body : new String[] {"{}", "null", "{\"token\":\"\"}", "{\"token\":\"t\"} {}", ""}) {
            gitHub.onRegistrationToken(request -> FakeGitHub.Reply.of(201, body));

            assertThrows(RequestFailedException.class, () -> MadeUpConnections.to(gitHub, clock).runnerWithId(7),
                    body);
        }
    }

    @Test
    void anAdminConnectionWithoutAddressOrUsableTokenFails() {
        for (String body : new String[] {"{\"token\":\"" + gitHub.newAdminToken() + "\"}",
                "{\"url\":\"https://x.example/\"}", "{\"url\":\"https://x.example/\",\"token\":\"no-jwt\"}", "null",
                "{\"url\":1,\"token\":\"t\"}"}) {
            gitHub.onAdminConnection(request -> FakeGitHub.Reply.ok(body));

            assertThrows(RequestFailedException.class, () -> MadeUpConnections.to(gitHub, clock).runnerWithId(7),
                    body);
        }
    }

    @Test
    void anAdminConnectionRefusedFailsWithItsStatus() {
        gitHub.onAdminConnection(request -> FakeGitHub.Reply.of(403, "{\"message\":\"test\"}"));

        RequestFailedException failure = assertThrows(RequestFailedException.class,
                () -> MadeUpConnections.to(gitHub, clock).runnerWithId(7));

        assertEquals(Optional.of(403), failure.response().map(response -> response.status()));
        assertFalse(failure.getMessage().contains(FakeGitHub.REGISTRATION_TOKEN));
    }
}
