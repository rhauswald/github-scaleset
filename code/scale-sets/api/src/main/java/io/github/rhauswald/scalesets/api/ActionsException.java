package io.github.rhauswald.scalesets.api;

import java.util.Objects;

// The exception the Actions service named in its answer, such as "AgentNotFoundException".
public record ActionsException(String typeName, String message) {
    public ActionsException {
        Objects.requireNonNull(typeName, "typeName");
        Objects.requireNonNull(message, "message");
    }
}
