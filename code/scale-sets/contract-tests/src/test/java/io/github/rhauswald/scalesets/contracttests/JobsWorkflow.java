package io.github.rhauswald.scalesets.contracttests;

import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;

// Starts .github/workflows/contract-test-jobs.yml of the repository, whose jobs do nothing, and follows its runs over
// GitHub's REST API.
final class JobsWorkflow {

    private static final String FILE = "contract-test-jobs.yml";
    private static final Duration BETWEEN_LOOKS = Duration.ofSeconds(10);
    // GitHub asks for a second between requests that change something.
    private static final Duration BETWEEN_CHANGES = Duration.ofSeconds(1);
    private static final int MOST_ATTEMPTS = 5;

    private final String repository;
    private final String ref;
    private final String token;

    JobsWorkflow(String repository, String ref, String token) {
        this.repository = repository;
        this.ref = ref;
        this.token = token;
    }

    QueuedJobs start(String label, int howMany, int timeoutMinutes) throws IOException, InterruptedException {
        Http.Answer answer = change("POST", "actions/workflows/" + FILE + "/dispatches", Optional.of(Map.of(
                "ref", ref,
                "inputs", Map.of(
                        "name", Names.unique("jobs"),
                        "label", label,
                        "numbers", Json.write(IntStream.rangeClosed(1, howMany).boxed().toList()),
                        "timeout-minutes", Integer.toString(timeoutMinutes)),
                "return_run_details", true)));
        long id = Json.field(Json.read(Http.expecting(answer, "Starting the jobs", 200).body()), "workflow_run_id")
                .asLong();
        return new QueuedJobs() {
            @Override
            public List<JobOnThePage> onThePage() throws IOException, InterruptedException {
                return jobsOf(id);
            }

            @Override
            public void cancel() throws IOException, InterruptedException {
                Http.expecting(change("POST", "actions/runs/" + id + "/cancel", Optional.empty()),
                        "Cancelling the jobs", 202);
            }

            @Override
            public void remove() throws IOException, InterruptedException {
                JobsWorkflow.this.remove(id);
            }
        };
    }

    // Runs an earlier run of the suite left behind, told by their names.
    void removeRunsStartedBefore(Instant then) throws IOException, InterruptedException {
        for (JsonNode run : Json.field(get("actions/workflows/" + FILE + "/runs?per_page=100"), "workflow_runs")) {
            if (Names.madeBefore(Json.text(run, "display_title"), then)) {
                remove(Json.field(run, "id").asLong());
            }
        }
    }

    private List<QueuedJobs.JobOnThePage> jobsOf(long run) throws IOException, InterruptedException {
        List<QueuedJobs.JobOnThePage> jobs = new ArrayList<>();
        // GitHub may not know a run yet that it has just started.
        Http.Answer answer = look("actions/runs/" + run + "/jobs?per_page=100", 200, 404);
        if (answer.status() == 404) {
            return jobs;
        }
        for (JsonNode job : Json.field(Json.read(answer.body()), "jobs")) {
            JsonNode conclusion = Json.field(job, "conclusion");
            jobs.add(new QueuedJobs.JobOnThePage(Json.text(job, "status"),
                    conclusion.isNull() ? Optional.empty() : Optional.of(conclusion.asString())));
        }
        return jobs;
    }

    // GitHub lets a run go only once it has ended. One whose runner fell silent ends only by force.
    private void remove(long run) throws IOException, InterruptedException {
        change("POST", "actions/runs/" + run + "/cancel", Optional.empty());
        Instant start = Instant.now();
        while (Instant.now().isBefore(start.plus(Duration.ofMinutes(5)))) {
            if (Json.text(get("actions/runs/" + run), "status").equals("completed")) {
                Http.expecting(change("DELETE", "actions/runs/" + run, Optional.empty()), "Deleting a workflow run",
                        204, 404);
                return;
            }
            if (Instant.now().isAfter(start.plus(Duration.ofSeconds(30)))) {
                change("POST", "actions/runs/" + run + "/force-cancel", Optional.empty());
            }
            Thread.sleep(BETWEEN_LOOKS);
        }
        throw new IllegalStateException("A cancelled workflow run did not end within 5 minutes.");
    }

    private JsonNode get(String what) throws IOException, InterruptedException {
        return Json.read(look(what, 200).body());
    }

    private Http.Answer look(String what, int... statuses) throws IOException, InterruptedException {
        for (int attempt = 1; ; attempt++) {
            Http.Answer answer = send("GET", what, Optional.empty());
            if (attempt == MOST_ATTEMPTS || !(answer.status() >= 500 || isRateLimited(answer))) {
                return Http.expecting(answer, "A look at the jobs", statuses);
            }
            waitBeforeTheNext(answer, attempt);
        }
    }

    // Tried again only when GitHub surely did not do it, or jobs would be started twice.
    private synchronized Http.Answer change(String method, String what, Optional<Object> body)
            throws IOException, InterruptedException {
        for (int attempt = 1; ; attempt++) {
            Http.Answer answer = send(method, what, body);
            Thread.sleep(BETWEEN_CHANGES);
            if (attempt == MOST_ATTEMPTS || !isRateLimited(answer)) {
                return answer;
            }
            waitBeforeTheNext(answer, attempt);
        }
    }

    private static boolean isRateLimited(Http.Answer answer) {
        return answer.status() == 429 || answer.status() == 403 && answer.retryAfter().isPresent();
    }

    private static void waitBeforeTheNext(Http.Answer answer, int attempt) throws InterruptedException {
        Thread.sleep(answer.retryAfter().orElse(Duration.ofSeconds(5L * attempt)));
    }

    private Http.Answer send(String method, String what, Optional<Object> body)
            throws IOException, InterruptedException {
        return Http.json(method, URI.create("https://api.github.com/repos/" + repository + "/" + what), token, body);
    }
}
