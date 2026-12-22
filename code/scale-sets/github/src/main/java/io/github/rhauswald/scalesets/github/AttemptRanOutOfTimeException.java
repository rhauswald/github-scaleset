package io.github.rhauswald.scalesets.github;

import java.net.http.HttpTimeoutException;
import java.time.Duration;

// An attempt, reading its body included, did not end within the window the client gave it: its own attempt timeout
// or what was left of the longest time in all.
final class AttemptRanOutOfTimeException extends HttpTimeoutException {

    AttemptRanOutOfTimeException(Duration window) {
        super("The attempt did not end within " + window + ".");
    }
}
