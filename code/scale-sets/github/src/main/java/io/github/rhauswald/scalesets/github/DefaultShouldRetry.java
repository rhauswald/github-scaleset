package io.github.rhauswald.scalesets.github;

import javax.net.ssl.SSLHandshakeException;
import java.security.cert.CertPathBuilderException;
import java.security.cert.CertPathValidatorException;
import java.security.cert.CertificateException;

// Retries failures to reach GitHub, 429 Too Many Requests, and 5xx answers other than 501 Not Implemented
// (DefaultShouldRetry of the Go client). It does not retry once the thread is interrupted, nor a TLS handshake that
// failed on a certificate that cannot be verified, since neither improves on a second attempt.
public final class DefaultShouldRetry implements WhetherToRetry {

    private static final int TOO_MANY_REQUESTS = 429;
    private static final int NOT_IMPLEMENTED = 501;

    @Override
    public boolean retry(Attempt attempt) {
        if (Thread.currentThread().isInterrupted()) {
            return false;
        }
        if (attempt.failure().isPresent()) {
            return !certificateNotVerified(attempt.failure().get());
        }
        int status = attempt.status().orElseThrow();
        return status == TOO_MANY_REQUESTS || status >= 500 && status != NOT_IMPLEMENTED;
    }

    static boolean certificateNotVerified(Throwable failure) {
        boolean handshake = false;
        boolean certificate = false;
        for (Throwable cause = failure; cause != null && cause.getCause() != cause; cause = cause.getCause()) {
            handshake |= cause instanceof SSLHandshakeException;
            certificate |= cause instanceof CertificateException || cause instanceof CertPathValidatorException
                    || cause instanceof CertPathBuilderException;
        }
        return handshake && certificate;
    }
}
