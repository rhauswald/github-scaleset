package io.github.rhauswald.scalesets.contracttests;

import java.time.Instant;
import java.util.UUID;

// Names no other run of the suite uses, and that say when they were made, so that leftovers can be told from what a
// running suite still needs and from what is not the suite's.
final class Names {

    private static final String PREFIX = "ct-";

    private Names() {
    }

    static String unique(String what) {
        return PREFIX + Instant.now().getEpochSecond() + "-" + UUID.randomUUID().toString().substring(0, 8) + "-"
                + what;
    }

    static boolean madeBefore(String name, Instant then) {
        String[] parts = name.split("-", 4);
        return parts.length == 4 && name.startsWith(PREFIX) && parts[1].matches("\\d{10}")
                && Instant.ofEpochSecond(Long.parseLong(parts[1])).isBefore(then);
    }
}
