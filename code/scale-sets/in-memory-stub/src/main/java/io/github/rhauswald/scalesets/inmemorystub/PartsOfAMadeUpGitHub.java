package io.github.rhauswald.scalesets.inmemorystub;

import java.time.Clock;
import java.time.Duration;

// The parts of one made-up GitHub, shared by the test's controls, the services and the sessions.
record PartsOfAMadeUpGitHub(LockOfAMadeUpGitHub lock, StateOfAMadeUpGitHub state, KeptScaleSets scaleSets,
                            KeptRunners runners, KeptSessions sessions, OfferingOfJobs offering,
                            CourseOfJobs course) {

    static PartsOfAMadeUpGitHub of(Clock clock, Duration holdOfAPoll) {
        StateOfAMadeUpGitHub state = new StateOfAMadeUpGitHub(clock, holdOfAPoll);
        OfferingOfJobs offering = new OfferingOfJobs(state);
        KeptScaleSets scaleSets = new KeptScaleSets(state, offering);
        return new PartsOfAMadeUpGitHub(new LockOfAMadeUpGitHub(), state, scaleSets, new KeptRunners(state),
                new KeptSessions(state, scaleSets, offering), offering, new CourseOfJobs(state, offering));
    }
}
