package io.github.rhauswald.scalesets.github;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;

// The admin token of the Actions service and the address of the service it is for. It lets anyone manage the
// runners of the place, so toString does not show it. Follows actionsServiceAdminToken of client.go.
record AdminToken(String token, String actionsServiceUrl, Instant expiresAt) {

    // A token with less left than this is renewed before a request.
    static final Duration RENEWED_BEFORE_EXPIRY = Duration.ofSeconds(60);

    AdminToken {
        Objects.requireNonNull(token, "token");
        Objects.requireNonNull(actionsServiceUrl, "actionsServiceUrl");
        Objects.requireNonNull(expiresAt, "expiresAt");
    }

    boolean usableAt(Instant now) {
        return !now.plus(RENEWED_BEFORE_EXPIRY).isAfter(expiresAt);
    }

    String authorization() {
        return "Bearer " + token;
    }

    // The address of path on the Actions service. A query in path and the given query are merged, and api-version
    // is 6.0-preview unless one of them names it.
    URI requestUri(String path, Map<String, List<String>> query) {
        String pathOnly = path;
        SortedMap<String, List<String>> merged = QueryStrings.parse("");
        int questionMark = path.indexOf('?');
        if (questionMark >= 0) {
            pathOnly = path.substring(0, questionMark);
            merged = QueryStrings.parse(path.substring(questionMark + 1));
        }
        for (Map.Entry<String, List<String>> parameter : query.entrySet()) {
            merged.computeIfAbsent(parameter.getKey(), any -> new ArrayList<>()).addAll(parameter.getValue());
        }
        List<String> apiVersion = merged.get("api-version");
        if (apiVersion == null || apiVersion.isEmpty() || apiVersion.getFirst().isEmpty()) {
            merged.put("api-version", List.of("6.0-preview"));
        }
        return URI.create(joined(actionsServiceUrl, pathOnly) + "?" + QueryStrings.encode(merged));
    }

    private static String joined(String base, String path) {
        String trimmedBase = base.replaceAll("/+$", "");
        if (path.isEmpty()) {
            return trimmedBase;
        }
        return path.startsWith("/") ? trimmedBase + path : trimmedBase + "/" + path;
    }

    @Override
    public String toString() {
        return "AdminToken[token=…, actionsServiceUrl=" + actionsServiceUrl + ", expiresAt=" + expiresAt + "]";
    }
}
