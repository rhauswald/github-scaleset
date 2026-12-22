package io.github.rhauswald.scalesets.github;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandler;
import java.net.http.HttpResponse.BodySubscriber;
import java.net.http.HttpResponse.BodySubscribers;
import java.net.http.HttpResponse.ResponseInfo;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

// Makes one attempt of a request through the program's HttpClient and reads the whole body, within a window when one
// is given. Keeps the status and headers of an answer whose body failed to arrive, as the Go client does.
final class Attempts {

    private final HttpClient http;
    private final Clock clock;

    Attempts(HttpClient http, Clock clock) {
        this.http = http;
        this.clock = clock;
    }

    MadeAttempt make(HttpRequest request, int number, Optional<Duration> window) throws InterruptedException {
        HeadOfTheAnswer head = new HeadOfTheAnswer();
        try {
            HttpResponse<byte[]> response = window.isEmpty() ? http.send(request, head) : within(request, head,
                    window.get());
            byte[] body = response.body() == null ? new byte[0] : response.body();
            return new MadeAttempt(request, Attempt.answered(request, number, clock.instant(), response.statusCode(),
                    response.headers(), body), body);
        } catch (IOException failure) {
            ResponseInfo info = head.info;
            return new MadeAttempt(request, info == null ? Attempt.failed(request, number, clock.instant(), failure)
                    : Attempt.answeredWithoutBody(request, number, clock.instant(), info.statusCode(),
                            info.headers(), failure), new byte[0]);
        }
    }

    // A JDK publisher made from a byte array or a string, or from an iterable, file or stream supplier, can be sent
    // again; one adapted from a Flow.Publisher cannot be known to. A publisher of the program's own is assumed to be
    // replayable.
    static boolean replayable(HttpRequest request) {
        return request.bodyPublisher()
                .map(publisher -> !publisher.getClass().getName().endsWith("RequestPublishers$PublisherAdapter"))
                .orElse(true);
    }

    private HttpResponse<byte[]> within(HttpRequest request, HeadOfTheAnswer head, Duration window)
            throws IOException, InterruptedException {
        CompletableFuture<HttpResponse<byte[]>> answer = http.sendAsync(request, head);
        try {
            return answer.get(nanos(window), TimeUnit.NANOSECONDS);
        } catch (TimeoutException late) {
            answer.cancel(true);
            throw new AttemptRanOutOfTimeException(window);
        } catch (InterruptedException interrupted) {
            answer.cancel(true);
            throw interrupted;
        } catch (ExecutionException failed) {
            Throwable cause = failed.getCause();
            while (cause instanceof CompletionException && cause.getCause() != null) {
                cause = cause.getCause();
            }
            throw cause instanceof IOException io ? io : new IOException("The attempt failed.", cause);
        }
    }

    private static long nanos(Duration window) {
        try {
            return Math.max(1, window.toNanos());
        } catch (ArithmeticException tooLong) {
            return Long.MAX_VALUE;
        }
    }

    // Reads the body into bytes and remembers the status and headers that came before it.
    private static final class HeadOfTheAnswer implements BodyHandler<byte[]> {

        private volatile ResponseInfo info;

        @Override
        public BodySubscriber<byte[]> apply(ResponseInfo responseInfo) {
            info = responseInfo;
            return BodySubscribers.ofByteArray();
        }
    }
}
