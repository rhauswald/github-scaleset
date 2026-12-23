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
   how many jobs the program could run in all, those running included. GitHub allows **one session per scale set**; a second one is refused
   with 409. Two machines that serve the same label each need a scale set of their own, both carrying that label;
   GitHub then gives a job to one that has room.
4. Each message carries the scale set's **statistics** and the job messages since the last one. Scale on
   `totalAssignedJobs`, not on counting job messages. Start a runner with a **JIT config** for each job assigned, and
   delete the message when done; a message not deleted comes again. Should GitHub offer jobs first (`JobAvailable`),
   acquire them.

The `listener` module does the loop of steps 3 and 4; the program writes the `Scaler`.

## What GitHub does

GitHub documents little of this. What follows was **measured on 2026-12-23** at the scale sets of repositories, mostly
one to five times each:

- A job is assigned at once (`JobAssigned`); `JobAvailable` never came.
- GitHub keeps the capacity of the last poll. **Only a new poll with capacity 0 withdraws an offer.** Cutting off the
  poll or closing the session does not. Of 20 jobs sent around that poll, none was assigned after it began.
- **The capacity counts the jobs that run.** With one running and 1 offered, no second job comes. A program with room
  for one more offers one more than it runs. Offering less than runs ends nothing.
- Of 12 jobs, a scale set offering 10 got 7 and one offering 20 got 5: more room does not win.
- A job assigned that no runner accepts is taken back after 300 seconds, whether it was sent to one or not:
  `JobCompleted` with result `canceled`, and the job is queued again. A scale set that offers 0 by then does not get it
  back. Deleting the scale set, or a runner that never connected, or taking the label off the scale set does not shorten
  this, and the API of the Go client has no call to give a job back.
- The job is assigned again at once, without a delay. **The third assignment is not taken back:** the job stays `queued`
  with that scale set, whose next runner still gets it; no other scale set does. (The Go client's README says "up to 3
  times with incremental delays".)
- A runner that was sent a job cannot be removed (400), even if it never accepted the job. Removing a runner that is
  gone already is accepted.
- A second scale set of the same name in a runner group is refused with 400, not with 409.
- A job whose runner accepted it and fell silent ends as failure after 10 minutes. One whose runner keeps renewing it is
  cancelled 5 minutes after its `timeout-minutes`.
- Cancelling the workflow is told as `JobCompleted` with `canceled` within a second, unless the job runs on a runner
  that does not react: then after 5 minutes.
- A session neither polled nor closed blocks the next one for 60 to 90 seconds. The next one gets the messages not
  deleted. A session still works after 70 minutes; the client renews its token.
- The result a runner reports is final; `abandoned` is told as `failed`.
- `JobStarted` comes 1 to 49 seconds after the runner accepted, the other messages within a second. `queueTime` is
  always empty.

**Assumed**, from the Go client or not at all, and made up accordingly in `MadeUpGitHub`:

- Of several scale sets that match, the one with the most room gets the job. GitHub's rule is not known.
- With more than 50 job messages waiting, the rest comes with the next message. GitHub sent at most 44 at once.

The [contract tests](#contract-tests) check what was measured every week.

## The projects

| Project | What | Depends on |
|---|---|---|
| `code/scale-sets/api` | The contract: `ScaleSetService`, `MessageSession`, GitHub's types as records, `RequestFailedException` and `RateLimitedException`. It names no technology. | the JDK |
| `code/scale-sets/github` | The client over GitHub's HTTP APIs: sign-in and token renewal, the endpoints, the long poll, retries with back-off, rate limits, error classification. Found at run time through `ServiceLoader`. | the contract, Jackson |
| `code/scale-sets/in-memory-stub` | A made-up GitHub in memory for tests of programs: scale sets, one session per scale set, jobs assigned by label and room, runners from JIT configs, injected failures. Opens no port. | the contract |
| `code/scale-sets/contract-tests` | What GitHub does, as scenarios that run against the made-up GitHub in every build and against the real one every week. | all of `scale-sets`, in tests |
| `code/listener` | The loop of a session: poll, hand each message to the `Scaler`, delete it. | the contract |
| `code/architecture-tests` | The rules that keep the projects apart (ArchUnit). | all of them, in tests |
| `deps` | One project per outside library, so every version is written in one place. | |

## Get it

Each tag `v<version>` publishes the projects as packages of this repository on GitHub Packages, except those that
only its own tests need: `architecture-tests`, `scale-sets-contract-tests`, `archunit` and `junit-jupiter`. A program needs the contract, and at run time the client:

```xml
<dependency>
  <groupId>io.github.rhauswald.scaleset.code</groupId>
  <artifactId>scale-sets-api</artifactId>
  <version>0.2.0</version>
</dependency>
<dependency>
  <groupId>io.github.rhauswald.scaleset.code</groupId>
  <artifactId>scale-sets-github</artifactId>
  <version>0.2.0</version>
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
        // Start runners up to the statistics' totalAssignedJobs:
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
`cancelAssignment`, `failNext`. With a `Clock` of the test's own, the 300 seconds without a runner pass as fast as the
test likes; `offerJobsFirst` makes it send `JobAvailable`.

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

## Contract tests

The scenarios of `code/scale-sets/contract-tests` run in every build against `MadeUpGitHub`. The workflow *Contract
tests* runs the same ones against the real GitHub, weekly and on demand, with a pretend runner that speaks the protocol
of `actions/runner` v2.339.1 and runs nothing. Their jobs come from the workflow *Jobs of the contract tests* of this
repository. What they measured is in the summary of the run.

The workflow needs the secret `CONTRACT_TESTS_TOKEN`: a fine-grained token for this repository alone, with
*Administration: read and write*. On a Mac, with a token that may also start workflows:

```
CONTRACT_TESTS_REPOSITORY=rhauswald/github-scaleset CONTRACT_TESTS_TOKEN=… \
    ./mvnw verify -Pagainst-github -pl :scale-sets-contract-tests -am
```

`-Pexplorations` (or the tick box of the workflow) also runs the open questions, which are only written down: about 80
minutes. `CONTRACT_TESTS_PLACE=https://github.com/<organisation>` has the scale sets made there instead; the token then
needs *Self-hosted runners: read and write* of the organisation, and its default runner group has to allow public
repositories.

The logs are public: a scenario notes numbers and fixed words only.

## Licence

MIT, as the Go client it follows: see `LICENSE`, which carries GitHub's copyright notice for the code that follows
the Go client, beside the port's own.
