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
package io.restest.cli;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * What a run shares with the thread that hears a stop from outside. That thread calls
 * {@link #askAndWait}, {@link RunLoop} reads {@link #asked()}, and the run calls
 * {@link #wrappedUp()} once it has written what it will. A run asked to stop before
 * {@link #beginTesting()} does not begin. Each run has its own, so that two runs in one program
 * stop apart.
 */
final class StopFromOutside {

    /** How the wait for a stopped run ended. */
    enum Waited {

        /** The run had not begun testing, and will not. */
        NOTHING_BEGUN,

        /** The run wrapped up in time. */
        DONE,

        /** The time was up first, or the wait was interrupted. */
        NOT_DONE
    }

    private final InstantSource clock;
    private final AtomicReference<Instant> askedAt = new AtomicReference<>();
    private final CountDownLatch wrappedUp = new CountDownLatch(1);

    // Guarded by this object, which askAndWait holds while it asks: either the run begins and is
    // waited for, or the stop comes first and the run never begins.
    private boolean testing;

    /** Notes the moment of a stop by {@code clock}, the run's. */
    StopFromOutside(InstantSource clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** Asks the run to stop. Only the first call counts. */
    void ask() {
        askedAt.compareAndSet(null, clock.instant());
    }

    /**
     * Marks the run as testing, unless it was asked to stop first.
     *
     * @return whether it may begin; when not, it must leave its directory as it is
     */
    synchronized boolean beginTesting() {
        if (asked()) {
            return false;
        }
        testing = true;
        return true;
    }

    /** Whether the run was asked to stop before it began testing, which it then never does. */
    synchronized boolean stoppedBeforeTesting() {
        return asked() && !testing;
    }

    boolean asked() {
        return askedAt.get() != null;
    }

    Optional<Instant> askedAt() {
        return Optional.ofNullable(askedAt.get());
    }

    /** Says the run has written all it will, whether or not it was asked to stop. */
    void wrappedUp() {
        wrappedUp.countDown();
    }

    /**
     * Asks the run to stop and waits, for {@code atMost} at most, until it has wrapped up. A run
     * that had not begun testing is not waited for. A wait too long to count in nanoseconds is
     * waited as the longest one that can be.
     */
    Waited askAndWait(Duration atMost) {
        Objects.requireNonNull(atMost, "atMost");
        synchronized (this) {
            ask();
            if (!testing) {
                return Waited.NOTHING_BEGUN;
            }
        }
        try {
            return wrappedUp.await(nanosIn(atMost), TimeUnit.NANOSECONDS)
                    ? Waited.DONE : Waited.NOT_DONE;
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return Waited.NOT_DONE;
        }
    }

    /** In nanoseconds, 0 for a negative length and {@link Long#MAX_VALUE} for one too long. */
    static long nanosIn(Duration length) {
        if (length.isNegative()) {
            return 0;
        }
        try {
            return length.toNanos();
        } catch (ArithmeticException longerThanAnyWait) {
            return Long.MAX_VALUE;
        }
    }
}
