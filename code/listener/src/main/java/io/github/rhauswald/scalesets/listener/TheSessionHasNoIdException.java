package io.github.rhauswald.scalesets.listener;

// The listener cannot start: GitHub answered the message session without its ID, so there is no session to poll.
public final class TheSessionHasNoIdException extends RuntimeException {

    public TheSessionHasNoIdException() {
        super("The message session has no ID.");
    }
}
