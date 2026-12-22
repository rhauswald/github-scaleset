package io.github.rhauswald.scalesets.github;

import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.time.Instant;
import java.util.Arrays;

// The answer to a request after its retries, whatever its status: the bytes of the body as they came, how many
// rate-limited retries came before it, and when it came by the client's clock, from which a Retry-After given as a date
// is measured.
record Answer(HttpRequest request, int status, HttpHeaders headers, byte[] rawBody, int rateLimitedRetries,
              Instant at) {

    private static final byte[] BYTE_ORDER_MARK = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    // The body without a UTF-8 byte order mark at its start, which the Actions service sometimes sends.
    byte[] body() {
        if (rawBody.length >= 3 && Arrays.equals(rawBody, 0, 3, BYTE_ORDER_MARK, 0, 3)) {
            return Arrays.copyOfRange(rawBody, 3, rawBody.length);
        }
        return rawBody;
    }
}
