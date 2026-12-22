package io.github.rhauswald.scalesets.api;

import java.util.List;
import java.util.ServiceLoader;

// Opens connections to GitHub's scale set service. The program asks for the installed one; it never names an
// implementation.
public interface ConnectionsToScaleSets {

    static ConnectionsToScaleSets theInstalledOne() {
        List<ConnectionsToScaleSets> installed = ServiceLoader.load(ConnectionsToScaleSets.class).stream()
                .map(ServiceLoader.Provider::get)
                .toList();
        if (installed.size() != 1) {
            throw new IllegalStateException("Exactly one implementation of ConnectionsToScaleSets must be installed, "
                    + "not " + installed.size() + ".");
        }
        return installed.getFirst();
    }

    // Checks the settings, but does not ask GitHub yet: the first request signs in.
    ScaleSetService connect(SettingsOfAConnection settings);
}
