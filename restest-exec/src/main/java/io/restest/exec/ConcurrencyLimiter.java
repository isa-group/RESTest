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

import io.restest.core.exec.EngineSettings;
import java.time.Duration;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.LongSupplier;

/**
 * Gives a request a slot only while fewer requests than the limit hold one. The limit starts at
 * the initial concurrency of the settings and stays between their minimum and maximum. A failure
 * reported to {@link #observe} halves it. An answer slower than {@code slowdownFactor} times the
 * running average of earlier answers lowers it by one. Otherwise it grows by one if every slot has
 * been in use at once since the limit last changed or a hold began.
 *
 * <p>A hold sets the limit to the minimum and gives no slot until it ends. A configured rate sets
 * the least time between two requests taking a slot. A request waiting for either holds no slot.
 */
final class ConcurrencyLimiter {

    // About 73 years: beyond any run, and far enough below Long.MAX_VALUE that deadlines built
    // from it still compare by subtraction.
    private static final Duration LONGEST_HOLD = Duration.ofNanos(Long.MAX_VALUE / 4);

    private static final double WEIGHT_OF_ONE_ANSWER = 0.2;

    private final ReentrantLock lock = new ReentrantLock();
    private final Condition slotFreed = lock.newCondition();
    // Requests waiting for their turn wait here, so that the single signal of release() never
    // wakes one of them instead of a request waiting for a slot.
    private final Condition turnComes = lock.newCondition();
    // Readings are compared by subtraction, as System.nanoTime asks, because of overflow.
    private final LongSupplier nanoTime;
    private final int minimum;
    private final int maximum;
    private final double slowdownFactor;
    private final long nanosBetweenRequests;

    private int limit;
    private int inFlight;
    private boolean ranOutOfSlots;
    private double usualResponseNanos;
    private boolean held;
    private long heldUntilNanos;
    private boolean closed;
    private boolean dropHeldOrEarly;
    // Volatile because nextTurnNanos() reads it without the lock.
    private volatile long nextTurnNanos;
    private int waitingToGo;

    ConcurrencyLimiter(EngineSettings settings) {
        this(settings, System::nanoTime);
    }

    ConcurrencyLimiter(EngineSettings settings, LongSupplier nanoTime) {
        this.nanoTime = nanoTime;
        this.minimum = settings.minConcurrency();
        this.maximum = settings.maxConcurrency();
        this.slowdownFactor = settings.slowdownFactor();
        this.limit = settings.initialConcurrency();
        this.nanosBetweenRequests =
                settings.timeBetweenRequests().map(Duration::toNanos).orElse(0L);
        this.nextTurnNanos = nanoTime.getAsLong();
    }

    /**
     * Counts a request for {@link #untilItsTurn} until its {@link #acquire} returns or throws, or
     * {@link #notGoing} is called. Called on the thread that hands the request over, so that the
     * next {@code untilItsTurn} there counts it.
     */
    void handedOver() {
        if (nanosBetweenRequests == 0) {
            return;
        }
        lock.lock();
        try {
            waitingToGo++;
        } finally {
            lock.unlock();
        }
    }

    void notGoing() {
        if (nanosBetweenRequests == 0) {
            return;
        }
        lock.lock();
        try {
            waitingToGo--;
        } finally {
            lock.unlock();
        }
    }

    /**
     * When the rate lets the next request take a slot, as a reading of the clock; without a rate,
     * the moment of construction.
     */
    long nextTurnNanos() {
        return nextTurnNanos;
    }

    /**
     * The wait until the next turn, plus one turn for each request counted by {@link #handedOver};
     * zero without a rate. A hold and the wait for a free slot are not included.
     */
    Duration untilItsTurn() {
        if (nanosBetweenRequests == 0) {
            return Duration.ZERO;
        }
        lock.lock();
        try {
            long untilTheNext = Math.max(0, nextTurnNanos - nanoTime.getAsLong());
            long longest = LONGEST_HOLD.toNanos();
            long theOthers = Math.min(waitingToGo, longest / nanosBetweenRequests)
                    * nanosBetweenRequests;
            return Duration.ofNanos(Math.min(longest, untilTheNext + theOthers));
        } finally {
            lock.unlock();
        }
    }

    /**
     * Waits until a slot can be taken, and takes it; {@link #release} gives it back.
     *
     * @return false, with no slot, once {@link #close} is called, or once {@link #dropWhatIsHeld}
     *     is called and a hold or a turn would make the request wait
     */
    boolean acquire() throws InterruptedException {
        lock.lock();
        try {
            while (!closed) {
                long now = held || nanosBetweenRequests > 0 ? nanoTime.getAsLong() : 0;
                long left = held ? heldUntilNanos - now : 0;
                if (left > 0) {
                    if (dropHeldOrEarly) {
                        return false;
                    }
                    slotFreed.awaitNanos(left);
                    continue;
                }
                held = false;
                long untilTheTurn = nanosBetweenRequests > 0 ? nextTurnNanos - now : 0;
                if (untilTheTurn > 0) {
                    if (dropHeldOrEarly) {
                        return false;
                    }
                    // Several may wake at once; the lock, not their order of arrival, decides
                    // which takes the turn.
                    turnComes.awaitNanos(untilTheTurn);
                    continue;
                }
                if (inFlight >= limit) {
                    ranOutOfSlots = true;
                    slotFreed.await();
                } else {
                    inFlight++;
                    if (inFlight == limit) {
                        ranOutOfSlots = true;
                    }
                    if (nanosBetweenRequests > 0) {
                        // From now, not from the turn that was due, so that a quiet spell is not
                        // made up for with a burst.
                        nextTurnNanos = now + nanosBetweenRequests;
                    }
                    return true;
                }
            }
            return false;
        } finally {
            if (nanosBetweenRequests > 0) {
                waitingToGo--;
            }
            lock.unlock();
        }
    }

    /**
     * Gives no slot until {@code howLong} from now or the end of a hold in force, whichever is
     * later, and sets the limit to the minimum.
     */
    void holdFor(Duration howLong) {
        long nanos = howLong.isNegative() ? 0
                : (howLong.compareTo(LONGEST_HOLD) > 0 ? LONGEST_HOLD : howLong).toNanos();
        lock.lock();
        try {
            long until = nanoTime.getAsLong() + nanos;
            if (!held || until - heldUntilNanos > 0) {
                heldUntilNanos = until;
            }
            held = true;
            limit = minimum;
            ranOutOfSlots = false;
            // Requests waiting for a slot wake and wait for the hold instead.
            slotFreed.signalAll();
        } finally {
            lock.unlock();
        }
    }

    /**
     * From now on, a request that a hold or a turn would make wait gets no slot. A request waiting
     * only for a free slot still waits for one.
     */
    void dropWhatIsHeld() {
        lock.lock();
        try {
            dropHeldOrEarly = true;
            slotFreed.signalAll();
            turnComes.signalAll();
        } finally {
            lock.unlock();
        }
    }

    /** From now on, {@link #acquire} returns false, for requests already waiting too. */
    void close() {
        lock.lock();
        try {
            closed = true;
            slotFreed.signalAll();
            turnComes.signalAll();
        } finally {
            lock.unlock();
        }
    }

    void release() {
        lock.lock();
        try {
            inFlight--;
            slotFreed.signal();
        } finally {
            lock.unlock();
        }
    }

    void observe(long responseNanos, boolean failed) {
        lock.lock();
        try {
            int before = limit;
            if (failed) {
                limit = Math.max(minimum, limit / 2);
            } else {
                boolean struggling = usualResponseNanos > 0
                        && responseNanos > usualResponseNanos * slowdownFactor;
                usualResponseNanos = usualResponseNanos == 0
                        ? responseNanos
                        : usualResponseNanos * (1 - WEIGHT_OF_ONE_ANSWER)
                                + responseNanos * WEIGHT_OF_ONE_ANSWER;
                if (struggling) {
                    limit = Math.max(minimum, limit - 1);
                } else if (ranOutOfSlots && limit < maximum) {
                    limit = limit + 1;
                }
            }
            if (limit != before) {
                ranOutOfSlots = false;
            }
            if (limit > before) {
                slotFreed.signalAll();
            }
        } finally {
            lock.unlock();
        }
    }

    int limit() {
        lock.lock();
        try {
            return limit;
        } finally {
            lock.unlock();
        }
    }
}
