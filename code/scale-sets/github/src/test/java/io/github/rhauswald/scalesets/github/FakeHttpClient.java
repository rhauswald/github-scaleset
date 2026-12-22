package io.github.rhauswald.scalesets.github;

import java.io.IOException;
import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandler;
import java.net.http.HttpResponse.BodySubscriber;
import java.net.http.HttpResponse.ResponseInfo;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;

// An HttpClient for the tests that opens no port: the test's play decides what each request gets, from the request and
// the body it sent. It records every request with its body. scripted plays a script, one step per request, the last
// step repeating once the script is played.
final class FakeHttpClient extends HttpClient {

    private static final Duration LONGEST_WAIT = Duration.ofSeconds(20);

    // What one request gets. before runs when the request is made, such as moving a clock on.
    sealed interface Step {

        Runnable before();
    }

    record Answering(int status, Map<String, List<String>> headers, byte[] body, Runnable before) implements Step {
    }

    record Failing(IOException failure, Runnable before) implements Step {
    }

    record BreakingBody(int status, Map<String, List<String>> headers, IOException failure, Runnable before)
            implements Step {
    }

    record Stalling(Runnable before) implements Step {
    }

    @FunctionalInterface
    interface Play {
        Step stepFor(HttpRequest request, String body) throws IOException, InterruptedException;
    }

    static Step answering(int status, String body) {
        return answering(status, Map.of(), body);
    }

    static Step answering(int status, Map<String, List<String>> headers, String body) {
        return new Answering(status, headers, body.getBytes(StandardCharsets.UTF_8), () -> { });
    }

    static Step answering(int status, String body, Runnable before) {
        return new Answering(status, Map.of(), body.getBytes(StandardCharsets.UTF_8), before);
    }

    static Step failing(IOException failure) {
        return new Failing(failure, () -> { });
    }

    static Step breakingBody(int status, IOException failure) {
        return new BreakingBody(status, Map.of(), failure, () -> { });
    }

    static Step stalling() {
        return new Stalling(() -> { });
    }

    static Step stalling(Runnable before) {
        return new Stalling(before);
    }

    static FakeHttpClient scripted(Step... script) {
        if (script.length == 0) {
            throw new IllegalArgumentException("A script has at least one step.");
        }
        List<Step> steps = List.of(script);
        List<HttpRequest> played = new CopyOnWriteArrayList<>();
        return new FakeHttpClient((request, body) -> {
            synchronized (played) {
                played.add(request);
                return steps.get(Math.min(played.size() - 1, steps.size() - 1));
            }
        });
    }

    private final Play play;
    private final List<HttpRequest> attempts = new CopyOnWriteArrayList<>();
    private final List<String> sentBodies = new CopyOnWriteArrayList<>();
    private final List<CompletableFuture<?>> stalled = new CopyOnWriteArrayList<>();

    FakeHttpClient(Play play) {
        this.play = play;
    }

    List<HttpRequest> attempts() {
        return List.copyOf(attempts);
    }

    int attemptCount() {
        return attempts.size();
    }

    List<String> sentBodies() {
        return List.copyOf(sentBodies);
    }

    // Whether every request that stalled was cancelled by the client.
    boolean everyStallCancelled() {
        return stalled.stream().allMatch(CompletableFuture::isCancelled);
    }

    @Override
    public <T> HttpResponse<T> send(HttpRequest request, BodyHandler<T> handler)
            throws IOException, InterruptedException {
        CompletableFuture<HttpResponse<T>> answer = sendAsync(request, handler);
        try {
            return answer.get(LONGEST_WAIT.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            answer.cancel(true);
            throw interrupted;
        } catch (ExecutionException failed) {
            switch (failed.getCause()) {
                case IOException io -> throw io;
                case InterruptedException interrupted -> throw interrupted;
                case RuntimeException unchecked -> throw unchecked;
                case Throwable other -> throw new IOException(other);
            }
        } catch (TimeoutException tooLong) {
            throw new IllegalStateException("A synchronous request stalled; give the request a window.", tooLong);
        }
    }

    @Override
    public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, BodyHandler<T> handler) {
        String body = bodyOf(request);
        Step step;
        synchronized (this) {
            attempts.add(request);
            sentBodies.add(body);
        }
        try {
            step = play.stepFor(request, body);
        } catch (IOException | InterruptedException | RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
        step.before().run();
        return switch (step) {
            case Answering answering -> {
                BodySubscriber<T> subscriber = handler.apply(info(answering.status(), answering.headers()));
                subscriber.onSubscribe(new NothingToCancel());
                subscriber.onNext(List.of(ByteBuffer.wrap(answering.body())));
                subscriber.onComplete();
                yield subscriber.getBody().toCompletableFuture().thenApply(read -> new FakeResponse<>(request,
                        answering.status(), headers(answering.headers()), read));
            }
            case Failing failing -> CompletableFuture.failedFuture(failing.failure());
            case BreakingBody breaking -> {
                BodySubscriber<T> subscriber = handler.apply(info(breaking.status(), breaking.headers()));
                subscriber.onSubscribe(new NothingToCancel());
                subscriber.onError(breaking.failure());
                yield CompletableFuture.failedFuture(breaking.failure());
            }
            case Stalling ignored -> {
                CompletableFuture<HttpResponse<T>> never = new CompletableFuture<>();
                stalled.add(never);
                yield never;
            }
        };
    }

    @Override
    public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, BodyHandler<T> handler,
                                                            HttpResponse.PushPromiseHandler<T> pushPromiseHandler) {
        return sendAsync(request, handler);
    }

    private static String bodyOf(HttpRequest request) {
        if (request.bodyPublisher().isEmpty()) {
            return "";
        }
        CompletableFuture<String> body = new CompletableFuture<>();
        request.bodyPublisher().get().subscribe(new Flow.Subscriber<>() {
            private final List<byte[]> parts = new ArrayList<>();

            @Override
            public void onSubscribe(Flow.Subscription subscription) {
                subscription.request(Long.MAX_VALUE);
            }

            @Override
            public void onNext(ByteBuffer item) {
                byte[] part = new byte[item.remaining()];
                item.get(part);
                parts.add(part);
            }

            @Override
            public void onError(Throwable throwable) {
                body.completeExceptionally(throwable);
            }

            @Override
            public void onComplete() {
                StringBuilder all = new StringBuilder();
                parts.forEach(part -> all.append(new String(part, StandardCharsets.UTF_8)));
                body.complete(all.toString());
            }
        });
        return body.orTimeout(LONGEST_WAIT.toMillis(), TimeUnit.MILLISECONDS).join();
    }

    private static HttpHeaders headers(Map<String, List<String>> headers) {
        return HttpHeaders.of(headers, (name, value) -> true);
    }

    private static ResponseInfo info(int status, Map<String, List<String>> headers) {
        return new ResponseInfo() {
            @Override
            public int statusCode() {
                return status;
            }

            @Override
            public HttpHeaders headers() {
                return FakeHttpClient.headers(headers);
            }

            @Override
            public Version version() {
                return Version.HTTP_1_1;
            }
        };
    }

    private static final class NothingToCancel implements Flow.Subscription {

        @Override
        public void request(long n) {
        }

        @Override
        public void cancel() {
        }
    }

    private record FakeResponse<T>(HttpRequest request, int statusCode, HttpHeaders headers, T body)
            implements HttpResponse<T> {

        @Override
        public Optional<HttpResponse<T>> previousResponse() {
            return Optional.empty();
        }

        @Override
        public Optional<SSLSession> sslSession() {
            return Optional.empty();
        }

        @Override
        public URI uri() {
            return request.uri();
        }

        @Override
        public Version version() {
            return Version.HTTP_1_1;
        }
    }

    @Override
    public Optional<CookieHandler> cookieHandler() {
        return Optional.empty();
    }

    @Override
    public Optional<Duration> connectTimeout() {
        return Optional.empty();
    }

    @Override
    public Redirect followRedirects() {
        return Redirect.NEVER;
    }

    @Override
    public Optional<ProxySelector> proxy() {
        return Optional.empty();
    }

    @Override
    public SSLContext sslContext() {
        throw new UnsupportedOperationException("The fake HttpClient has no TLS.");
    }

    @Override
    public SSLParameters sslParameters() {
        return new SSLParameters();
    }

    @Override
    public Optional<Authenticator> authenticator() {
        return Optional.empty();
    }

    @Override
    public Version version() {
        return Version.HTTP_1_1;
    }

    @Override
    public Optional<Executor> executor() {
        return Optional.empty();
    }
}
