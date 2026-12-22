package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.RateLimitedException.Kind;

import java.net.http.HttpHeaders;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

// Tells a rate-limited answer from others and reads GitHub's hints on when to come back (rateLimitFromResponse,
// parseRetryAfter, parseRateLimitReset and durationUntil of errors.go and http_client.go of the Go client).
final class RateLimits {

    static final String RETRY_AFTER = "Retry-After";
    static final String REMAINING = "X-RateLimit-Remaining";
    static final String RESET = "X-RateLimit-Reset";

    private static final Pattern SECONDARY = Pattern.compile("(?i)\\bsecondary rate\\b");
    private static final long LONGEST_SECONDS = Long.MAX_VALUE / 1_000_000_000L;
    // The three forms of an HTTP date (RFC 9110): IMF-fixdate, the obsolete RFC 850 form, and asctime.
    private static final List<DateTimeFormatter> HTTP_DATES = List.of(
            DateTimeFormatter.RFC_1123_DATE_TIME,
            DateTimeFormatter.ofPattern("EEEE, dd-MMM-yy HH:mm:ss zzz", Locale.US),
            DateTimeFormatter.ofPattern("EEE MMM ppd HH:mm:ss yyyy", Locale.US).withZone(ZoneOffset.UTC));

    private RateLimits() {
    }

    // What a rate limit is known to be: its kind, the wait GitHub asked for (zero when it gave none usable), and when
    // the limit's window starts again.
    record RateLimit(Kind kind, Duration retryAfter, Optional<Instant> reset) {
    }

    // A 429 is always a rate limit; a 403 is one with Retry-After, X-RateLimit-Remaining: 0, or a message about a
    // secondary rate limit. It is primary when the quota is spent and the message does not speak of a secondary
    // limit. The wait comes from Retry-After, else from X-RateLimit-Reset when the quota is spent.
    static Optional<RateLimit> of(int status, HttpHeaders headers, String message, Instant now) {
        boolean primary = headers.firstValue(REMAINING).filter("0"::equals).isPresent();
        boolean secondary = SECONDARY.matcher(message).find();
        Optional<String> retryAfter = headers.firstValue(RETRY_AFTER).filter(value -> !value.isEmpty());
        if (status != 429 && (status != 403 || !primary && !secondary && retryAfter.isEmpty())) {
            return Optional.empty();
        }
        Optional<Instant> reset = reset(headers.firstValue(RESET));
        Optional<Duration> wait = retryAfter(retryAfter, now);
        if (wait.isEmpty() && primary && reset.isPresent()) {
            wait = until(reset.get(), now);
        }
        return Optional.of(new RateLimit(primary && !secondary ? Kind.PRIMARY : Kind.SECONDARY,
                wait.orElse(Duration.ZERO), reset));
    }

    // A Retry-After in either form RFC 9110 allows: a number of seconds, or an HTTP date measured from now. Empty for
    // a value that cannot be used: empty or malformed, negative, too long for a duration in nanoseconds (as in Go), or
    // a date that has passed.
    static Optional<Duration> retryAfter(Optional<String> header, Instant now) {
        if (header.isEmpty() || header.get().isEmpty()) {
            return Optional.empty();
        }
        String value = header.get();
        try {
            long seconds = Long.parseLong(value);
            return seconds < 0 || seconds > LONGEST_SECONDS
                    ? Optional.empty() : Optional.of(Duration.ofSeconds(seconds));
        } catch (NumberFormatException notSeconds) {
            if (value.chars().allMatch(c -> c == '-' || c == '+' || Character.isDigit(c))) {
                return Optional.empty();
            }
        }
        for (DateTimeFormatter format : HTTP_DATES) {
            try {
                return until(ZonedDateTime.parse(value, format).toInstant(), now);
            } catch (DateTimeException notThisForm) {
                // The next form may fit.
            }
        }
        return Optional.empty();
    }

    // X-RateLimit-Reset, the reset time in UTC epoch seconds; empty for a missing or unusable value.
    static Optional<Instant> reset(Optional<String> header) {
        try {
            long seconds = Long.parseLong(header.orElse(""));
            return seconds <= 0 || seconds > Instant.MAX.getEpochSecond()
                    ? Optional.empty() : Optional.of(Instant.ofEpochSecond(seconds));
        } catch (NumberFormatException unusable) {
            return Optional.empty();
        }
    }

    // How long from now until when; empty when when has passed or the gap does not fit a duration in nanoseconds, the
    // limit of Go's time.Duration, so that a far-future date is not taken as a wait of centuries.
    static Optional<Duration> until(Instant when, Instant now) {
        Duration wait = Duration.between(now, when);
        if (wait.isNegative()) {
            return Optional.empty();
        }
        try {
            wait.toNanos();
            return Optional.of(wait);
        } catch (ArithmeticException tooLong) {
            return Optional.empty();
        }
    }
}
