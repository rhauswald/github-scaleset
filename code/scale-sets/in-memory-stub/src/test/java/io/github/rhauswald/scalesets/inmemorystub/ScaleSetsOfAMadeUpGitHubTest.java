package io.github.rhauswald.scalesets.inmemorystub;

import io.github.rhauswald.scalesets.api.ConnectionsToScaleSets;
import io.github.rhauswald.scalesets.api.KnownFailure;
import io.github.rhauswald.scalesets.api.Label;
import io.github.rhauswald.scalesets.api.PlaceOfTheRunners;
import io.github.rhauswald.scalesets.api.RequestFailedException;
import io.github.rhauswald.scalesets.api.RunnerGroup;
import io.github.rhauswald.scalesets.api.RunnerScaleSet;
import io.github.rhauswald.scalesets.api.ScaleSetService;
import io.github.rhauswald.scalesets.api.ScaleSetToWrite;
import io.github.rhauswald.scalesets.api.SettingsOfAConnection;
import io.github.rhauswald.scalesets.api.SignIn;
import io.github.rhauswald.scalesets.api.SystemInfo;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScaleSetsOfAMadeUpGitHubTest {

    private final MadeUpGitHub gitHub = new MadeUpGitHub();
    private final ScaleSetService service = gitHub.service();

    @Test
    void theDefaultRunnerGroupHasIdOne() throws Exception {
        RunnerGroup group = service.runnerGroupNamed("default");

        assertEquals(1, group.id());
        assertTrue(group.isDefault());
    }

    @Test
    void anUnknownRunnerGroupIsNotFound() {
        RequestFailedException e = assertThrows(RequestFailedException.class,
                () -> service.runnerGroupNamed("elsewhere"));

        assertTrue(e.is(KnownFailure.NOT_FOUND));
    }

    @Test
    void scaleSetsGetIdsCountingFromOneAndTheirNameAsLabelWhenTheyHaveNone() throws Exception {
        RunnerScaleSet first = service.createScaleSet(ScaleSetToWrite.named("first", 1, List.of()));
        RunnerScaleSet second = service.createScaleSet(ScaleSetToWrite.named("second", 1,
                List.of(Label.named("macos"), Label.named("arm64"))));

        assertEquals(1, first.id());
        assertEquals(List.of(Label.named("first")), first.labels());
        assertEquals("default", first.runnerGroupName());
        assertEquals(2, second.id());
        assertEquals(List.of(Label.named("macos"), Label.named("arm64")), second.labels());
    }

    @Test
    void aNameIsUniqueWithinItsRunnerGroupOnly() throws Exception {
        service.createScaleSet(ScaleSetToWrite.named("macos", 1, List.of()));
        RunnerGroup other = gitHub.addRunnerGroup("other");

        RequestFailedException e = assertThrows(RequestFailedException.class,
                () -> service.createScaleSet(ScaleSetToWrite.named("macos", 1, List.of())));
        RunnerScaleSet inOther = service.createScaleSet(ScaleSetToWrite.named("macos", other.id(), List.of()));

        assertTrue(e.is(KnownFailure.BAD_REQUEST));
        assertEquals(other.id(), inOther.runnerGroupId());
    }

    @Test
    void aScaleSetWithoutNameOrLabelsIsABadRequest() {
        ScaleSetToWrite nameless = new ScaleSetToWrite(Optional.empty(), OptionalInt.of(1), List.of(), true);

        RequestFailedException e = assertThrows(RequestFailedException.class, () -> service.createScaleSet(nameless));

        assertTrue(e.is(KnownFailure.BAD_REQUEST));
    }

    @Test
    void scaleSetsAreFoundListedChangedAndDeleted() throws Exception {
        RunnerScaleSet macos = service.createScaleSet(ScaleSetToWrite.named("macos", 1, List.of()));
        service.createScaleSet(ScaleSetToWrite.named("linux", 1, List.of()));

        RunnerScaleSet changed = service.updateScaleSet(macos.id(), new ScaleSetToWrite(Optional.of("mac"),
                OptionalInt.empty(), List.of(Label.named("mac")), false));
        service.deleteScaleSet(2);

        assertEquals("mac", changed.name());
        assertEquals(Optional.of(changed), service.scaleSetNamed(1, "mac"));
        assertEquals(Optional.empty(), service.scaleSetNamed(1, "macos"));
        assertEquals(List.of("mac"), service.scaleSetsInGroup(1).stream().map(RunnerScaleSet::name).toList());
        assertEquals(Optional.empty(), service.scaleSetWithId(2));
        assertTrue(assertThrows(RequestFailedException.class, () -> service.deleteScaleSet(2))
                .is(KnownFailure.NOT_FOUND));
    }

    @Test
    void anyConnectionIsSignedInAndKeepsItsSystemInfo() throws Exception {
        SystemInfo listener = new SystemInfo("tests", "1", "abc", 0, "listener");
        ScaleSetService connected = gitHub.connect(new SettingsOfAConnection(
                PlaceOfTheRunners.at("https://github.com/made-up-org"), new SignIn.PersonalAccessToken("made-up"),
                listener));

        assertEquals(listener, connected.systemInfo());
        assertEquals(1, connected.runnerGroupNamed("default").id());
    }

    @Test
    void theMadeUpGitHubIsNotAnInstalledImplementation() {
        IllegalStateException e = assertThrows(IllegalStateException.class, ConnectionsToScaleSets::theInstalledOne);

        assertTrue(e.getMessage().contains("not 0"), e.getMessage());
    }
}
