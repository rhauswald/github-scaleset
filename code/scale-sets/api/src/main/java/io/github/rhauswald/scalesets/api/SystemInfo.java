package io.github.rhauswald.scalesets.api;

import java.util.Objects;

// Who uses the client, told to GitHub in the User-Agent: for example system "actions-runner-controller", subsystem
// "listener".
public record SystemInfo(String system, String version, String commitSha, int scaleSetId, String subsystem) {
    public SystemInfo {
        Objects.requireNonNull(system, "system");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(commitSha, "commitSha");
        Objects.requireNonNull(subsystem, "subsystem");
    }

    public static SystemInfo unnamed() {
        return new SystemInfo("", "", "", 0, "");
    }
}
