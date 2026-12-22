// The scale set client over GitHub's HTTP APIs. Found at run time through ConnectionsToScaleSets; a program that needs
// its own HttpClient or retry policy uses GitHubScaleSets directly.
module io.github.rhauswald.scalesets.github {
    requires transitive io.github.rhauswald.scalesets;
    requires transitive java.net.http;
    requires tools.jackson.databind;
    exports io.github.rhauswald.scalesets.github;
    provides io.github.rhauswald.scalesets.api.ConnectionsToScaleSets with io.github.rhauswald.scalesets.github.GitHubScaleSets;
}
