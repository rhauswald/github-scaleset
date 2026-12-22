package io.github.rhauswald.scalesets.listener;

// The listener cannot start: the message session came without the scale set's statistics to scale on first.
public final class TheSessionHasNoStatisticsException extends RuntimeException {

    public TheSessionHasNoStatisticsException() {
        super("The message session has no statistics of the scale set to start from.");
    }
}
