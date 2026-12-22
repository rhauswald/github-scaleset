package io.github.rhauswald.scalesets.github;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Base64;
import java.util.Objects;

// The header and claims of a GitHub App's JWT, waiting for an RS256 signature: iat a minute in the past against clock
// drift, exp nine minutes after it, below GitHub's limit of ten (newGitHubAppJWT in jwt_provider.go of the Go client).
// Whoever holds the key signs bytesToSign with SHA256withRSA.
record UnsignedAppJwt(String signingInput) {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Base64.Encoder BASE64_URL = Base64.getUrlEncoder().withoutPadding();

    UnsignedAppJwt {
        Objects.requireNonNull(signingInput, "signingInput");
    }

    static UnsignedAppJwt issuedBy(String clientId, Clock clock) {
        Objects.requireNonNull(clientId, "clientId");
        long issuedAt = clock.instant().minusSeconds(60).getEpochSecond();
        ObjectNode header = JSON.createObjectNode();
        header.put("alg", "RS256");
        header.put("typ", "JWT");
        ObjectNode claims = JSON.createObjectNode();
        claims.put("iss", clientId);
        claims.put("iat", issuedAt);
        claims.put("exp", issuedAt + 9 * 60);
        return new UnsignedAppJwt(segment(JSON.writeValueAsString(header)) + "."
                + segment(JSON.writeValueAsString(claims)));
    }

    byte[] bytesToSign() {
        return signingInput.getBytes(StandardCharsets.US_ASCII);
    }

    String signedWith(byte[] signature) {
        return signingInput + "." + BASE64_URL.encodeToString(signature);
    }

    private static String segment(String json) {
        return BASE64_URL.encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }
}
