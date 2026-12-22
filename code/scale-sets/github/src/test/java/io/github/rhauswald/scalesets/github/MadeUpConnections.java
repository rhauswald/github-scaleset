package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.PlaceOfTheRunners;
import io.github.rhauswald.scalesets.api.SettingsOfAConnection;
import io.github.rhauswald.scalesets.api.SignIn;
import io.github.rhauswald.scalesets.api.SystemInfo;

// Connections of the tests to a FakeGitHub, signed in with a made-up personal access token.
final class MadeUpConnections {

    static final String PERSONAL_ACCESS_TOKEN = "made-up-personal-access-token";
    static final SystemInfo SYSTEM_INFO = new SystemInfo("test", "test-version", "test-sha", 1, "subtest");

    private MadeUpConnections() {
    }

    static SettingsOfAConnection settings(String address, SignIn signIn) {
        return new SettingsOfAConnection(PlaceOfTheRunners.at(address), signIn, SYSTEM_INFO);
    }

    static GitHubScaleSetService to(FakeGitHub gitHub, MadeUpClock clock) {
        return to(gitHub, clock, "https://github.com/my-org");
    }

    static GitHubScaleSetService to(FakeGitHub gitHub, MadeUpClock clock, String address) {
        return GitHubScaleSets.connect(settings(address, new SignIn.PersonalAccessToken(PERSONAL_ACCESS_TOKEN)),
                gitHub.http(), RetryPolicy.defaults(), clock, false);
    }
}
