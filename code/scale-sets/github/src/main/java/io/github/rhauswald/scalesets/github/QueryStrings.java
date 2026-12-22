package io.github.rhauswald.scalesets.github;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.StringJoiner;
import java.util.TreeMap;

// Queries as Go's url.Values reads and writes them: parameters sorted by name, values kept in their order, spaces as
// "+".
final class QueryStrings {

    private QueryStrings() {
    }

    static SortedMap<String, List<String>> parse(String rawQuery) {
        SortedMap<String, List<String>> query = new TreeMap<>();
        if (rawQuery == null || rawQuery.isEmpty()) {
            return query;
        }
        for (String pair : rawQuery.split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            int equals = pair.indexOf('=');
            String name = equals < 0 ? pair : pair.substring(0, equals);
            String value = equals < 0 ? "" : pair.substring(equals + 1);
            query.computeIfAbsent(decoded(name), any -> new ArrayList<>()).add(decoded(value));
        }
        return query;
    }

    static String encode(Map<String, List<String>> query) {
        StringJoiner encoded = new StringJoiner("&");
        new TreeMap<>(query).forEach((name, values) -> values.forEach(value ->
                encoded.add(escaped(name) + "=" + escaped(value))));
        return encoded.toString();
    }

    private static String decoded(String text) {
        return URLDecoder.decode(text, StandardCharsets.UTF_8);
    }

    // URLEncoder differs from Go's QueryEscape only in "*" and "~".
    private static String escaped(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("*", "%2A").replace("%7E", "~");
    }
}
