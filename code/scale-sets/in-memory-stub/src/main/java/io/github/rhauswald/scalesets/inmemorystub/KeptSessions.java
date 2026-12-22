package io.github.rhauswald.scalesets.inmemorystub;

import io.github.rhauswald.scalesets.api.RequestFailedException;
import io.github.rhauswald.scalesets.api.RunnerScaleSetSession;

import java.util.Optional;
import java.util.UUID;

// One message session per scale set, as GitHub allows: a second one is refused with 409 until the first is closed.
// Used under the made-up GitHub's lock.
final class KeptSessions {

    private final StateOfAMadeUpGitHub state;
    private final KeptScaleSets scaleSets;
    private final OfferingOfJobs offering;

    KeptSessions(StateOfAMadeUpGitHub state, KeptScaleSets scaleSets, OfferingOfJobs offering) {
        this.state = state;
        this.scaleSets = scaleSets;
        this.offering = offering;
    }

    RunnerScaleSetSession open(int scaleSetId, String owner) throws RequestFailedException {
        MadeUpScaleSet scaleSet = scaleSets.withId(scaleSetId);
        if (scaleSet.session().isPresent()) {
            throw RefusalsOfAMadeUpGitHub.sessionConflict("The scale set " + scaleSet.name()
                    + " already has an active session.");
        }
        UUID sessionId = UUID.randomUUID();
        scaleSet.openSession(sessionId);
        return new RunnerScaleSetSession(sessionId, owner, Optional.of(scaleSets.asGitHubAnswers(scaleSet)),
                StateOfAMadeUpGitHub.ADDRESS + "/sessions/" + sessionId + "/messages", "made-up-message-queue-token",
                Optional.of(CountsOfAScaleSet.of(state, scaleSetId)));
    }

    // The scale set of an open session; a closed session, or one of a deleted scale set, is not found.
    MadeUpScaleSet scaleSetOf(int scaleSetId, UUID sessionId) throws RequestFailedException {
        MadeUpScaleSet scaleSet = state.scaleSets().get(scaleSetId);
        if (scaleSet == null || !scaleSet.hasSession(sessionId)) {
            throw RefusalsOfAMadeUpGitHub.notFound("The message session " + sessionId + " is closed.");
        }
        return scaleSet;
    }

    // Closing a session that is gone already does nothing.
    void close(int scaleSetId, UUID sessionId) {
        MadeUpScaleSet scaleSet = state.scaleSets().get(scaleSetId);
        if (scaleSet != null && scaleSet.hasSession(sessionId)) {
            scaleSet.closeSession();
            offering.takeBackJobsOf(scaleSetId, false);
        }
    }
}
