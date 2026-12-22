package io.github.rhauswald.scalesets.api;

import java.util.Objects;

public record SettingsOfAConnection(PlaceOfTheRunners place, SignIn signIn, SystemInfo systemInfo) {
    public SettingsOfAConnection {
        Objects.requireNonNull(place, "place");
        Objects.requireNonNull(signIn, "signIn");
        Objects.requireNonNull(systemInfo, "systemInfo");
    }
}
