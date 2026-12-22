// A made-up GitHub for the tests of programs that use the contract. It is not a provider of ConnectionsToScaleSets:
// tests construct it, so that ConnectionsToScaleSets.theInstalledOne() keeps finding only the real client.
module io.github.rhauswald.scalesets.inmemorystub {
    requires transitive io.github.rhauswald.scalesets;
    exports io.github.rhauswald.scalesets.inmemorystub;
}
