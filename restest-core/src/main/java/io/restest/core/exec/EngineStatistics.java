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

/**
 * What an engine has done from the moment it was built until this snapshot.
 *
 * <p>{@code idle} is the time with no request in flight. Waiting for a reply is not idle time. With
 * nothing in flight, waiting for a hold to end or for a turn under the rate limit is.
 *
 * @param requestsSent counts a request once it is over, even if it failed or never left
 * @param totalResponseTime can be more than {@code wallClock}, because requests overlap
 * @param concurrencyLimit the limit of requests in flight when the snapshot was taken
 * @param idleKeepingToTheRate the part of {@code idle} before the next turn under the rate limit
 */
public record EngineStatistics(
        long requestsSent,
        Duration wallClock,
        Duration idle,
        Duration totalResponseTime,
        int peakConcurrency,
        int concurrencyLimit,
        Duration idleKeepingToTheRate) {

    public EngineStatistics {
        checkNotNegative(wallClock, "wallClock");
        checkNotNegative(idle, "idle");
        checkNotNegative(totalResponseTime, "totalResponseTime");
        checkNotNegative(idleKeepingToTheRate, "idleKeepingToTheRate");
        if (requestsSent < 0) {
            throw new IllegalArgumentException("requestsSent cannot be negative: " + requestsSent);
        }
        if (peakConcurrency < 0) {
            throw new IllegalArgumentException(
                    "peakConcurrency cannot be negative: " + peakConcurrency);
        }
        if (concurrencyLimit < 0) {
            throw new IllegalArgumentException(
                    "concurrencyLimit cannot be negative: " + concurrencyLimit);
        }
        if (idle.compareTo(wallClock) > 0) {
            throw new IllegalArgumentException("idle time (" + idle + ") cannot exceed the wall "
                    + "clock (" + wallClock + "): it is part of it, not additional to it");
        }
        if (idleKeepingToTheRate.compareTo(idle) > 0) {
            throw new IllegalArgumentException("idle time kept to the rate ("
                    + idleKeepingToTheRate + ") cannot exceed the idle time (" + idle + "): it is "
                    + "part of it");
        }
    }

    /** Leaves {@code idleKeepingToTheRate} at zero, for an engine without a rate limit. */
    public EngineStatistics(long requestsSent, Duration wallClock, Duration idle,
            Duration totalResponseTime, int peakConcurrency, int concurrencyLimit) {
        this(requestsSent, wallClock, idle, totalResponseTime, peakConcurrency, concurrencyLimit,
                Duration.ZERO);
    }

    public static EngineStatistics none() {
        return new EngineStatistics(0, Duration.ZERO, Duration.ZERO, Duration.ZERO, 0, 0);
    }

    public Duration busy() {
        return wallClock.minus(idle);
    }

    /** Between 0 and 1, and 0 if no time has passed. */
    public double idleFraction() {
        long total = wallClock.toNanos();
        return total == 0 ? 0.0 : (double) idle.toNanos() / total;
    }

    /** Zero without requests. A request that never left counts as one that took no time. */
    public Duration meanResponseTime() {
        return requestsSent == 0 ? Duration.ZERO : totalResponseTime.dividedBy(requestsSent);
    }

    @Override
    public String toString() {
        return "EngineStatistics[" + requestsSent + " requests in " + wallClock + ", idle "
                + Math.round(idleFraction() * 100) + "%, mean response " + meanResponseTime()
                + ", peak concurrency " + peakConcurrency + ", limit " + concurrencyLimit + "]";
    }

    private static void checkNotNegative(Duration value, String what) {
        Objects.requireNonNull(value, what);
        if (value.isNegative()) {
            throw new IllegalArgumentException(what + " cannot be negative: " + value);
        }
    }
}
