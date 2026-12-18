/*
 * Copyright 2026 ISA Research Group, Universidad de Sevilla.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.restest.core.exec;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

/**
 * How an {@link HttpEngine} sends requests. {@link io.restest.core.settings.SettingKey} says what
 * each setting does.
 *
 * <p>{@code callTimeout} covers a request from connecting to the last byte of its reply, so no
 * other timeout may be longer. {@code readTimeout} starts again at each read, so it does not limit
 * how long a whole reply takes.
 *
 * <p>{@code initialConcurrency} must be in the range from {@code minConcurrency} to
 * {@code maxConcurrency}. {@code mostRequestsPerMinute} applies only with {@code limitTheRate}.
 */
public record EngineSettings(
        Duration connectTimeout,
        Duration readTimeout,
        Duration writeTimeout,
        Duration callTimeout,
        int minConcurrency,
        int initialConcurrency,
        int maxConcurrency,
        boolean limitTheRate,
        int mostRequestsPerMinute,
        double slowdownFactor,
        long maxRetainedResponseBytes,
        boolean followRedirects,
        String userAgent) {

    /** The longest a timeout may be: the HTTP engine counts its milliseconds in an {@code int}. */
    public static final Duration LONGEST_WAIT = Duration.ofMillis(Integer.MAX_VALUE);

    private static final long ONE_MINUTE_IN_NANOS = Duration.ofMinutes(1).toNanos();

    public static final long DEFAULT_MAX_RETAINED_RESPONSE_BYTES = 1024L * 1024L;

    private static final EngineSettings DEFAULTS = new EngineSettings(
            Duration.ofSeconds(10),
            Duration.ofSeconds(30),
            Duration.ofSeconds(10),
            // Twice the longest of the three above, as Settings works it out when nobody gives it.
            Duration.ofSeconds(60),
            1,
            4,
            16,
            false,
            600,
            // A value nearer 1 would lower the concurrency for ordinary differences in speed.
            2.0,
            DEFAULT_MAX_RETAINED_RESPONSE_BYTES,
            // Off, because following a redirection would hide it from the checks and the reports.
            false,
            "RESTest/2.0");

    public EngineSettings {
        // callTimeout before the waits: those nobody gave are shortened to it, and at zero they
        // would be refused in its place.
        checkPositive(callTimeout, "callTimeout");
        checkPositive(connectTimeout, "connectTimeout");
        checkPositive(readTimeout, "readTimeout");
        checkPositive(writeTimeout, "writeTimeout");
        // callTimeout after the waits: worked out from one that is too long, it is too long as
        // well, and the refusal has to name the wait.
        checkEngineWaitLimit(connectTimeout, "connectTimeout");
        checkEngineWaitLimit(readTimeout, "readTimeout");
        checkEngineWaitLimit(writeTimeout, "writeTimeout");
        checkEngineWaitLimit(callTimeout, "callTimeout");
        checkCallTimeoutBound(connectTimeout, "connectTimeout", callTimeout);
        checkCallTimeoutBound(readTimeout, "readTimeout", callTimeout);
        checkCallTimeoutBound(writeTimeout, "writeTimeout", callTimeout);
        Objects.requireNonNull(userAgent, "userAgent");
        if (minConcurrency < 1) {
            throw new IllegalArgumentException("minConcurrency must be at least 1, so that the "
                    + "engine always has a request in flight: " + minConcurrency);
        }
        if (maxConcurrency < minConcurrency) {
            throw new IllegalArgumentException("maxConcurrency (" + maxConcurrency + ") is below "
                    + "minConcurrency (" + minConcurrency + "), which leaves no room to send "
                    + "anything");
        }
        if (initialConcurrency < minConcurrency || initialConcurrency > maxConcurrency) {
            throw new IllegalArgumentException("initialConcurrency (" + initialConcurrency
                    + ") is outside the range the engine is allowed to use, " + minConcurrency
                    + " to " + maxConcurrency);
        }
        if (mostRequestsPerMinute < 1) {
            throw new IllegalArgumentException("mostRequestsPerMinute (" + mostRequestsPerMinute
                    + ") must be at least 1; to send without a rate, set "
                    + "engine.limitTheRate=false");
        }
        if (!(slowdownFactor > 1) || !Double.isFinite(slowdownFactor)) {
            // 1e400 arrives as infinity, which is over 1, and which Settings could not write out.
            throw new IllegalArgumentException("slowdownFactor must be greater than 1 and a number "
                    + "that can be written down: at 1 every answer slower than a running average "
                    + "of the API's recent answers would count as the API struggling, and the "
                    + "engine would never settle: " + slowdownFactor);
        }
        if (maxRetainedResponseBytes < 1) {
            throw new IllegalArgumentException("maxRetainedResponseBytes must be at least 1; an "
                    + "engine that keeps nothing of a reply has nothing to judge: "
                    + maxRetainedResponseBytes);
        }
        if (userAgent.isBlank()) {
            throw new IllegalArgumentException("the engine names itself in the User-Agent header, "
                    + "so that a person reading their access log can tell which traffic was ours");
        }
    }

    public static EngineSettings defaults() {
        return DEFAULTS;
    }

    public EngineSettings withConnectTimeout(Duration value) {
        return new EngineSettings(value, readTimeout, writeTimeout, callTimeout, minConcurrency,
                initialConcurrency, maxConcurrency, limitTheRate, mostRequestsPerMinute,
                slowdownFactor, maxRetainedResponseBytes, followRedirects, userAgent);
    }

    public EngineSettings withReadTimeout(Duration value) {
        return new EngineSettings(connectTimeout, value, writeTimeout, callTimeout, minConcurrency,
                initialConcurrency, maxConcurrency, limitTheRate, mostRequestsPerMinute,
                slowdownFactor, maxRetainedResponseBytes, followRedirects, userAgent);
    }

    public EngineSettings withWriteTimeout(Duration value) {
        return new EngineSettings(connectTimeout, readTimeout, value, callTimeout, minConcurrency,
                initialConcurrency, maxConcurrency, limitTheRate, mostRequestsPerMinute,
                slowdownFactor, maxRetainedResponseBytes, followRedirects, userAgent);
    }

    public EngineSettings withCallTimeout(Duration value) {
        return new EngineSettings(connectTimeout, readTimeout, writeTimeout, value, minConcurrency,
                initialConcurrency, maxConcurrency, limitTheRate, mostRequestsPerMinute,
                slowdownFactor, maxRetainedResponseBytes, followRedirects, userAgent);
    }

    public EngineSettings withConcurrency(int minimum, int initial, int maximum) {
        return new EngineSettings(connectTimeout, readTimeout, writeTimeout, callTimeout, minimum,
                initial, maximum, limitTheRate, mostRequestsPerMinute, slowdownFactor,
                maxRetainedResponseBytes, followRedirects, userAgent);
    }

    public EngineSettings withoutConcurrency() {
        return withConcurrency(1, 1, 1);
    }

    /** Also turns {@code limitTheRate} on. */
    public EngineSettings withMostRequestsPerMinute(int value) {
        return new EngineSettings(connectTimeout, readTimeout, writeTimeout, callTimeout,
                minConcurrency, initialConcurrency, maxConcurrency, true, value, slowdownFactor,
                maxRetainedResponseBytes, followRedirects, userAgent);
    }

    /**
     * The least time between two requests, or empty without a rate limit. Rounded up to a
     * nanosecond, so it is never less than a minute divided by {@code mostRequestsPerMinute}.
     */
    public Optional<Duration> timeBetweenRequests() {
        return limitTheRate
                ? Optional.of(Duration.ofNanos(
                        (ONE_MINUTE_IN_NANOS + mostRequestsPerMinute - 1) / mostRequestsPerMinute))
                : Optional.empty();
    }

    public EngineSettings withSlowdownFactor(double value) {
        return new EngineSettings(connectTimeout, readTimeout, writeTimeout, callTimeout,
                minConcurrency, initialConcurrency, maxConcurrency, limitTheRate,
                mostRequestsPerMinute, value, maxRetainedResponseBytes, followRedirects, userAgent);
    }

    public EngineSettings withMaxRetainedResponseBytes(long value) {
        return new EngineSettings(connectTimeout, readTimeout, writeTimeout, callTimeout,
                minConcurrency, initialConcurrency, maxConcurrency, limitTheRate,
                mostRequestsPerMinute, slowdownFactor, value, followRedirects, userAgent);
    }

    public EngineSettings withFollowRedirects(boolean value) {
        return new EngineSettings(connectTimeout, readTimeout, writeTimeout, callTimeout,
                minConcurrency, initialConcurrency, maxConcurrency, limitTheRate,
                mostRequestsPerMinute, slowdownFactor, maxRetainedResponseBytes, value, userAgent);
    }

    public EngineSettings withUserAgent(String value) {
        return new EngineSettings(connectTimeout, readTimeout, writeTimeout, callTimeout,
                minConcurrency, initialConcurrency, maxConcurrency, limitTheRate,
                mostRequestsPerMinute, slowdownFactor, maxRetainedResponseBytes, followRedirects,
                value);
    }

    private static void checkCallTimeoutBound(Duration value, String what, Duration callTimeout) {
        if (value.compareTo(callTimeout) > 0) {
            throw new IllegalArgumentException(what + " (" + written(value) + ") is longer than "
                    + "callTimeout (" + written(callTimeout) + "), the longest a whole request may "
                    + "take, so it could never be waited for; raise callTimeout as well");
        }
    }

    private static void checkEngineWaitLimit(Duration value, String what) {
        if (value.compareTo(LONGEST_WAIT) > 0) {
            throw new IllegalArgumentException(what + " (" + written(value)
                    + ") is longer than the " + "HTTP engine can wait, which is about 24 days");
        }
    }

    // LengthOfTime.written does the same from a millisecond up. A call would make a cycle: its
    // package uses this one.
    private static String written(Duration value) {
        long millis = value.toMillis();
        if (millis % 3_600_000 == 0) {
            return millis / 3_600_000 + "h";
        }
        if (millis % 60_000 == 0) {
            return millis / 60_000 + "m";
        }
        return millis % 1000 == 0 ? millis / 1000 + "s" : millis + "ms";
    }

    private static void checkPositive(Duration value, String what) {
        Objects.requireNonNull(value, what);
        if (value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException(what + " must be greater than zero, or the engine "
                    + "would give up before it started: " + value);
        }
    }
}
