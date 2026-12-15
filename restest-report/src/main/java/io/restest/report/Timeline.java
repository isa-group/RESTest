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
package io.restest.report;

import io.restest.core.event.RunEvent;
import io.restest.core.execution.Interaction;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * What came back in each equal slice, or interval, of the time a run was given, by class of status
 * code.
 *
 * <p>A slice is the time given over {@code mostIntervals}, rounded up to a whole millisecond. A
 * reply counts in the slice its request was sent in, or in the nearest slice when it was sent
 * outside them; a reply heard before the run's start is announced is in none. {@link #intervals()}
 * gives every slice that began before the run ended, and at least up to the last a reply counts
 * in. The fields are plain: one thread delivers every event.
 */
final class Timeline {

    private final int mostIntervals;

    private Instant startedAt;
    private Duration budget = Duration.ZERO;
    private Duration interval = Duration.ZERO;
    private final List<SortedMap<String, Integer>> slices = new ArrayList<>();
    private int lastCounted = -1;

    private Instant endedAt;
    private Duration elapsed = Duration.ZERO;

    /**
     * A timeline for one run.
     *
     * @param mostIntervals the most slices the time is cut into, at least one
     */
    Timeline(int mostIntervals) {
        this.mostIntervals = mostIntervals;
    }

    /** Takes note of one event; those not about the run's time are ignored. */
    void on(RunEvent event) {
        switch (event) {
            case RunEvent.RunStarted started -> {
                // Only the first start counts: another would move the slices already counted.
                if (startedAt == null) {
                    begin(started.at(), started.budget());
                }
            }
            case RunEvent.InteractionCompleted completed -> count(completed.interaction());
            case RunEvent.RunFinished finished -> {
                endedAt = finished.at();
                elapsed = finished.elapsed();
            }
            case RunEvent.OperationSkipped ignored -> {
            }
            case RunEvent.OperationSetAside ignored -> {
            }
            case RunEvent.DocumentRead ignored -> {
            }
            case RunEvent.DictionaryRead ignored -> {
            }
            case RunEvent.DictionaryRefused ignored -> {
            }
            case RunEvent.TestCasePlanned ignored -> {
            }
            case RunEvent.FaultFound ignored -> {
            }
            case RunEvent.ReplyNotJudged ignored -> {
            }
            case RunEvent.PhaseStarted ignored -> {
            }
            case RunEvent.PhaseFinished ignored -> {
            }
        }
    }

    private void begin(Instant at, Duration given) {
        // In milliseconds: Duration.toNanos() overflows for a time given of more than about 292
        // years.
        long millis = Math.max(1, given.toMillis());
        long length = Math.ceilDiv(millis, mostIntervals);
        long intervals = Math.ceilDiv(millis, length);
        startedAt = at;
        budget = given;
        interval = Duration.ofMillis(length);
        for (int slice = 0; slice < intervals; slice++) {
            slices.add(new TreeMap<>());
        }
    }

    private void count(Interaction interaction) {
        if (startedAt == null) {
            // No slice exists until the run's start is announced.
            return;
        }
        long since = Duration.between(startedAt, interaction.sentAt()).toMillis();
        int slice = (int) Math.min(slices.size() - 1, Math.max(0, since) / interval.toMillis());
        slices.get(slice).merge(StatusClass.of(interaction), 1, Integer::sum);
        lastCounted = Math.max(lastCounted, slice);
    }

    /**
     * When the first slice begins. For a run whose start was not announced, its end less its
     * elapsed time, or the epoch before it ends.
     */
    Instant startedAt() {
        if (startedAt != null) {
            return startedAt;
        }
        return endedAt == null ? Instant.EPOCH : endedAt.minus(elapsed);
    }

    /** How long the run was given; zero until its start is announced. */
    Duration budget() {
        return budget;
    }

    /** How long each slice is; zero until the run's start is announced. */
    Duration interval() {
        return interval;
    }

    /**
     * What came back in each slice shown, from the first, by class of status code; a slice with
     * nothing in it is an empty map, and there are no slices until the run's start is announced.
     */
    List<SortedMap<String, Integer>> intervals() {
        if (startedAt == null) {
            return List.of();
        }
        Duration ran = endedAt == null || endedAt.isBefore(startedAt)
                ? Duration.ZERO : Duration.between(startedAt, endedAt);
        // A slice began before the run ended if its start is earlier to the nanosecond, so a part
        // of a millisecond counts as one.
        long ranFor = ran.toMillis() + (ran.toNanosPart() % 1_000_000 == 0 ? 0 : 1);
        int began = (int) Math.min(slices.size(), Math.ceilDiv(ranFor, interval.toMillis()));
        return slices.subList(0, Math.max(began, lastCounted + 1)).stream()
                .<SortedMap<String, Integer>>map(TreeMap::new)
                .toList();
    }
}
