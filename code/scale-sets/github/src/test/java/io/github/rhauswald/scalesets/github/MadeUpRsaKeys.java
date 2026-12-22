package io.github.rhauswald.scalesets.github;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Base64;

// RSA keys made for the tests, in PEM as GitHub hands them out (PKCS #1) and as PKCS #8.
final class MadeUpRsaKeys {

    static final KeyPair KEYS = madeUp();

    private MadeUpRsaKeys() {
    }

    static String pkcs8Pem() {
        return pem("PRIVATE KEY", KEYS.getPrivate().getEncoded());
    }

    // The RSAPrivateKey inside the PKCS #8 PrivateKeyInfo, which for a 2048-bit key starts after 26 bytes: the
    // sequence header (4), the version (3), the algorithm (15), the octet string header (4).
    static String pkcs1Pem() {
        byte[] pkcs8 = KEYS.getPrivate().getEncoded();
        if ((pkcs8[22] & 0xFF) != 0x04 || (pkcs8[23] & 0xFF) != 0x82) {
            throw new IllegalStateException("The made-up key has an unexpected encoding.");
        }
        return pem("RSA PRIVATE KEY", Arrays.copyOfRange(pkcs8, 26, pkcs8.length));
    }

    static String pem(String type, byte[] der) {
        return "-----BEGIN " + type + "-----\n"
                + Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(der)
                + "\n-----END " + type + "-----\n";
    }

    private static KeyPair madeUp() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
