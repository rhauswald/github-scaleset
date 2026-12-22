# github-scaleset

A Java client for GitHub Actions **runner scale sets**, ported from GitHub's Go client
[actions/scaleset](https://github.com/actions/scaleset) (MIT, public preview), commit `f7a32d4` of 2026-12-16.

With it a program can run its own self-hosted runners the way Actions Runner Controller does, without Kubernetes:
create a scale set, keep a message session that says how many jobs wait for it, hand out one-job runner configs
(JIT configs), and start a fresh runner per job wherever it likes: a process, a container, a VM.

The scale set API is a preview at GitHub. When GitHub changes it, this port follows the Go client.

## How it works

1. The program signs in with a personal access token or a GitHub App. The client exchanges that for a runner
   registration token, and that for the address and an admin token of GitHub's Actions service. It renews the admin
   token before it ends.
2. It creates a **scale set** in a runner group. Its name is a label workflows ask for (`runs-on: my-scale-set`); it
   can carry more labels.
3. It opens a **message session** on the scale set and polls: each poll waits up to about 50 seconds and tells GitHub
   how many runners the program could start now. GitHub allows **one session per scale set**; a second one is refused
   with 409. Two machines that serve the same label each need a scale set of their own, both carrying that label;
   GitHub then gives a job to whichever has room.
4. Each message carries the scale set's **statistics** and the job messages since the last one. Scale on
   `totalAssignedJobs`, not on counting job messages. Acquire the jobs offered (`JobAvailable`), start a runner with a
   **JIT config** for each, and delete the message when done; a message not deleted comes again.

The `listener` module does the loop of steps 3 and 4; the program writes the `Scaler`.

## The projects

| Project | What | Depends on |
|---|---|---|
| `code/scale-sets/api` | The contract: `ScaleSetService`, `MessageSession`, GitHub's types as records, `RequestFailedException` and `RateLimitedException`. It names no technology. | the JDK |
| `code/scale-sets/github` | The client over GitHub's HTTP APIs: sign-in and token renewal, the endpoints, the long poll, retries with back-off, rate limits, error classification. Found at run time through `ServiceLoader`. | the contract, Jackson |
| `code/scale-sets/in-memory-stub` | A made-up GitHub in memory for tests of programs: scale sets, one session per scale set, jobs offered by label and room, runners from JIT configs, injected failures. Opens no port. | the contract |
| `code/listener` | The loop of a session: poll, hand each message to the `Scaler`, delete it. | the contract |
| `code/architecture-tests` | The rules that keep the projects apart (ArchUnit). | all of them, in tests |
| `deps` | One project per outside library, so every version is written in one place. | |

## Get it

Each tag `v<version>` publishes the projects as packages of this repository on GitHub Packages, except those that
only its own tests need: `architecture-tests`, `archunit` and `junit-jupiter`. A program needs the contract, and at run time the client:

```xml
<dependency>
  <groupId>io.github.rhauswald.scaleset.code</groupId>
  <artifactId>scale-sets-api</artifactId>
  <version>0.1.0</version>
</dependency>
<dependency>
  <groupId>io.github.rhauswald.scaleset.code</groupId>
  <artifactId>scale-sets-github</artifactId>
  <version>0.1.0</version>
  <scope>runtime</scope>
</dependency>
```

and `scale-sets-in-memory-stub` for its tests, `listener` if it wants the loop. GitHub Packages asks for a token even
for the packages of a public repository: a token with `read:packages`, in `settings.xml` under the server id of this
repository:

```xml
<repository>
  <id>github-scaleset</id>
  <url>https://maven.pkg.github.com/rhauswald/github-scaleset</url>
</repository>
```

## Use

```java
ScaleSetService github = ConnectionsToScaleSets.theInstalledOne().connect(new SettingsOfAConnection(
        PlaceOfTheRunners.at("https://github.com/my-org"),
        new SignIn.PersonalAccessToken(token),
        SystemInfo.unnamed()));

RunnerGroup group = github.runnerGroupNamed(RunnerGroup.DEFAULT_GROUP_NAME);
RunnerScaleSet scaleSet = github.createScaleSet(
        ScaleSetToWrite.named("mini-1-large", group.id(), List.of(Label.named("mini-1-large"), Label.named("large"))));

try (MessageSession session = github.openMessageSession(scaleSet.id(), "mini-1")) {
    new Listener(session, new SettingsOfAListener(scaleSet.id(), 2)).run(message -> {
        // Acquire what is offered, then start runners up to the statistics' totalAssignedJobs:
        // github.generateJitRunnerConfig(scaleSet.id(), new JitRunnerSetting(name, "_work")).encodedJitConfig()
        // goes to the runner as ./run.sh --jitconfig <config>.
    });
} finally {
    github.deleteScaleSet(scaleSet.id());
}
```

A program that needs its own `HttpClient` (proxy, certificate authorities, client certificates) or another retry
policy uses `GitHubScaleSets.connect(settings, httpClient, retryPolicy, clock)` directly, and can give one call a
policy of its own with `withRetryPolicy(...)`. A GitHub App signs in with `SignIn.GitHubApp` (client ID,
installation ID, the PEM key GitHub gave); a key that stays in a key store or HSM signs through
`AppJwtsSignedElsewhere`.

Tests of a program use `MadeUpGitHub` instead of GitHub: `queueJob`, `runnerConnects`, `jobFinishes`,
`cancelAssignment`, `failNext`.

None of the records, exceptions or log lines shows a token, a key, a JIT config or the body of a successful answer.

## From Go to Java

| Go | Java |
|---|---|
| `Client`, `NewClientWith…` | `ScaleSetService` from `ConnectionsToScaleSets` or `GitHubScaleSets.connect` |
| `MessageSessionClient` | `MessageSession` (`nextMessage`, `deleteMessage`, `acquireJobs`, `close`) |
| `GetMessage` returning `nil, nil` | `Optional.empty()` |
| `ctx` cancellation | interrupting the thread |
| `RetryConfig`, `WithRetry`, `WithRequestRetry` | `RetryPolicy`, `GitHubScaleSets.connect(…)`, `withRetryPolicy(…)` |
| `MaxElapsed` | `RetryPolicy.longestTimeInAll` |
| `errors.Is(err, NotFoundError)` | `RequestFailedException.is(KnownFailure.NOT_FOUND)` |
| `*RateLimitError` | `RateLimitedException` |
| `JWTProvider`, `SignerJWTProvider`, `JWTProviderFunc` | `SignIn.AppJwts` (any lambda), `AppJwtsSignedElsewhere` |
| `listener.Listener`, `listener.Scaler` | `Listener`, `Scaler` |

Not ported: `NewHTTPClient` and `DebugInfo` (the JDK's `HttpClient` builder covers proxies and certificates) and the
logger option (the client logs through `System.Logger`). The example programs of the Go repository are not ported.

## Build

```
./mvnw verify
```

Java 25; the wrapper brings Maven. The tests open no port and reach no network.

## Licence

MIT, as the Go client it follows: see `LICENSE`, which carries GitHub's copyright notice for the code that follows
the Go client, beside the port's own.
