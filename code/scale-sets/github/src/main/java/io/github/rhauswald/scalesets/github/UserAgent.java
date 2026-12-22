package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.SystemInfo;

import tools.jackson.databind.node.ObjectNode;

import java.util.Objects;

// The User-Agent of every request: the program's system info, this client's build and kind "scaleset", as one JSON
// object in the order of the Go client's userAgent struct. Follows setUserAgent of common_client.go.
record UserAgent(SystemInfo systemInfo, String header) {

    static final String BUILD_VERSION = buildVersion();
    // A Java build does not know its commit as Go's build info does.
    static final String BUILD_COMMIT_SHA = "unknown";

    UserAgent {
        Objects.requireNonNull(systemInfo, "systemInfo");
        Objects.requireNonNull(header, "header");
    }

    static UserAgent of(SystemInfo systemInfo) {
        ObjectNode agent = StrictJson.JSON.createObjectNode()
                .put("system", systemInfo.system())
                .put("version", systemInfo.version())
                .put("commit_sha", systemInfo.commitSha())
                .put("scale_set_id", systemInfo.scaleSetId())
                .put("subsystem", systemInfo.subsystem())
                .put("build_version", BUILD_VERSION)
                .put("build_commit_sha", BUILD_COMMIT_SHA)
                .put("kind", "scaleset");
        return new UserAgent(systemInfo, StrictJson.JSON.writeValueAsString(agent));
    }

    private static String buildVersion() {
        Module module = UserAgent.class.getModule();
        if (module.isNamed() && module.getDescriptor().rawVersion().isPresent()) {
            return module.getDescriptor().rawVersion().get();
        }
        String version = UserAgent.class.getPackage().getImplementationVersion();
        return version == null ? "unknown" : version;
    }
}
