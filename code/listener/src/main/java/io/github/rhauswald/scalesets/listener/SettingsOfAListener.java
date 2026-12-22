package io.github.rhauswald.scalesets.listener;

// Which scale set a listener serves and how many runners the program can run at once (Config of listener.go in the
// Go client; there is no logger setting).
public record SettingsOfAListener(int scaleSetId, int maxRunners) {
    public SettingsOfAListener {
        if (scaleSetId == 0) {
            throw new IllegalArgumentException("The ID of the scale set is required.");
        }
        if (maxRunners < 0) {
            throw new IllegalArgumentException("The most runners must be between 0 and " + Integer.MAX_VALUE + ".");
        }
    }
}
