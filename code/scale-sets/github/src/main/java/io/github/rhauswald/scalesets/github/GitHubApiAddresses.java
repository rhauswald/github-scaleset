package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.PlaceOfTheRunners;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Objects;

// Where the GitHub API of the runners' place answers: on api.<host> for github.com and GitHub Enterprise Cloud
// (*.ghe.com), under /api/v3 of the host itself for GitHub Enterprise Server, or when forceGhes is set (the
// environment variable GITHUB_ACTIONS_FORCE_GHES). Follows config.go of the Go client.
record GitHubApiAddresses(PlaceOfTheRunners place, boolean forceGhes) {

    GitHubApiAddresses {
        Objects.requireNonNull(place, "place");
    }

    boolean isHosted() {
        if (forceGhes) {
            return false;
        }
        String host = hostAndPort();
        return host.equalsIgnoreCase("github.com") || host.equalsIgnoreCase("www.github.com")
                || host.equalsIgnoreCase("github.localhost") || host.endsWith(".ghe.com");
    }

    URI of(String path) {
        URI address = place.address();
        String host = address.getHost();
        String prefix = "/api/v3";
        if (isHosted()) {
            host = hostAndPort().equalsIgnoreCase("www.github.com") ? "api.github.com" : "api." + host;
            prefix = "";
        }
        try {
            return new URI(address.getScheme(), null, host, address.getPort(), prefix + path, null, null);
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("The path \"" + path + "\" does not make an address on the GitHub API.",
                    e);
        }
    }

    // Where a registration token for runners of the place is made.
    String registrationTokenPath() {
        return switch (place.scope()) {
            case ORGANIZATION -> "/orgs/" + place.organization().orElseThrow() + "/actions/runners/registration-token";
            case ENTERPRISE -> "/enterprises/" + place.enterprise().orElseThrow()
                    + "/actions/runners/registration-token";
            case REPOSITORY -> "/repos/" + place.organization().orElseThrow() + "/" + place.repository().orElseThrow()
                    + "/actions/runners/registration-token";
        };
    }

    // As Go's URL.Host: the host with its port, when the address names one.
    private String hostAndPort() {
        URI address = place.address();
        return address.getPort() == -1 ? address.getHost() : address.getHost() + ":" + address.getPort();
    }
}
