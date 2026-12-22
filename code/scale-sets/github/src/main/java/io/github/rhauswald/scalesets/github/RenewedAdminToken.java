package io.github.rhauswald.scalesets.github;

import java.io.IOException;
import java.time.Clock;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;

// The admin token of a connection, renewed when less than a minute of it is left. One renewal runs at a time; callers
// that need the token meanwhile wait for it and share its outcome: the new token, or the failure, so that a refused
// sign-in is not repeated at once by every waiting caller in turn. A failed renewal leaves the old token in place, and
// the next caller that comes after it tries again. Follows updateTokenIfNeeded of client.go.
final class RenewedAdminToken {

    private static final System.Logger LOG = System.getLogger(RenewedAdminToken.class.getName());

    private final AdminConnections connections;
    private final Clock clock;
    // Waiting for it can be interrupted, as the Go client's renewal can be cancelled.
    private final ReentrantLock renewal = new ReentrantLock();
    // Null until the first sign-in.
    private volatile AdminToken current;
    // Counts the renewals that ended, and keeps the failure of the last one when it failed. Written under the lock.
    private volatile long renewalsEnded;
    private volatile IOException lastRenewalFailure;

    RenewedAdminToken(AdminConnections connections, Clock clock) {
        this.connections = Objects.requireNonNull(connections, "connections");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    // Renews through the exchanges of the caller, so the renewal follows the caller's retry policy.
    AdminToken current(Exchanges exchanges, UserAgent userAgent) throws IOException, InterruptedException {
        AdminToken token = current;
        if (token != null && token.usableAt(clock.instant())) {
            return token;
        }
        long endedBefore = renewalsEnded;
        renewal.lockInterruptibly();
        try {
            token = current;
            if (token != null && token.usableAt(clock.instant())) {
                return token;
            }
            IOException failure = lastRenewalFailure;
            if (renewalsEnded != endedBefore && failure != null) {
                // This caller waited for a renewal that failed.
                throw failure;
            }
            LOG.log(System.Logger.Level.INFO, "Renewing the admin token of the Actions service.");
            lastRenewalFailure = null;
            try {
                AdminToken renewed = connections.connect(exchanges, userAgent);
                current = renewed;
                return renewed;
            } catch (IOException e) {
                lastRenewalFailure = e;
                throw e;
            } finally {
                renewalsEnded++;
            }
        } finally {
            renewal.unlock();
        }
    }
}
