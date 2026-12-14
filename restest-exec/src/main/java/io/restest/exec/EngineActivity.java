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
package io.restest.exec;

import io.restest.core.exec.EngineStatistics;
import java.time.Duration;
import java.util.function.LongSupplier;

/**
 * Counts the requests of an engine, their total response time, the most in flight at once, and its
 * idle time: the time with none in flight, from construction to the snapshot. Of the idle time, the
 * part before the turn the rate gives the next request is counted apart.
 */
final class EngineActivity {

    // Readings are compared by subtraction, as System.nanoTime asks, because of overflow.
    private final LongSupplier nanoTime;
    private final long startedAtNanos;
    private final LongSupplier nextTurnNanos;

    private int inFlight;
    private int peakConcurrency;
    private long idleNanos;
    private long idleSinceNanos;
    private long requestsSent;
    private long totalResponseNanos;
    private long idleKeepingToTheRateNanos;
    private long latestTurnNanos;

    /**
     * @param nextTurnNanos when the next request may take a slot under the rate, on the same clock,
     *     read as each request starts; a moment already past without a rate
     */
    EngineActivity(LongSupplier nanoTime, LongSupplier nextTurnNanos) {
        this.nanoTime = nanoTime;
        this.nextTurnNanos = nextTurnNanos;
        this.startedAtNanos = nanoTime.getAsLong();
        this.idleSinceNanos = startedAtNanos;
        this.latestTurnNanos = startedAtNanos;
    }

    synchronized void requestStarted() {
        long now = nanoTime.getAsLong();
        if (inFlight == 0) {
            idleNanos += now - idleSinceNanos;
            idleKeepingToTheRateNanos += idleBeforeTurnNanos(now);
        }
        long turn = nextTurnNanos.getAsLong();
        if (turn - latestTurnNanos > 0) {
            latestTurnNanos = turn;
        }
        inFlight++;
        peakConcurrency = Math.max(peakConcurrency, inFlight);
    }

    private long idleBeforeTurnNanos(long untilNanos) {
        long end = untilNanos - latestTurnNanos < 0 ? untilNanos : latestTurnNanos;
        return Math.max(0, end - idleSinceNanos);
    }

    synchronized void requestFinished(Duration elapsed) {
        requestsSent++;
        totalResponseNanos += Math.max(0, elapsed.toNanos());
        inFlight--;
        if (inFlight == 0) {
            idleSinceNanos = nanoTime.getAsLong();
        }
    }

    /**
     * Counts a request that never reached the network as sent, with no response time, so that a run
     * that could send nothing does not report zero requests.
     */
    synchronized void requestNeverSent() {
        requestsSent++;
    }

    synchronized EngineStatistics snapshot(int concurrencyLimit) {
        long now = nanoTime.getAsLong();
        long wallNanos = now - startedAtNanos;
        long totalIdleNanos = idleNanos + (inFlight == 0 ? now - idleSinceNanos : 0);
        long totalRateIdleNanos =
                idleKeepingToTheRateNanos + (inFlight == 0 ? idleBeforeTurnNanos(now) : 0);
        return new EngineStatistics(requestsSent, Duration.ofNanos(wallNanos),
                Duration.ofNanos(totalIdleNanos), Duration.ofNanos(totalResponseNanos),
                peakConcurrency, concurrencyLimit, Duration.ofNanos(totalRateIdleNanos));
    }
}
