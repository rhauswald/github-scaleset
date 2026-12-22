package io.github.rhauswald.scalesets.api;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

// The answer to a failed request, as far as it came: status, headers and the bytes of its body. The body of a
// successful answer can hold tokens or runner configs, so toString shows only its length.
public record FailedResponse(int status, Map<String, List<String>> headers, byte[] body) {
    public FailedResponse {
        TreeMap<String, List<String>> copy = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        headers.forEach((name, values) -> copy.put(name, List.copyOf(values)));
        headers = java.util.Collections.unmodifiableMap(copy);
        body = body.clone();
    }

    @Override
    public byte[] body() {
        return body.clone();
    }

    public Optional<String> header(String name) {
        List<String> values = headers.get(name.toLowerCase(Locale.ROOT));
        return values == null || values.isEmpty() ? Optional.empty() : Optional.of(values.getFirst());
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof FailedResponse that && status == that.status && headers.equals(that.headers)
                && Arrays.equals(body, that.body);
    }

    @Override
    public int hashCode() {
        return Objects.hash(status, headers, Arrays.hashCode(body));
    }

    @Override
    public String toString() {
        return "FailedResponse[status=" + status + ", headers=" + headers + ", body=" + body.length + " bytes]";
    }
}
