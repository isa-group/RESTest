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
package io.restest.core.settings;

import java.time.Duration;
import java.util.Objects;

/**
 * How a run begins, how far ahead of the API it works, and when it waits or stops.
 * {@link SettingKey} says what each setting does.
 *
 * <p>A run stopped from outside has {@code interruptGrace}, then {@code interruptWritingGrace},
 * then {@code interruptLookingGrace}. Their sum has to fit in the time it has before it is killed,
 * such as the ten seconds of {@code docker stop}.
 *
 * <p>{@code stopWhenTheOpeningLapIsRefused} has no effect without {@code openingLap}, nor
 * {@code requestsBeforeStopping} without {@code stopAfterRequests}. {@code longestGuessedWait} may
 * not be under {@code firstGuessedWait}. With {@code waitWhenToldTo}, a second operation told to
 * wait while another still waits makes the whole run wait.
 */
public record ScheduleSettings(
        int workAheadFactor,
        int announcementsAllowedToPileUp,
        Duration stragglerGrace,
        Duration interruptGrace,
        boolean openingLap,
        Duration openingLapPatience,
        boolean stopAfterRequests,
        int requestsBeforeStopping,
        Duration interruptWritingGrace,
        Duration interruptLookingGrace,
        boolean stopWhenTheOpeningLapIsRefused,
        boolean waitWhenToldTo,
        Duration firstGuessedWait,
        Duration longestGuessedWait) {

    private static final ScheduleSettings DEFAULTS = new ScheduleSettings(2, 1_000,
            Duration.ofSeconds(10), Duration.ofSeconds(2), true, Duration.ofSeconds(2),
            false, 1_000, Duration.ofSeconds(5), Duration.ofSeconds(1), true, true,
            Duration.ofSeconds(1), Duration.ofSeconds(60));

    public ScheduleSettings {
        Objects.requireNonNull(stragglerGrace, "stragglerGrace");
        Objects.requireNonNull(interruptGrace, "interruptGrace");
        Objects.requireNonNull(openingLapPatience, "openingLapPatience");
        Objects.requireNonNull(interruptWritingGrace, "interruptWritingGrace");
        Objects.requireNonNull(interruptLookingGrace, "interruptLookingGrace");
        Objects.requireNonNull(firstGuessedWait, "firstGuessedWait");
        Objects.requireNonNull(longestGuessedWait, "longestGuessedWait");
        if (firstGuessedWait.isNegative() || firstGuessedWait.isZero()) {
            throw new IllegalArgumentException("firstGuessedWait must be longer than no time at "
                    + "all, or an API that asks the run to wait without saying for how long would "
                    + "be asked again at once: " + firstGuessedWait);
        }
        if (longestGuessedWait.compareTo(firstGuessedWait) < 0) {
            throw new IllegalArgumentException("longestGuessedWait (" + longestGuessedWait + ") is "
                    + "shorter than firstGuessedWait (" + firstGuessedWait + "), which the wait "
                    + "starts at and only ever doubles from");
        }
        if (requestsBeforeStopping < 1) {
            throw new IllegalArgumentException("requestsBeforeStopping must be at least 1, since a "
                    + "run that stops before its first request tests nothing: "
                    + requestsBeforeStopping);
        }
        if (interruptWritingGrace.isNegative()) {
            throw new IllegalArgumentException("interruptWritingGrace cannot be negative; zero "
                    + "means a run stopped from outside is given no time to write what it found: "
                    + interruptWritingGrace);
        }
        if (interruptLookingGrace.isNegative()) {
            throw new IllegalArgumentException("interruptLookingGrace cannot be negative; zero "
                    + "means the directory is never asked what it holds: " + interruptLookingGrace);
        }
        if (workAheadFactor < 1) {
            throw new IllegalArgumentException("workAheadFactor must be at least 1, since a run "
                    + "that may not work ahead of the engine at all leaves it idle between "
                    + "requests: " + workAheadFactor);
        }
        if (announcementsAllowedToPileUp < 1) {
            throw new IllegalArgumentException("announcementsAllowedToPileUp must be at least 1, "
                    + "or nothing could ever be announced: " + announcementsAllowedToPileUp);
        }
        if (stragglerGrace.isNegative()) {
            throw new IllegalArgumentException("stragglerGrace cannot be negative; zero means the "
                    + "run stops waiting the moment the time is up: " + stragglerGrace);
        }
        if (interruptGrace.isNegative()) {
            throw new IllegalArgumentException("interruptGrace cannot be negative; zero means a run "
                    + "stopped from outside stops waiting at once: " + interruptGrace);
        }
        if (openingLapPatience.isNegative()) {
            throw new IllegalArgumentException("openingLapPatience cannot be negative; zero means "
                    + "each stage of the opening lap goes on without waiting for the one before: "
                    + openingLapPatience);
        }
    }

    public static ScheduleSettings defaults() {
        return DEFAULTS;
    }
}
