package io.github.rhauswald.scalesets.github;

import java.io.ByteArrayOutputStream;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;

// Reads the RSA private key of a GitHub App from PEM: PKCS #8 ("PRIVATE KEY") or PKCS #1 ("RSA PRIVATE KEY", what
// GitHub hands out), which it wraps into PKCS #8 for the JDK. No message names the key's content.
final class RsaPrivateKeyInPem {

    private static final String PKCS8 = "PRIVATE KEY";
    private static final String PKCS1 = "RSA PRIVATE KEY";
    // AlgorithmIdentifier { rsaEncryption, NULL } and the version 0 of a PKCS #8 PrivateKeyInfo.
    private static final byte[] VERSION_AND_RSA_ALGORITHM =
            HexFormat.of().parseHex("020100300d06092a864886f70d0101010500");

    private RsaPrivateKeyInPem() {
    }

    static RSAPrivateKey read(String pem) {
        Objects.requireNonNull(pem, "pem");
        byte[] der;
        if (pem.contains(begin(PKCS1))) {
            der = wrappedInPkcs8(base64Between(pem, PKCS1));
        } else if (pem.contains(begin(PKCS8))) {
            der = base64Between(pem, PKCS8);
        } else {
            throw new IllegalArgumentException(
                    "The private key is no PEM block of type \"RSA PRIVATE KEY\" or \"PRIVATE KEY\".");
        }
        try {
            if (KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der))
                    instanceof RSAPrivateKey key) {
                return key;
            }
            throw new IllegalArgumentException("The private key is no RSA key.");
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException("The private key is no valid RSA private key.", e);
        }
    }

    private static String begin(String type) {
        return "-----BEGIN " + type + "-----";
    }

    private static byte[] base64Between(String text, String type) {
        int beginAt = text.indexOf(begin(type)) + begin(type).length();
        int endAt = text.indexOf("-----END " + type + "-----", beginAt);
        if (endAt < 0) {
            throw new IllegalArgumentException("The PEM block of the private key has no end line.");
        }
        String body = text.substring(beginAt, endAt);
        if (body.contains(":")) {
            throw new IllegalArgumentException("The private key is encrypted, which is not supported.");
        }
        try {
            return Base64.getDecoder().decode(body.replaceAll("\\s", ""));
        } catch (IllegalArgumentException e) {
            // The decoder's message would quote a character of the key, so it is not passed on.
            throw new IllegalArgumentException("The PEM block of the private key is no valid Base64.");
        }
    }

    // PrivateKeyInfo ::= SEQUENCE { version 0, AlgorithmIdentifier rsaEncryption, OCTET STRING RSAPrivateKey }
    private static byte[] wrappedInPkcs8(byte[] pkcs1) {
        ByteArrayOutputStream content = new ByteArrayOutputStream();
        content.writeBytes(VERSION_AND_RSA_ALGORITHM);
        content.writeBytes(derElement(0x04, pkcs1));
        return derElement(0x30, content.toByteArray());
    }

    private static byte[] derElement(int tag, byte[] content) {
        ByteArrayOutputStream element = new ByteArrayOutputStream();
        element.write(tag);
        int length = content.length;
        if (length < 0x80) {
            element.write(length);
        } else {
            int octets = (Integer.SIZE - Integer.numberOfLeadingZeros(length) + 7) / 8;
            element.write(0x80 | octets);
            for (int i = octets - 1; i >= 0; i--) {
                element.write(length >>> (8 * i));
            }
        }
        element.writeBytes(content);
        return element.toByteArray();
    }
}
