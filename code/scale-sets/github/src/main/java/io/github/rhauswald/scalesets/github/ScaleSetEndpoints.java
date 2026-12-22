package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.RunnerGroup;
import io.github.rhauswald.scalesets.api.RunnerScaleSet;
import io.github.rhauswald.scalesets.api.ScaleSetToWrite;

import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.http.HttpRequest;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static io.github.rhauswald.scalesets.github.ActionsService.SCALE_SETS;

// The scale sets and runner groups of the Actions service. Follows the scale set methods of client.go.
final class ScaleSetEndpoints {

    private ScaleSetEndpoints() {
    }

    static Optional<RunnerScaleSet> scaleSetNamed(ActionsService service, int runnerGroupId, String name)
            throws IOException, InterruptedException {
        HttpRequest request = service.request("GET", SCALE_SETS, Map.of("runnerGroupId",
                List.of(Integer.toString(runnerGroupId)), "name", List.of(name)), Optional.empty()).build();
        Answer answer = service.send(request, 200);
        CountedList list = Answers.read(answer, "runner scale set list", body -> CountedList.of(body, true));
        return switch (list.count()) {
            case 0 -> Optional.empty();
            case 1 -> {
                JsonNode first = list.first(answer, "runner scale set list");
                yield Optional.of(Answers.read(answer, "runner scale set", any -> ScaleSetJson.scaleSet(first)));
            }
            default -> throw Answers.failure(answer, "multiple runner scale sets found with name \"" + name + "\"");
        };
    }

    static List<RunnerScaleSet> scaleSetsInGroup(ActionsService service, int runnerGroupId)
            throws IOException, InterruptedException {
        HttpRequest request = service.request("GET", SCALE_SETS, Map.of("runnerGroupId",
                List.of(Integer.toString(runnerGroupId))), Optional.empty()).build();
        Answer answer = service.send(request, 200);
        return Answers.read(answer, "runner scale set list", body ->
                CountedList.of(body, false).values().stream().map(ScaleSetJson::scaleSet).toList());
    }

    static Optional<RunnerScaleSet> scaleSetWithId(ActionsService service, int scaleSetId)
            throws IOException, InterruptedException {
        Answer answer = service.send(service.request("GET", "/" + SCALE_SETS + "/" + scaleSetId, Optional.empty()),
                200);
        return Answers.read(answer, "runner scale set",
                body -> Optional.ofNullable(StrictJson.oneValue(body)).map(ScaleSetJson::scaleSet));
    }

    static RunnerGroup runnerGroupNamed(ActionsService service, String name) throws IOException, InterruptedException {
        HttpRequest request = service.request("GET", "/_apis/runtime/runnergroups/",
                Map.of("groupName", List.of(name)), Optional.empty()).build();
        Answer answer = service.send(request, 200);
        // A null list reads as an empty one, as Go decodes it into a value.
        CountedList list = Answers.read(answer, "runner group list", body -> CountedList.of(body, true));
        return switch (list.count()) {
            case 0 -> throw Answers.failure(answer, "no runner group found with name \"" + name + "\"");
            case 1 -> {
                JsonNode first = list.first(answer, "runner group list");
                yield Answers.read(answer, "runner group", any -> RunnerJson.runnerGroup(first));
            }
            default -> throw Answers.failure(answer, "multiple runner group found with name \"" + name + "\"");
        };
    }

    static RunnerScaleSet createScaleSet(ActionsService service, ScaleSetToWrite scaleSet)
            throws IOException, InterruptedException {
        String body = ScaleSetJson.toWrite(scaleSet, true);
        return written(service, service.request("POST", SCALE_SETS, Optional.of(body)), "created");
    }

    static RunnerScaleSet updateScaleSet(ActionsService service, int scaleSetId, ScaleSetToWrite scaleSet)
            throws IOException, InterruptedException {
        String body = ScaleSetJson.toWrite(scaleSet, false);
        return written(service, service.request("PATCH", SCALE_SETS + "/" + scaleSetId, Optional.of(body)),
                "updated");
    }

    static void deleteScaleSet(ActionsService service, int scaleSetId) throws IOException, InterruptedException {
        service.send(service.request("DELETE", "/" + SCALE_SETS + "/" + scaleSetId, Optional.empty()), 204);
    }

    private static RunnerScaleSet written(ActionsService service, HttpRequest request, String how)
            throws IOException, InterruptedException {
        Answer answer = service.send(request, 200);
        JsonNode json = Answers.read(answer, how + " runner scale set", StrictJson::oneValue);
        if (json == null) {
            throw Answers.failure(answer, how + " runner scale set is null");
        }
        return Answers.read(answer, how + " runner scale set", any -> ScaleSetJson.scaleSet(json));
    }
}
