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
import java.util.Comparator;
import java.util.PriorityQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;

/**
 * A clock whose time moves only while a thread waits through it: to the next thing due, which that
 * thread then runs, or to the end of the wait. In a test of the loop that thread is the loop's.
 *
 * <p>The listeners hear the events of a run on a thread of their own. The time does not move until
 * they have heard every event, or one of them waits for the time with {@link #holdListenerFor}.
 */
final class MovedClock implements WaitingClock {

    private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");

    // The reading goes round 100 ms after the start, as a real one may at any moment.
    private static final long FIRST_READING = Long.MAX_VALUE - Duration.ofMillis(100).toNanos();

    private static final int READINGS_ALLOWED = 1_000_000;

    // How far closing the events may move the time, for the listeners to finish.
    private static final Duration CLOSING_LIMIT = Duration.ofMinutes(1);

    private record Due(Duration at, long order, Runnable what) {
    }

    private final Duration patience;
    private final PriorityQueue<Due> due =
            new PriorityQueue<>(Comparator.comparing(Due::at).thenComparing(Due::order));
    private Duration passed = Duration.ZERO;
    private Duration hourMovedBy = Duration.ZERO;
    private long nextOrder;
    private int readings;

    // The events of the run; null while none is going.
    private volatile EventStream events;

    // Whether the clock hears them too, as it does from its first wait on: each one it hears wakes
    // the thread that waits for the listeners.
    private boolean subscribed;
    private boolean signalled;

    // Null while no listener is held.
    private volatile CountDownLatch heldListener;
    private volatile boolean holdsNoMore;

    MovedClock() {
        this(Duration.ofSeconds(10));
    }

    /** Takes how long, in real time, the listeners may take before the test fails. */
    MovedClock(Duration patience) {
        this.patience = patience;
    }

    @Override
    public synchronized Instant instant() {
        countAReading();
        return START.plus(passed).plus(hourMovedBy);
    }

    @Override
    public synchronized long nanoTime() {
        countAReading();
        return FIRST_READING + passed.toNanos();
    }

    @Override
    public void sleep(Duration length) throws InterruptedException {
        Duration end = passed().plus(length);
        waitForTheListeners();
        while (moveOn(end)) {
            // Each turn runs one thing due.
        }
    }

    @Override
    public boolean tryAcquire(Semaphore semaphore, int permits, Duration atMost)
            throws InterruptedException {
        Duration end = passed().plus(atMost);
        waitForTheListeners();
        while (!semaphore.tryAcquire(permits)) {
            if (!moveOn(end)) {
                return false;
            }
        }
        return true;
    }

    /** Waits for what is announced during the wait too, which the real one does not. */
    @Override
    public boolean awaitDelivery(EventStream stream, Duration atMost) {
        try {
            Duration end = passed().plus(atMost);
            waitForTheListeners();
            while (stream.undelivered() > 0) {
                if (!moveOn(end)) {
                    return false;
                }
            }
            return true;
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** How long the time has run, whatever the hour says. */
    synchronized Duration passed() {
        return passed;
    }

    synchronized void moveTheHourBy(Duration change) {
        hourMovedBy = hourMovedBy.plus(change);
    }

    synchronized void after(Duration length, Runnable what) {
        due.add(new Due(passed.plus(length), nextOrder++, what));
    }

    /** Holds the listener that calls it until this clock has moved that far. One at a time. */
    void holdListenerFor(Duration length) {
        if (holdsNoMore || !length.isPositive()) {
            return;
        }
        CountDownLatch over = new CountDownLatch(1);
        after(length, () -> {
            heldListener = null;
            over.countDown();
        });
        heldListener = over;
        signal();
        try {
            over.await();
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }

    /** Opens the events of a run, whose listeners the time waits for until they are closed. */
    OpenEvents openEvents() {
        EventStream opened = new EventStream();
        events = opened;
        subscribed = false;
        return new OpenEvents(opened);
    }

    /** The events of a run on this clock. */
    final class OpenEvents implements AutoCloseable {

        private final EventStream stream;

        private OpenEvents(EventStream stream) {
            this.stream = stream;
        }

        EventStream stream() {
            return stream;
        }

        /**
         * Closes the events once every listener has finished, moving the time for those that wait.
         *
         * @throws AssertionError if a listener still waits a minute later, by this clock
         */
        @Override
        public void close() {
            boolean finished = awaitDelivery(stream, CLOSING_LIMIT);
            CountDownLatch over = heldListener;
            if (over != null) {
                holdsNoMore = true;
                over.countDown();
            }
            stream.close();
            events = null;
            if (!finished) {
                throw new AssertionError("a listener still waited when the events were closed");
            }
        }
    }

    // Runs the next thing due by the end, with the time at its moment. With none, moves the time to
    // the end and answers false. The lock is free meanwhile, for the listeners to read the time.
    private boolean moveOn(Duration end) throws InterruptedException {
        Due next;
        synchronized (this) {
            next = due.peek();
            boolean isDue = next != null && next.at().compareTo(end) <= 0;
            moveTo(isDue ? next.at() : end);
            if (!isDue) {
                return false;
            }
            due.poll();
        }
        next.what().run();
        waitForTheListeners();
        return true;
    }

    // A wait of no length, or of less, leaves the time where it is.
    private void moveTo(Duration moment) {
        if (moment.compareTo(passed) > 0) {
            passed = moment;
            readings = 0;
        }
    }

    private void countAReading() {
        readings++;
        if (readings > READINGS_ALLOWED) {
            throw new AssertionError("the time was read " + READINGS_ALLOWED
                    + " times and did not move: the loop goes round without waiting");
        }
    }

    private void waitForTheListeners() throws InterruptedException {
        if (Thread.interrupted()) {
            throw new InterruptedException();
        }
        if (events != null && !subscribed) {
            subscribed = true;
            events.subscribe(event -> signal());
        }
        long giveUpAt = System.nanoTime() + patience.toNanos();
        while (!listenersAreDone()) {
            if (System.nanoTime() - giveUpAt >= 0) {
                throw new AssertionError("a listener was busy for " + patience + " of real time");
            }
            synchronized (this) {
                if (!signalled) {
                    wait(1);
                }
                signalled = false;
            }
            // The signal comes before the event counts as delivered.
            for (int i = 0; i < 1_000 && !listenersAreDone(); i++) {
                Thread.onSpinWait();
            }
        }
    }

    private boolean listenersAreDone() {
        EventStream heard = events;
        return heard == null || heard.undelivered() == 0 || heldListener != null;
    }

    private synchronized void signal() {
        signalled = true;
        notifyAll();
    }
}
