package io.github.rhauswald.scalesets.api;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

// Where the runners of the scale sets register: an enterprise, an organisation or a repository, given by its address
// on GitHub, such as https://github.com/my-org or https://github.com/my-org/my-repo.
public record PlaceOfTheRunners(URI address, Scope scope, Optional<String> enterprise, Optional<String> organization,
                                Optional<String> repository) {

    public enum Scope { ENTERPRISE, ORGANIZATION, REPOSITORY }

    public PlaceOfTheRunners {
        Objects.requireNonNull(address, "address");
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(enterprise, "enterprise");
        Objects.requireNonNull(organization, "organization");
        Objects.requireNonNull(repository, "repository");
    }

    public static PlaceOfTheRunners at(String address) {
        URI uri;
        try {
            uri = new URI(trimSlashes(address));
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("The address of the runners' place is not an address: " + address + ".",
                    e);
        }
        if (uri.getScheme() == null || uri.getHost() == null) {
            throw notAPlace(address);
        }
        String[] parts = trimSlashes(uri.getPath() == null ? "" : uri.getPath()).split("/", -1);
        if (parts.length == 1 && !parts[0].isEmpty()) {
            return new PlaceOfTheRunners(uri, Scope.ORGANIZATION, Optional.empty(), Optional.of(parts[0]),
                    Optional.empty());
        }
        if (parts.length == 2 && parts[0].toLowerCase(Locale.ROOT).equals("enterprises")) {
            return new PlaceOfTheRunners(uri, Scope.ENTERPRISE, Optional.of(parts[1]), Optional.empty(),
                    Optional.empty());
        }
        if (parts.length == 2) {
            return new PlaceOfTheRunners(uri, Scope.REPOSITORY, Optional.empty(), Optional.of(parts[0]),
                    Optional.of(parts[1]));
        }
        throw notAPlace(address);
    }

    private static IllegalArgumentException notAPlace(String address) {
        return new IllegalArgumentException("\"" + address + "\" is not the address of an enterprise, an organisation "
                + "or a repository on GitHub.");
    }

    private static String trimSlashes(String text) {
        int start = 0;
        int end = text.length();
        while (start < end && text.charAt(start) == '/') {
            start++;
        }
        while (end > start && text.charAt(end - 1) == '/') {
            end--;
        }
        return text.substring(start, end);
    }
}
