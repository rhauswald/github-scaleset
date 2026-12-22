package io.github.rhauswald.scalesets.github;

import java.net.URI;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

// Made-up requests and answers for tests that need no HttpClient.
final class MadeUpAnswers {

    // When every made-up answer came.
    static final Instant AT = MadeUpClock.atTheStartOfTheTest().instant();

    private MadeUpAnswers() {
    }

    static HttpRequest get(String address) {
        return HttpRequest.newBuilder(URI.create(address)).GET().build();
    }

    static HttpRequest post(String address) {
        return HttpRequest.newBuilder(URI.create(address)).POST(HttpRequest.BodyPublishers.noBody()).build();
    }

    static Answer answer(HttpRequest request, int status, String body, String... headerNamesAndValues) {
        return answer(request, status, body, 0, headerNamesAndValues);
    }

    static Answer answer(HttpRequest request, int status, String body, int rateLimitedRetries,
                         String... headerNamesAndValues) {
        return new Answer(request, status, headers(headerNamesAndValues), body.getBytes(StandardCharsets.UTF_8),
                rateLimitedRetries, AT);
    }

    static Map<String, List<String>> headerMap(String... namesAndValues) {
        Map<String, List<String>> map = new LinkedHashMap<>();
        for (int i = 0; i < namesAndValues.length; i += 2) {
            map.put(namesAndValues[i], List.of(namesAndValues[i + 1]));
        }
        return map;
    }

    static HttpHeaders headers(String... namesAndValues) {
        Map<String, List<String>> map = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        map.putAll(headerMap(namesAndValues));
        return HttpHeaders.of(map, (name, value) -> true);
    }
}
