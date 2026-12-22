package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.KnownFailure;
import io.github.rhauswald.scalesets.api.RequestFailedException;
import io.github.rhauswald.scalesets.api.RunnerScaleSet;
import io.github.rhauswald.scalesets.api.ScaleSetMessage;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static io.github.rhauswald.scalesets.github.MadeUpAnswers.answer;
import static io.github.rhauswald.scalesets.github.MadeUpAnswers.get;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Go's encoding/json finds a field by its name in any case and reads a null job message as one of no type; answers are
// read the same way here.
class FieldNamesInAnyCaseTest {

    @Test
    void aScaleSetsRunnerSettingIsFoundInCamelCase() {
        RunnerScaleSet scaleSet = ScaleSetJson.scaleSet(StrictJson.oneValue(
                "{\"Id\":7,\"NAME\":\"macos\",\"runnerSetting\":{\"DisableUpdate\":true}}"
                        .getBytes(StandardCharsets.UTF_8)));

        assertEquals(7, scaleSet.id());
        assertEquals("macos", scaleSet.name());
        assertTrue(scaleSet.disableUpdate());
    }

    @Test
    void anExactNameIsPreferredToOneInAnotherCase() {
        RunnerScaleSet scaleSet = ScaleSetJson.scaleSet(StrictJson.oneValue(
                "{\"NAME\":\"other\",\"name\":\"macos\"}".getBytes(StandardCharsets.UTF_8)));

        assertEquals("macos", scaleSet.name());
    }

    @Test
    void anExceptionOfTheActionsServiceIsFoundInPascalCase() {
        RequestFailedException failure = Failures.of(get("https://actions.example/"), answer(get(
                "https://actions.example/"), 404, "{\"TypeName\":\"AgentNotFoundException\",\"Message\":\"gone\"}"),
                "unexpected status code: 404");

        assertTrue(failure.is(KnownFailure.RUNNER_NOT_FOUND));
        assertEquals("gone", failure.actionsException().orElseThrow().message());
    }

    @Test
    void aNullJobMessageIsLeftOut() {
        ScaleSetMessage message = MessageJson.message(("{\"messageId\":5,\"messageType\":"
                + "\"RunnerScaleSetJobMessages\",\"body\":\"[null,{\\\"messageType\\\":\\\"JobAssigned\\\"}]\"}")
                .getBytes(StandardCharsets.UTF_8));

        assertEquals(1, message.jobsAssigned().size());
    }
}
