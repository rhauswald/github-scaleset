package io.github.rhauswald.scalesets.inmemorystub;

import io.github.rhauswald.scalesets.api.Label;
import io.github.rhauswald.scalesets.api.RequestFailedException;
import io.github.rhauswald.scalesets.api.RunnerGroup;
import io.github.rhauswald.scalesets.api.RunnerScaleSet;
import io.github.rhauswald.scalesets.api.ScaleSetToWrite;

import java.util.List;
import java.util.Optional;

// Creates, changes, deletes and finds scale sets and runner groups as GitHub does: names unique within a group, IDs
// counting from 1, a scale set without labels labelled with its name. Used under the made-up GitHub's lock.
final class KeptScaleSets {

    private final StateOfAMadeUpGitHub state;
    private final OfferingOfJobs offering;

    KeptScaleSets(StateOfAMadeUpGitHub state, OfferingOfJobs offering) {
        this.state = state;
        this.offering = offering;
    }

    RunnerGroup addRunnerGroup(String name) {
        int id = state.runnerGroups().size() + 1;
        RunnerGroup group = new RunnerGroup(id, name, 0, false);
        state.runnerGroups().put(id, group);
        return group;
    }

    RunnerGroup runnerGroupNamed(String name) throws RequestFailedException {
        List<RunnerGroup> named = state.runnerGroups().values().stream().filter(g -> g.name().equals(name)).toList();
        if (named.size() != 1) {
            throw RefusalsOfAMadeUpGitHub.notFound("There are " + named.size() + " runner groups named " + name
                    + ", not one.");
        }
        return named.getFirst();
    }

    Optional<MadeUpScaleSet> named(int runnerGroupId, String name) {
        return state.scaleSets().values().stream()
                .filter(set -> set.runnerGroupId() == runnerGroupId && set.name().equals(name))
                .findFirst();
    }

    List<MadeUpScaleSet> inGroup(int runnerGroupId) {
        return state.scaleSets().values().stream().filter(set -> set.runnerGroupId() == runnerGroupId).toList();
    }

    MadeUpScaleSet withId(int scaleSetId) throws RequestFailedException {
        MadeUpScaleSet scaleSet = state.scaleSets().get(scaleSetId);
        if (scaleSet == null) {
            throw RefusalsOfAMadeUpGitHub.notFound("There is no scale set with ID " + scaleSetId + ".");
        }
        return scaleSet;
    }

    MadeUpScaleSet create(ScaleSetToWrite written) throws RequestFailedException {
        Optional<String> name = written.name().filter(n -> !n.isBlank())
                .or(() -> written.labels().stream().map(Label::name).findFirst());
        if (name.isEmpty()) {
            throw RefusalsOfAMadeUpGitHub.badRequest("A scale set needs a name or at least one label.");
        }
        int groupId = groupOf(written, 1);
        refuseTakenName(groupId, name.get(), 0);
        List<Label> labels = written.labels().isEmpty() ? List.of(Label.named(name.get())) : written.labels();
        MadeUpScaleSet scaleSet = new MadeUpScaleSet(state.nextScaleSetId(), name.get(), groupId, labels,
                written.disableUpdate(), state.now());
        state.scaleSets().put(scaleSet.id(), scaleSet);
        return scaleSet;
    }

    MadeUpScaleSet update(int scaleSetId, ScaleSetToWrite written) throws RequestFailedException {
        MadeUpScaleSet scaleSet = withId(scaleSetId);
        String name = written.name().filter(n -> !n.isBlank()).orElse(scaleSet.name());
        int groupId = groupOf(written, scaleSet.runnerGroupId());
        refuseTakenName(groupId, name, scaleSetId);
        scaleSet.change(name, groupId, written.labels().isEmpty() ? scaleSet.labels() : written.labels(),
                written.disableUpdate());
        offering.offerWaitingJobs();
        return scaleSet;
    }

    // Its session ends, its runners without a job go. The jobs assigned to it wait out their time without a runner.
    void delete(int scaleSetId) throws RequestFailedException {
        MadeUpScaleSet scaleSet = withId(scaleSetId);
        scaleSet.closeSession();
        state.scaleSets().remove(scaleSetId);
        state.runners().values().removeIf(runner -> runner.scaleSetId() == scaleSetId && runner.job().isEmpty());
        offering.takeBackOffersOf(scaleSetId);
    }

    RunnerScaleSet asGitHubAnswers(MadeUpScaleSet scaleSet) {
        return new RunnerScaleSet(scaleSet.id(), scaleSet.name(), scaleSet.runnerGroupId(),
                state.runnerGroups().get(scaleSet.runnerGroupId()).name(), scaleSet.labels(), scaleSet.disableUpdate(),
                Optional.of(scaleSet.createdOn()),
                StateOfAMadeUpGitHub.ADDRESS + "/runnerscalesets/" + scaleSet.id() + "/generatejitconfig",
                Optional.of(CountsOfAScaleSet.of(state, scaleSet.id())));
    }

    private int groupOf(ScaleSetToWrite written, int otherwise) throws RequestFailedException {
        int groupId = written.runnerGroupId().orElse(otherwise);
        if (!state.runnerGroups().containsKey(groupId)) {
            throw RefusalsOfAMadeUpGitHub.notFound("There is no runner group with ID " + groupId + ".");
        }
        return groupId;
    }

    private void refuseTakenName(int groupId, String name, int exceptScaleSetId) throws RequestFailedException {
        if (named(groupId, name).filter(set -> set.id() != exceptScaleSetId).isPresent()) {
            throw RefusalsOfAMadeUpGitHub.badRequest("The runner group " + groupId + " has a scale set named " + name
                    + " already.");
        }
    }
}
