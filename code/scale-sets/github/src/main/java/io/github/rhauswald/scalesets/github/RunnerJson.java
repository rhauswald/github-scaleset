package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.JitRunnerConfig;
import io.github.rhauswald.scalesets.api.JitRunnerSetting;
import io.github.rhauswald.scalesets.api.RunnerGroup;
import io.github.rhauswald.scalesets.api.RunnerReference;

import tools.jackson.databind.JsonNode;

// The JSON of runner groups, runners and just-in-time runner configs, as in types.go. Reading throws
// StrictJson.AnswerCannotBeReadException.
final class RunnerJson {

    private RunnerJson() {
    }

    static RunnerGroup runnerGroup(JsonNode json) {
        StrictJson.requireObject(json, "runner group");
        return new RunnerGroup(StrictJson.number(json, "id"), StrictJson.text(json, "name"),
                StrictJson.number(json, "size"), StrictJson.bool(json, "isDefaultGroup"));
    }

    static RunnerReference runner(JsonNode json) {
        StrictJson.requireObject(json, "runner");
        return new RunnerReference(StrictJson.longNumber(json, "id"), StrictJson.text(json, "name"),
                StrictJson.number(json, "runnerScaleSetId"));
    }

    static JitRunnerConfig jitRunnerConfig(JsonNode json) {
        StrictJson.requireObject(json, "runner JIT config");
        return new JitRunnerConfig(StrictJson.object(json, "runner").map(RunnerJson::runner),
                StrictJson.text(json, "encodedJITConfig"));
    }

    static String jitRunnerSetting(JitRunnerSetting setting) {
        return StrictJson.JSON.writeValueAsString(StrictJson.JSON.createObjectNode()
                .put("name", setting.name())
                .put("workFolder", setting.workFolder()));
    }
}
