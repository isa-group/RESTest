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

import io.restest.core.event.EventStream;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * The clock of a run: it tells the time, and {@link RunLoop} makes each timed wait through it.
 * Any thread may read the time. Only the thread of the loop waits.
 */
interface WaitingClock extends InstantSource {

    /** A reading in nanoseconds, as {@link System#nanoTime()}: only differences mean something. */
    long nanoTime();

    void sleep(Duration length) throws InterruptedException;

    /**
     * Takes the permits, as {@link Semaphore#tryAcquire(int, long, TimeUnit)} does. {@code atMost}
     * must fit in a {@code long} of nanoseconds.
     */
    boolean tryAcquire(Semaphore semaphore, int permits, Duration atMost)
            throws InterruptedException;

    /** Waits for the listeners, as {@link EventStream#awaitDelivery(Duration)} does. */
    boolean awaitDelivery(EventStream events, Duration atMost);

    /** The clock of the computer, whose waits stop the thread that calls them. */
    static WaitingClock system() {
        return new WaitingClock() {

            @Override
            public Instant instant() {
                return Instant.now();
            }

            @Override
            public long nanoTime() {
                return System.nanoTime();
            }

            @Override
            public void sleep(Duration length) throws InterruptedException {
                Thread.sleep(length);
            }

            @Override
            public boolean tryAcquire(Semaphore semaphore, int permits, Duration atMost)
                    throws InterruptedException {
                return semaphore.tryAcquire(permits, atMost.toNanos(), TimeUnit.NANOSECONDS);
            }

            @Override
            public boolean awaitDelivery(EventStream events, Duration atMost) {
                return events.awaitDelivery(atMost);
            }
        };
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
