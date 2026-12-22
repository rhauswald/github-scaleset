package io.github.rhauswald.scalesets.github;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.Base64;

// When the admin token of the Actions service ends, read from its exp claim without checking its signature
// (actionsServiceAdminTokenExpiresAt in client.go of the Go client). Like the Go client, it truncates exp to seconds.
final class AdminTokenExpiry {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private AdminTokenExpiry() {
    }

    // Fails with IllegalArgumentException when the token is no JWT or has no exp; the message does not contain it.
    static Instant of(String jwt) {
        if (jwt == null) {
            throw new IllegalArgumentException("The admin token is missing.");
        }
        String[] parts = jwt.split("\\.", -1);
        if (parts.length != 3) {
            throw new IllegalArgumentException("The admin token is no JWT: it does not have three parts.");
        }
        jsonObjectIn(parts[0], "header");
        JsonNode exp = jsonObjectIn(parts[1], "claims").path("exp");
        if (exp.isMissingNode() || exp.isNull()) {
            throw new IllegalArgumentException("The admin token has no expiration.");
        }
        if (exp.isIntegralNumber() && exp.canConvertToLong()) {
            return Instant.ofEpochSecond(exp.longValue());
        }
        if (exp.isFloatingPointNumber() && Double.isFinite(exp.doubleValue())) {
            return Instant.ofEpochSecond((long) exp.doubleValue());
        }
        throw new IllegalArgumentException("The expiration of the admin token is no number of seconds.");
    }

    private static JsonNode jsonObjectIn(String segment, String name) {
        JsonNode node;
        try {
            node = JSON.readTree(Base64.getUrlDecoder().decode(segment));
        } catch (IllegalArgumentException | JacksonException e) {
            // The causes would quote the token, so they are not passed on.
            throw new IllegalArgumentException("The " + name + " part of the admin token is no JSON in Base64.");
        }
        if (!node.isObject()) {
            throw new IllegalArgumentException("The " + name + " part of the admin token is no JSON object.");
        }
        return node;
    }
}
