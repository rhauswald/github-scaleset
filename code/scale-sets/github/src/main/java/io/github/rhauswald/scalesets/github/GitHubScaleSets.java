package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.ConnectionsToScaleSets;
import io.github.rhauswald.scalesets.api.ScaleSetService;
import io.github.rhauswald.scalesets.api.SettingsOfAConnection;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

// Connections over GitHub's HTTP APIs, found at run time through ConnectionsToScaleSets. A program that brings its own
// HttpClient (proxy, CA, client certificate) or retry policy calls the static connect. Follows newClient of client.go.
public final class GitHubScaleSets implements ConnectionsToScaleSets {

    // Read once: with it set, every host is GitHub Enterprise Server, ghe.com included.
    private static final boolean FORCE_GHES = System.getenv().containsKey("GITHUB_ACTIONS_FORCE_GHES");

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(30);
    // The longest an attempt through the HttpClient built here may take, reading the answer included: the Go client's
    // DefaultTimeout. The long poll of a message session has its own, shorter window.
    static final Duration ATTEMPT_TIMEOUT = Duration.ofMinutes(5);

    @Override
    public ScaleSetService connect(SettingsOfAConnection settings) {
        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        return connect(settings, http, RetryPolicy.defaults(), Clock.systemUTC(), FORCE_GHES,
                Optional.of(ATTEMPT_TIMEOUT));
    }

    // Checks the settings without asking GitHub: the first request signs in. Fails with IllegalArgumentException when
    // a GitHub App's key cannot be read. The JDK's HttpClient has no limit for a request; a program that wants one sets
    // it in the policy's longest time in all.
    public static GitHubScaleSetService connect(SettingsOfAConnection settings, HttpClient http, RetryPolicy policy,
                                                Clock clock) {
        return connect(settings, http, policy, clock, FORCE_GHES, Optional.empty());
    }

    static GitHubScaleSetService connect(SettingsOfAConnection settings, HttpClient http, RetryPolicy policy,
                                         Clock clock, boolean forceGhes) {
        return connect(settings, http, policy, clock, forceGhes, Optional.empty());
    }

    static GitHubScaleSetService connect(SettingsOfAConnection settings, HttpClient http, RetryPolicy policy,
                                         Clock clock, boolean forceGhes, Optional<Duration> eachAttemptWithin) {
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(http, "http");
        Objects.requireNonNull(policy, "policy");
        Objects.requireNonNull(clock, "clock");
        GitHubApiAddresses addresses = new GitHubApiAddresses(settings.place(), forceGhes);
        AdminConnections connections = new AdminConnections(addresses,
                GitHubCredentials.from(settings.signIn(), clock));
        ActionsService service = new ActionsService(new Exchanges(http, policy, clock, Pause.SLEEPING,
                eachAttemptWithin),
                new RenewedAdminToken(connections, clock), new AtomicReference<>(UserAgent.of(settings.systemInfo())));
        return new GitHubScaleSetService(service);
    }
}
