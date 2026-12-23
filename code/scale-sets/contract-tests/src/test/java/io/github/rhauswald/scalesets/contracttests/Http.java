package io.github.rhauswald.scalesets.contracttests;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;

// Sends requests and never tells more of an answer than its status: addresses and bodies can hold secrets, and the
// logs are public.
final class Http {

    record Answer(int status, Optional<Duration> retryAfter, String body) {
        @Override
        public String toString() {
            return "Answer[status=" + status + "]";
        }
    }

    private static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30)).build();

    private Http() {
    }

    static Answer json(String method, URI address, String bearer, Optional<Object> body)
            throws IOException, InterruptedException {
        return send(method, address, bearer, "application/json", body.map(Json::write));
    }

    static Answer form(URI address, String form) throws IOException, InterruptedException {
        return send("POST", address, "", "application/x-www-form-urlencoded", Optional.of(form));
    }

    static Answer expecting(Answer answer, String what, int... statuses) {
        for (int status : statuses) {
            if (answer.status() == status) {
                return answer;
            }
        }
        throw new IllegalStateException(what + " was answered with status " + answer.status() + ".");
    }

    private static Answer send(String method, URI address, String bearer, String contentType, Optional<String> body)
            throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(address)
                .timeout(Duration.ofMinutes(2))
                .header("Accept", "application/json")
                .header("User-Agent", "github-scaleset-contract-tests")
                .method(method, body.map(BodyPublishers::ofString).orElse(BodyPublishers.noBody()));
        if (!bearer.isEmpty()) {
            request.header("Authorization", "Bearer " + bearer);
        }
        if (body.isPresent()) {
            request.header("Content-Type", contentType);
        }
        HttpResponse<String> answer = CLIENT.send(request.build(), HttpResponse.BodyHandlers.ofString());
        return new Answer(answer.statusCode(), answer.headers().firstValue("Retry-After")
                .filter(value -> value.matches("\\d{1,6}")).map(value -> Duration.ofSeconds(Long.parseLong(value))),
                answer.body());
    }
}
