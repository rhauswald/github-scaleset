package io.github.rhauswald.scalesets.inmemorystub;

// The calls a test can make fail (MadeUpGitHub.failNext), one for each method of ScaleSetService and MessageSession
// that asks GitHub.
public enum CallToAMadeUpGitHub {
    SCALE_SET_NAMED,
    SCALE_SETS_IN_GROUP,
    SCALE_SET_WITH_ID,
    RUNNER_GROUP_NAMED,
    CREATE_SCALE_SET,
    UPDATE_SCALE_SET,
    DELETE_SCALE_SET,
    GENERATE_JIT_RUNNER_CONFIG,
    RUNNER_WITH_ID,
    RUNNER_NAMED,
    REMOVE_RUNNER,
    OPEN_MESSAGE_SESSION,
    NEXT_MESSAGE,
    DELETE_MESSAGE,
    ACQUIRE_JOBS,
    CLOSE_MESSAGE_SESSION
}
