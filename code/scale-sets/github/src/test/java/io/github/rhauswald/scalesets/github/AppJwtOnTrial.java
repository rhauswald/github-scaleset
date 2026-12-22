package io.github.rhauswald.scalesets.github;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.PublicKey;
import java.security.Signature;
import java.util.Base64;

// A JWT taken apart by a test after its RS256 signature was checked with the public key.
record AppJwtOnTrial(JsonNode header, JsonNode claims) {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    static AppJwtOnTrial checkedWith(PublicKey key, String jwt) throws GeneralSecurityException {
        String[] parts = jwt.split("\\.", -1);
        if (parts.length != 3) {
            throw new AssertionError("The JWT does not have three parts.");
        }
        Signature signature = Signature.getInstance("SHA256withRSA");
        signature.initVerify(key);
        signature.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
        if (!signature.verify(Base64.getUrlDecoder().decode(parts[2]))) {
            throw new AssertionError("The signature of the JWT does not match the public key.");
        }
        return new AppJwtOnTrial(JSON.readTree(Base64.getUrlDecoder().decode(parts[0])),
                JSON.readTree(Base64.getUrlDecoder().decode(parts[1])));
    }
}
