package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.Label;
import io.github.rhauswald.scalesets.api.RunnerScaleSet;
import io.github.rhauswald.scalesets.api.ScaleSetStatistics;
import io.github.rhauswald.scalesets.api.ScaleSetToWrite;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

// The JSON of a scale set, its labels and its statistics, as RunnerScaleSet of types.go. Reading throws
// StrictJson.AnswerCannotBeReadException.
final class ScaleSetJson {

    private ScaleSetJson() {
    }

    static RunnerScaleSet scaleSet(JsonNode json) {
        StrictJson.requireObject(json, "runner scale set");
        List<Label> labels = new ArrayList<>();
        for (JsonNode label : StrictJson.array(json, "labels")) {
            StrictJson.requireObject(label, "label");
            labels.add(new Label(StrictJson.text(label, "name"), StrictJson.text(label, "type")));
        }
        boolean disableUpdate = StrictJson.object(json, "RunnerSetting")
                .map(setting -> StrictJson.bool(setting, "disableUpdate")).orElse(false);
        return new RunnerScaleSet(StrictJson.number(json, "id"), StrictJson.text(json, "name"),
                StrictJson.number(json, "runnerGroupId"), StrictJson.text(json, "runnerGroupName"), labels,
                disableUpdate, StrictJson.time(json, "createdOn"), StrictJson.text(json, "runnerJitConfigUrl"),
                statistics(json, "statistics"));
    }

    static Optional<ScaleSetStatistics> statistics(JsonNode json, String name) {
        return StrictJson.object(json, name).map(statistics -> new ScaleSetStatistics(
                StrictJson.number(statistics, "totalAvailableJobs"),
                StrictJson.number(statistics, "totalAcquiredJobs"),
                StrictJson.number(statistics, "totalAssignedJobs"),
                StrictJson.number(statistics, "totalRunningJobs"),
                StrictJson.number(statistics, "totalRegisteredRunners"),
                StrictJson.number(statistics, "totalBusyRunners"),
                StrictJson.number(statistics, "totalIdleRunners")));
    }

    // What is empty is not sent, as Go's omitempty; RunnerSetting and createdOn (Go's zero time) always are. A label
    // without a type is a "System" label. A scale set to create without labels gets its name as its label.
    static String toWrite(ScaleSetToWrite scaleSet, boolean toCreate) {
        List<Label> labels = scaleSet.labels();
        if (toCreate && labels.isEmpty()) {
            labels = List.of(Label.named(scaleSet.name().filter(name -> !name.isEmpty()).orElseThrow(() ->
                    new IllegalArgumentException("A runner scale set must have a name or at least one label."))));
        }
        ObjectNode json = StrictJson.JSON.createObjectNode();
        scaleSet.name().filter(name -> !name.isEmpty()).ifPresent(name -> json.put("name", name));
        scaleSet.runnerGroupId().stream().filter(id -> id != 0).forEach(id -> json.put("runnerGroupId", id));
        if (!labels.isEmpty()) {
            ArrayNode array = json.putArray("labels");
            labels.forEach(label -> array.addObject()
                    .put("type", label.type().isEmpty() ? "System" : label.type())
                    .put("name", label.name()));
        }
        ObjectNode setting = json.putObject("RunnerSetting");
        if (scaleSet.disableUpdate()) {
            setting.put("disableUpdate", true);
        }
        json.put("createdOn", "0001-01-01T00:00:00Z");
        return StrictJson.JSON.writeValueAsString(json);
    }
}
