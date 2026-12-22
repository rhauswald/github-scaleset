package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.JitRunnerConfig;
import io.github.rhauswald.scalesets.api.JitRunnerSetting;
import io.github.rhauswald.scalesets.api.RunnerReference;

import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.http.HttpRequest;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static io.github.rhauswald.scalesets.github.ActionsService.RUNNERS;
import static io.github.rhauswald.scalesets.github.ActionsService.SCALE_SETS;

// The runners of the Actions service and their just-in-time configs. Follows the runner methods of client.go.
final class RunnerEndpoints {

    private RunnerEndpoints() {
    }

    static JitRunnerConfig generateJitRunnerConfig(ActionsService service, int scaleSetId, JitRunnerSetting setting)
            throws IOException, InterruptedException {
        HttpRequest request = service.request("POST", "/" + SCALE_SETS + "/" + scaleSetId + "/generatejitconfig",
                Optional.of(RunnerJson.jitRunnerSetting(setting)));
        Answer answer = service.send(request, 200);
        JsonNode json = Answers.read(answer, "runner JIT config", StrictJson::oneValue);
        if (json == null) {
            throw Answers.failure(answer, "runner JIT config is null");
        }
        return Answers.read(answer, "runner JIT config", any -> RunnerJson.jitRunnerConfig(json));
    }

    static Optional<RunnerReference> runnerWithId(ActionsService service, long runnerId)
            throws IOException, InterruptedException {
        Answer answer = service.send(service.request("GET", "/" + RUNNERS + "/" + runnerId, Optional.empty()), 200);
        return Answers.read(answer, "runner reference",
                body -> Optional.ofNullable(StrictJson.oneValue(body)).map(RunnerJson::runner));
    }

    static Optional<RunnerReference> runnerNamed(ActionsService service, String name)
            throws IOException, InterruptedException {
        HttpRequest request = service.request("GET", RUNNERS, Map.of("agentName", List.of(name)), Optional.empty())
                .build();
        Answer answer = service.send(request, 200);
        CountedList list = Answers.read(answer, "runner reference list", body -> CountedList.of(body, false));
        return switch (list.count()) {
            case 0 -> Optional.empty();
            case 1 -> {
                JsonNode first = list.first(answer, "runner reference list");
                yield Optional.of(Answers.read(answer, "runner reference", any -> RunnerJson.runner(first)));
            }
            default -> throw Answers.failure(answer, "multiple runners found with name \"" + name + "\"");
        };
    }

    static void removeRunner(ActionsService service, long runnerId) throws IOException, InterruptedException {
        service.send(service.request("DELETE", "/" + RUNNERS + "/" + runnerId, Optional.empty()), 204);
    }
}
