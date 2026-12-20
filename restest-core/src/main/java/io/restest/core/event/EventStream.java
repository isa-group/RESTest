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
package io.restest.core.event;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.BlockingQueue;
import java.util.Queue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * The events of one run, delivered to its listeners on a platform thread of their own, so that
 * {@link #publish} never waits for a listener.
 *
 * <p>Listeners are told one event at a time, in the order of publishing, but for the events a
 * listener publishes on the thread that delivers, which come before the next event queued. A
 * listener that throws a {@link RuntimeException}, a {@link LinkageError} or a
 * {@link StackOverflowError} is counted in {@link #listenerFailures()}, and the others still hear
 * the event; what it did before it threw stands, the events it published included. Any other
 * {@link Error} ends the delivery for the rest of the run.
 */
public final class EventStream implements AutoCloseable {

    // How long close() waits for the listeners, so that one that never returns cannot hold a
    // finished run open; what is not delivered by then counts in undelivered().
    private static final Duration DRAIN_TIMEOUT = Duration.ofSeconds(30);

    private static final Object END = new Object();

    // Queued by awaitDelivery: once the deliverer takes it, every event queued before it has been
    // delivered, with every event the listeners published in reply.
    private record Checkpoint(CountDownLatch reached) {
    }

    private final BlockingQueue<Object> queued = new LinkedBlockingQueue<>();

    // What listeners publish while being told an event. Only the deliverer touches it, so it is not
    // synchronised.
    private final Queue<RunEvent> fromListeners = new ArrayDeque<>();
    private final List<RunListener> listeners = new CopyOnWriteArrayList<>();
    private final AtomicLong published = new AtomicLong();
    private final AtomicLong delivered = new AtomicLong();
    private final AtomicLong failures = new AtomicLong();
    private final AtomicBoolean closed = new AtomicBoolean();

    // Shared while publishing or queueing a checkpoint, exclusive while closing: no thread that
    // found the stream open queues anything after END, where it might never be delivered.
    private final ReadWriteLock ending = new ReentrantReadWriteLock();

    private final Thread deliverer;

    public EventStream() {
        // A platform thread: the work of the listeners holds the processor, and on a virtual thread
        // it would hold one of the carriers the virtual threads sending requests share; with one
        // processor, the requests would wait for the reports.
        this.deliverer = Thread.ofPlatform().daemon().name("restest-events")
                .start(this::deliverUntilEnd);
    }

    /**
     * Adds a listener, told of every event delivered from then on, one published earlier and still
     * queued included.
     *
     * @throws IllegalStateException if the stream is closed
     */
    public void subscribe(RunListener listener) {
        Objects.requireNonNull(listener, "listener");
        if (closed.get()) {
            throw new IllegalStateException(
                    "a run that has already finished has nothing left to listen to");
        }
        listeners.add(listener);
    }

    /**
     * Queues the event for the listeners, without waiting for them. On the thread that delivers, a
     * listener may still publish after {@link #close()}, so that a fault found in an event still
     * queued is delivered.
     *
     * @throws IllegalStateException if the stream is closed and the caller is not the thread that
     *     delivers
     */
    public void publish(RunEvent event) {
        Objects.requireNonNull(event, "event");
        if (Thread.currentThread() == deliverer) {
            published.incrementAndGet();
            fromListeners.add(event);
            return;
        }
        ending.readLock().lock();
        try {
            if (closed.get()) {
                throw new IllegalStateException("a run that has already finished cannot announce '"
                        + event.getClass().getSimpleName() + "'");
            }
            published.incrementAndGet();
            queued.add(event);
        } finally {
            ending.readLock().unlock();
        }
    }

    /** How many events have been published, those of listeners included. */
    public long published() {
        return published.get();
    }

    /** How many events have been handed to every listener. */
    public long delivered() {
        return delivered.get();
    }

    /** How many times a listener threw while being told an event, and delivery went on. */
    public long listenerFailures() {
        return failures.get();
    }

    /**
     * {@link #published()} less {@link #delivered()}, read one after the other: an event published
     * between the two reads is not counted, so the answer can be zero, or less, with an event still
     * to deliver.
     */
    public long undelivered() {
        return published.get() - delivered.get();
    }

    public boolean isClosed() {
        return closed.get();
    }

    /**
     * Waits, at most {@code atMost}, until every event published before the call has been
     * delivered, and every event the listeners published in reply to them; {@link #undelivered()}
     * can read zero while one of those is still to come. Once the stream is closed it does not
     * wait: it answers whether {@link #undelivered()} is zero.
     *
     * @return whether that happened in time; false when the wait is interrupted
     * @throws IllegalStateException if called on the thread that delivers, which would wait for
     *     itself
     */
    public boolean awaitDelivery(Duration atMost) {
        Objects.requireNonNull(atMost, "atMost");
        if (Thread.currentThread() == deliverer) {
            throw new IllegalStateException("a listener cannot wait for the listeners to catch up, "
                    + "because it is the one they would be waiting for");
        }
        Checkpoint checkpoint = new Checkpoint(new CountDownLatch(1));
        ending.readLock().lock();
        try {
            if (closed.get()) {
                return undelivered() == 0;
            }
            queued.add(checkpoint);
        } finally {
            ending.readLock().unlock();
        }
        try {
            return checkpoint.reached().await(nanosIn(atMost), TimeUnit.NANOSECONDS);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static long nanosIn(Duration length) {
        if (length.isNegative()) {
            return 0;
        }
        try {
            return length.toNanos();
        } catch (ArithmeticException longerThanAnyWait) {
            return Long.MAX_VALUE;
        }
    }

    /**
     * Refuses further events but those of listeners, and waits up to 30 seconds for the listeners
     * to be told what is queued; then interrupts the thread that delivers, if it still runs. A
     * second call does nothing. Called on the thread that delivers, it only refuses further events.
     */
    @Override
    public void close() {
        ending.writeLock().lock();
        try {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            queued.add(END);
        } finally {
            ending.writeLock().unlock();
        }
        if (Thread.currentThread() == deliverer) {
            return;
        }
        try {
            if (!deliverer.join(DRAIN_TIMEOUT)) {
                deliverer.interrupt();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void deliverUntilEnd() {
        while (true) {
            Object taken;
            try {
                taken = queued.take();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            if (taken == END) {
                if (queued.isEmpty()) {
                    return;
                }
                queued.add(END);
                continue;
            }
            if (taken instanceof Checkpoint checkpoint) {
                checkpoint.reached().countDown();
                continue;
            }
            deliver((RunEvent) taken);
        }
    }

    // Events a listener publishes while being told one are delivered before the next event queued:
    // a fault an oracle finds belongs beside its attempt, before the summary that counts it.
    private void deliver(RunEvent first) {
        Deque<RunEvent> pending = new ArrayDeque<>();
        pending.add(first);
        while (!pending.isEmpty()) {
            RunEvent event = pending.poll();
            for (RunListener listener : listeners) {
                try {
                    listener.on(event);
                } catch (RuntimeException | LinkageError | StackOverflowError broken) {
                    // A listener that breaks costs neither the run nor the other listeners.
                    // LinkageError: a listener whose library lacks a class; StackOverflowError: one
                    // that walks a value too deep. Any other Error still ends this thread.
                    failures.incrementAndGet();
                }
            }
            delivered.incrementAndGet();
            RunEvent inReply;
            while ((inReply = fromListeners.poll()) != null) {
                pending.add(inReply);
            }
        }
    }
}
