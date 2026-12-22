package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.KnownFailure;
import io.github.rhauswald.scalesets.api.Label;
import io.github.rhauswald.scalesets.api.RequestFailedException;
import io.github.rhauswald.scalesets.api.RunnerGroup;
import io.github.rhauswald.scalesets.api.RunnerScaleSet;
import io.github.rhauswald.scalesets.api.ScaleSetStatistics;
import io.github.rhauswald.scalesets.api.ScaleSetToWrite;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Follows the scale set and runner group tests of client_test.go.
class ScaleSetEndpointsTest {

    static final String SCALE_SET = "{\"id\":1,\"name\":\"ScaleSet\",\"runnerGroupId\":2,"
            + "\"runnerGroupName\":\"default\","
            + "\"labels\":[{\"type\":\"System\",\"name\":\"linux\"},{\"name\":\"x64\"}],"
            + "\"RunnerSetting\":{\"disableUpdate\":true},\"createdOn\":\"2026-12-01T10:15:30.5+01:00\","
            + "\"runnerJitConfigUrl\":\"https://x.example/jit\",\"statistics\":{\"totalAvailableJobs\":1,"
            + "\"totalAcquiredJobs\":2,\"totalAssignedJobs\":3,\"totalRunningJobs\":4,\"totalRegisteredRunners\":5,"
            + "\"totalBusyRunners\":6,\"totalIdleRunners\":7}}";
    private static final String SCALE_SETS = "/tenant/123/_apis/runtime/runnerscalesets";

    private final MadeUpClock clock = MadeUpClock.atTheStartOfTheTest();
    private final FakeGitHub gitHub = new FakeGitHub(clock);
    private final GitHubScaleSetService service = MadeUpConnections.to(gitHub, clock);

    private FakeGitHub.Recorded theRequest() {
        assertEquals(1, gitHub.actionsRequests().size());
        return gitHub.actionsRequests().getFirst();
    }

    @Test
    void aScaleSetIsReadWithAllItsFields() throws Exception {
        gitHub.onActions(request -> FakeGitHub.Reply.ok(SCALE_SET));

        RunnerScaleSet scaleSet = service.scaleSetWithId(1).orElseThrow();

        assertEquals(new RunnerScaleSet(1, "ScaleSet", 2, "default", List.of(Label.named("linux"),
                new Label("x64", "")), true, Optional.of(Instant.parse("2026-12-01T09:15:30.5Z")),
                "https://x.example/jit", Optional.of(new ScaleSetStatistics(1, 2, 3, 4, 5, 6, 7))), scaleSet);
        assertEquals("GET", theRequest().method());
        assertEquals(SCALE_SETS + "/1", theRequest().path());
        assertEquals("api-version=6.0-preview", theRequest().uri().getRawQuery());
    }

    @Test
    void aScaleSetAnsweredAsNullIsNone() throws Exception {
        gitHub.onActions(request -> FakeGitHub.Reply.ok("null"));

        assertEquals(Optional.empty(), service.scaleSetWithId(1));
    }

    @Test
    void aScaleSetWithGoZeroTimeAndNoStatisticsHasNeither() throws Exception {
        gitHub.onActions(request -> FakeGitHub.Reply.ok(
                "{\"id\":1,\"name\":\"s\",\"createdOn\":\"0001-01-01T00:00:00Z\"}"));

        RunnerScaleSet scaleSet = service.scaleSetWithId(1).orElseThrow();

        assertEquals(Optional.empty(), scaleSet.createdOn());
        assertEquals(Optional.empty(), scaleSet.statistics());
        assertEquals(List.of(), scaleSet.labels());
    }

    @Test
    void aScaleSetNotFoundFailsAsNotFound() {
        gitHub.onActions(request -> FakeGitHub.Reply.status(404));

        RequestFailedException failure = assertThrows(RequestFailedException.class, () -> service.scaleSetWithId(1));

        assertTrue(failure.is(KnownFailure.NOT_FOUND));
    }

    @Test
    void anAnswerThatIsNotOneJsonValueFails() {
        for (String body : new String[] {"example plain text error", "", SCALE_SET + " {}", SCALE_SET + " garbage",
                "{\"id\":\"one\"}", "[]"}) {
            gitHub.onActions(request -> FakeGitHub.Reply.ok(body));

            assertThrows(RequestFailedException.class, () -> service.scaleSetWithId(1), body);
        }
    }

    @Test
    void aScaleSetIsAskedForByGroupAndName() throws Exception {
        gitHub.onActions(request -> FakeGitHub.Reply.ok("{\"count\":1,\"value\":[" + SCALE_SET + "]}"));

        Optional<RunnerScaleSet> scaleSet = service.scaleSetNamed(1, "Scale Set");

        assertEquals(Optional.of("ScaleSet"), scaleSet.map(RunnerScaleSet::name));
        assertEquals(SCALE_SETS, theRequest().path());
        assertEquals("api-version=6.0-preview&name=Scale+Set&runnerGroupId=1", theRequest().uri().getRawQuery());
    }

    @Test
    void aScaleSetByNameTrustsTheCount() throws Exception {
        gitHub.onActions(request -> FakeGitHub.Reply.ok("{\"count\":0,\"value\":[" + SCALE_SET + "]}"));
        assertEquals(Optional.empty(), service.scaleSetNamed(1, "ScaleSet"));

        gitHub.onActions(request -> FakeGitHub.Reply.ok("null"));
        assertEquals(Optional.empty(), service.scaleSetNamed(1, "ScaleSet"));

        gitHub.onActions(request -> FakeGitHub.Reply.ok("{\"count\":1,\"value\":[]}"));
        assertThrows(RequestFailedException.class, () -> service.scaleSetNamed(1, "ScaleSet"));

        gitHub.onActions(request -> FakeGitHub.Reply.ok("{\"count\":2,\"value\":[" + SCALE_SET + "]}"));
        RequestFailedException failure = assertThrows(RequestFailedException.class,
                () -> service.scaleSetNamed(1, "ScaleSet"));
        assertTrue(failure.getMessage().contains("multiple runner scale sets found"));
    }

    @Test
    void theScaleSetsOfAGroupAreListed() throws Exception {
        gitHub.onActions(request -> FakeGitHub.Reply.ok("{\"count\":2,\"value\":[{\"id\":1,\"name\":\"alpha\","
                + "\"runnerGroupId\":1},{\"id\":2,\"name\":\"beta\",\"runnerGroupId\":1}]}"));

        List<RunnerScaleSet> scaleSets = service.scaleSetsInGroup(1);

        assertEquals(List.of("alpha", "beta"), scaleSets.stream().map(RunnerScaleSet::name).toList());
        assertEquals(SCALE_SETS, theRequest().path());
        assertEquals("api-version=6.0-preview&runnerGroupId=1", theRequest().uri().getRawQuery());
    }

    @Test
    void anEmptyListOfScaleSetsIsEmptyAndANullOneFails() throws Exception {
        gitHub.onActions(request -> FakeGitHub.Reply.ok("{\"count\":0}"));
        assertEquals(List.of(), service.scaleSetsInGroup(1));

        gitHub.onActions(request -> FakeGitHub.Reply.ok("null"));
        assertThrows(RequestFailedException.class, () -> service.scaleSetsInGroup(1));
    }

    @Test
    void aRunnerGroupIsAskedForByName() throws Exception {
        gitHub.onActions(request -> FakeGitHub.Reply.ok("{\"count\":1,\"value\":[{\"id\":1,"
                + "\"name\":\"test-runner-group\",\"size\":3,\"isDefaultGroup\":true}]}"));

        RunnerGroup group = service.runnerGroupNamed("test-runner-group");

        assertEquals(new RunnerGroup(1, "test-runner-group", 3, true), group);
        assertEquals("/tenant/123/_apis/runtime/runnergroups/", theRequest().path());
        assertEquals("api-version=6.0-preview&groupName=test-runner-group", theRequest().uri().getRawQuery());
    }

    @Test
    void noRunnerGroupOrMoreThanOneFails() {
        for (String body : new String[] {"{\"count\":0,\"value\":[]}", "null", "{\"count\":1,\"value\":[]}",
                "{\"count\":2,\"value\":[{\"id\":1},{\"id\":2}]}"}) {
            gitHub.onActions(request -> FakeGitHub.Reply.ok(body));

            assertThrows(RequestFailedException.class, () -> service.runnerGroupNamed("group"), body);
        }
    }

    @Test
    void aScaleSetIsCreatedWithItsSettings() throws Exception {
        gitHub.onActions(request -> FakeGitHub.Reply.ok(SCALE_SET));

        RunnerScaleSet created = service.createScaleSet(ScaleSetToWrite.named("ScaleSet", 2,
                List.of(Label.named("linux"), new Label("x64", ""))));

        assertEquals(1, created.id());
        assertEquals("POST", theRequest().method());
        assertEquals(SCALE_SETS, theRequest().path());
        assertEquals("{\"name\":\"ScaleSet\",\"runnerGroupId\":2,\"labels\":[{\"type\":\"System\",\"name\":\"linux\"},"
                + "{\"type\":\"System\",\"name\":\"x64\"}],\"RunnerSetting\":{\"disableUpdate\":true},"
                + "\"createdOn\":\"0001-01-01T00:00:00Z\"}", theRequest().body());
    }

    @Test
    void aScaleSetCreatedWithoutLabelsGetsItsNameAsLabel() throws Exception {
        gitHub.onActions(request -> FakeGitHub.Reply.ok(SCALE_SET));

        service.createScaleSet(new ScaleSetToWrite(Optional.of("my-scale-set"), OptionalInt.empty(), List.of(),
                false));

        assertEquals("{\"name\":\"my-scale-set\",\"labels\":[{\"type\":\"System\",\"name\":\"my-scale-set\"}],"
                + "\"RunnerSetting\":{},\"createdOn\":\"0001-01-01T00:00:00Z\"}", theRequest().body());
    }

    @Test
    void aScaleSetWithoutNameAndLabelsIsRefusedBeforeAsking() {
        ScaleSetToWrite nameless = new ScaleSetToWrite(Optional.empty(), OptionalInt.of(1), List.of(), false);

        assertThrows(IllegalArgumentException.class, () -> service.createScaleSet(nameless));
        assertTrue(gitHub.requests().isEmpty());
    }

    @Test
    void aCreatedScaleSetAnsweredAsNullOrWithAnotherStatusFails() {
        gitHub.onActions(request -> FakeGitHub.Reply.ok("null"));
        assertThrows(RequestFailedException.class, () -> service.createScaleSet(ScaleSetToWrite.named("s", 1,
                List.of())));

        gitHub.onActions(request -> FakeGitHub.Reply.of(201, SCALE_SET));
        assertThrows(RequestFailedException.class, () -> service.createScaleSet(ScaleSetToWrite.named("s", 1,
                List.of())));
    }

    @Test
    void aScaleSetIsUpdatedWithOnlyWhatIsGiven() throws Exception {
        gitHub.onActions(request -> FakeGitHub.Reply.ok(SCALE_SET));

        RunnerScaleSet updated = service.updateScaleSet(1, new ScaleSetToWrite(Optional.empty(), OptionalInt.of(3),
                List.of(new Label("gpu", "User")), false));

        assertEquals("ScaleSet", updated.name());
        assertEquals("PATCH", theRequest().method());
        assertEquals(SCALE_SETS + "/1", theRequest().path());
        assertEquals("{\"runnerGroupId\":3,\"labels\":[{\"type\":\"User\",\"name\":\"gpu\"}],\"RunnerSetting\":{},"
                + "\"createdOn\":\"0001-01-01T00:00:00Z\"}", theRequest().body());
    }

    @Test
    void anUpdatedScaleSetAnsweredAsNullFails() {
        gitHub.onActions(request -> FakeGitHub.Reply.ok("null"));

        assertThrows(RequestFailedException.class, () -> service.updateScaleSet(1, ScaleSetToWrite.named("s", 1,
                List.of())));
    }

    @Test
    void aScaleSetIsDeletedWithNoContent() throws Exception {
        gitHub.onActions(request -> FakeGitHub.Reply.status(204));

        service.deleteScaleSet(1);

        assertEquals("DELETE", theRequest().method());
        assertEquals(SCALE_SETS + "/1", theRequest().path());
    }

    @Test
    void aDeletionAnsweredOtherwiseFails() {
        gitHub.onActions(request -> FakeGitHub.Reply.of(400, "{\"typeName\":\"X\",\"message\":\"no\"}"));

        RequestFailedException failure = assertThrows(RequestFailedException.class, () -> service.deleteScaleSet(1));

        assertTrue(failure.is(KnownFailure.BAD_REQUEST));
    }
}
