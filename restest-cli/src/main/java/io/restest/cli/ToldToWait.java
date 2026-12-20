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

import io.restest.core.event.Waited;
import io.restest.core.execution.Interaction;
import io.restest.core.model.OperationId;
import io.restest.core.settings.ScheduleSettings;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Keeps the waits an API asks for with 429, or with 503 and a {@code Retry-After} that can be
 * read. The operation whose request drew the answer waits until the moment the header gives, read
 * by {@link RetryAfter}, or else for a guess. The guess doubles with each guessed wait, up to a
 * ceiling, and starts over once a request sent after the wait gets an answer that asks for none.
 * When a second operation is told to wait while another still waits, the whole API waits too, in
 * the same way. An answer to a request sent before its wait ended begins none, and can only move
 * the end of one still going later. Nothing heard once the run stops sending or its time is up
 * begins or moves a wait. Any thread may call it.
 */
final class ToldToWait {

    /** The hold {@link #settled} answers when the whole API waits to the end of the run. */
    static final Duration FOR_GOOD = Duration.ofSeconds(Long.MAX_VALUE);

    private final boolean waitWhenToldTo;
    private final Duration firstGuess;
    private final Duration longestGuess;
    private final Instant deadline;
    private final InstantSource clock;
    private final Object lock = new Object();

    // Read without the lock, so that until something is told to wait, an answer that asks for none
    // takes no lock.
    private volatile boolean everTold;

    // When the latest wait of all ends. Read without the lock: once it is past,
    // ownWaitAllowsSending, wholeApiWaitsUntil and soonestEnd take none.
    private volatile Instant latestEnd = Instant.MIN;

    // Everything below is read and written holding the lock.
    private final Map<OperationId, Waiting> operations = new LinkedHashMap<>();
    private final Waiting wholeApi;
    private Instant stoppedSendingAt;
    private Duration idle = Duration.ZERO;

    private ToldToWait(ScheduleSettings settings, Instant deadline, InstantSource clock) {
        Objects.requireNonNull(settings, "settings");
        this.waitWhenToldTo = settings.waitWhenToldTo();
        this.firstGuess = settings.firstGuessedWait();
        this.longestGuess = settings.longestGuessedWait();
        this.deadline = Objects.requireNonNull(deadline, "deadline");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.wholeApi = new Waiting(firstGuess);
    }

    /**
     * The waits of a run whose time is up at {@code deadline}, on {@code clock}, the run's. No wait
     * lasts beyond the deadline.
     *
     * @param settings whether the run waits when told to, and its first and longest guesses; a run
     *     that does not wait keeps no wait
     */
    static ToldToWait watching(ScheduleSettings settings, Instant deadline, InstantSource clock) {
        return new ToldToWait(settings, deadline, clock);
    }

    /**
     * A request for {@code operation} settled with {@code reply}.
     *
     * @return how long the HTTP engine must send nothing, when this began or lengthened a wait of
     *     the whole API that is still going; {@link #FOR_GOOD} when that wait lasts to the end of
     *     the run
     */
    Optional<Duration> settled(OperationId operation, Interaction reply) {
        if (!waitWhenToldTo) {
            return Optional.empty();
        }
        Optional<Integer> status = reply.statusCode();
        // A request that got no reply says nothing about waiting.
        if (status.isEmpty()) {
            return Optional.empty();
        }
        int code = status.get();
        Instant now = null;
        Optional<Instant> stated = Optional.empty();
        if (code == 429 || code == 503) {
            now = clock.instant();
            stated = RetryAfter.until(reply, now, deadline);
        }
        if (code != 429 && stated.isEmpty()) {
            answeredWithoutAWait(operation, reply);
            return Optional.empty();
        }
        Instant sentAt = reply.sentAt();
        // now is set: the status is 429, or 503 with a Retry-After that can be read.
        return toldToWait(operation, sentAt, now, stated);
    }

    private void answeredWithoutAWait(OperationId operation, Interaction reply) {
        if (everTold) {
            synchronized (lock) {
                Waiting waiting = operations.get(operation);
                if (waiting != null) {
                    waiting.answeredWithoutAWait(reply.sentAt());
                }
                wholeApi.answeredWithoutAWait(reply.sentAt());
            }
        }
    }

    private Optional<Duration> toldToWait(OperationId operation, Instant sentAt, Instant now,
            Optional<Instant> stated) {
        synchronized (lock) {
            // After the stop no wait counts, and from the deadline on one would end as it began.
            if (stoppedSendingAt != null || !now.isBefore(deadline)) {
                return Optional.empty();
            }
            everTold = true;
            Waiting waiting = operations.computeIfAbsent(operation, ignored ->
                    new Waiting(firstGuess));
            boolean began = beginOrExtend(waiting, sentAt, now, stated);
            Instant wholeApiUntil = wholeApi.until;
            if (began && anotherWaits(operation, now) || wholeApi.sentBeforeWaitEnd(sentAt)) {
                beginOrExtend(wholeApi, sentAt, now, stated);
            }
            latestEnd = later(later(latestEnd, waiting.until),
                    wholeApi.until == null ? Instant.MIN : wholeApi.until);
            if (Objects.equals(wholeApi.until, wholeApiUntil) || !wholeApi.waitsAt(now)) {
                return Optional.empty();
            }
            // Held for good, so that nothing held is sent once the run's time is up.
            return Optional.of(wholeApi.until.equals(deadline) ? FOR_GOOD
                    : Duration.between(now, wholeApi.until));
        }
    }

    /**
     * Whether {@code operation} has no wait of its own now. A call that answers no counts a turn of
     * it as skipped, so ask once per turn, after {@link #wholeApiWaitsUntil()}, which is about the
     * whole API.
     */
    boolean ownWaitAllowsSending(OperationId operation) {
        Instant now = clock.instant();
        if (!now.isBefore(latestEnd)) {
            return true;
        }
        synchronized (lock) {
            Waiting waiting = operations.get(operation);
            if (waiting == null || !waiting.waitsAt(now)) {
                return true;
            }
            waiting.turnsSkipped++;
            return false;
        }
    }

    /** Until when nothing at all may be sent, when the whole API is waiting now. */
    Optional<Instant> wholeApiWaitsUntil() {
        Instant now = clock.instant();
        if (!now.isBefore(latestEnd)) {
            return Optional.empty();
        }
        synchronized (lock) {
            return wholeApi.waitsAt(now) ? Optional.of(wholeApi.until) : Optional.empty();
        }
    }

    /** When the soonest wait still going ends, if any is. */
    Optional<Instant> soonestEnd() {
        Instant now = clock.instant();
        if (!now.isBefore(latestEnd)) {
            return Optional.empty();
        }
        synchronized (lock) {
            Instant soonest = wholeApi.waitsAt(now) ? wholeApi.until : null;
            for (Waiting waiting : operations.values()) {
                if (waiting.waitsAt(now) && (soonest == null || waiting.until.isBefore(soonest))) {
                    soonest = waiting.until;
                }
            }
            return Optional.ofNullable(soonest);
        }
    }

    /** Adds to the idle time spent waiting as the API asked; a negative time adds nothing. */
    void idleWhileWaiting(Duration idleTime) {
        synchronized (lock) {
            idle = idle.plus(idleTime.isNegative() ? Duration.ZERO : idleTime);
        }
    }

    /**
     * The run has stopped sending. Nothing heard from here on begins or moves a wait, and every
     * wait is counted up to this moment. Only the first call counts.
     */
    void stoppedSending() {
        synchronized (lock) {
            if (stoppedSendingAt == null) {
                stoppedSendingAt = clock.instant();
            }
        }
    }

    /**
     * Who was told to wait, how often and for how long, counted up to the moment the run stopped
     * sending, or up to now before that. Empty when the run does not wait when told to.
     */
    Optional<Waited> summary() {
        if (!waitWhenToldTo) {
            return Optional.empty();
        }
        synchronized (lock) {
            Instant end = stoppedSendingAt == null ? clock.instant() : stoppedSendingAt;
            List<Waited.ForOperation> each = new ArrayList<>();
            operations.forEach((operation, waiting) -> each.add(new Waited.ForOperation(operation,
                    waiting.times, waiting.timesStated, waiting.waited(end),
                    waiting.turnsSkipped)));
            return Optional.of(new Waited(idle,
                    new Waited.WholeApi(wholeApi.times, wholeApi.waited(end)), each));
        }
    }

    // Called holding the lock. Answers whether a wait began, rather than the latest one being
    // heard of again.
    private boolean beginOrExtend(Waiting waiting, Instant sentAt, Instant now,
            Optional<Instant> stated) {
        if (waiting.sentBeforeWaitEnd(sentAt)) {
            // Sent before the latest wait ended: it begins none, and a moment it states can only
            // move the end of a wait still going later.
            if (stated.isPresent() && waiting.waitsAt(now)) {
                waiting.until = later(waiting.until, stated.get());
            }
            return false;
        }
        if (stated.isPresent()) {
            waiting.begin(now, stated.get(), true);
        } else {
            waiting.begin(now, RetryAfter.after(now, waiting.guess, deadline), false);
            waiting.guess = waiting.guess.compareTo(longestGuess.dividedBy(2)) >= 0
                    ? longestGuess : waiting.guess.multipliedBy(2);
        }
        return true;
    }

    private boolean anotherWaits(OperationId operation, Instant now) {
        for (Map.Entry<OperationId, Waiting> each : operations.entrySet()) {
            if (!each.getKey().equals(operation) && each.getValue().waitsAt(now)) {
                return true;
            }
        }
        return false;
    }

    private static Instant later(Instant one, Instant other) {
        return other.isAfter(one) ? other : one;
    }

    // The waits of one operation, or of the whole API.
    private static final class Waiting {

        private final Duration firstGuess;
        private Duration guess;

        // The latest wait; both null until the first.
        private Instant began;
        private Instant until;

        private long times;
        private long timesStated;
        private long turnsSkipped;

        // The waits before the latest one, in all.
        private Duration waitedBefore = Duration.ZERO;

        private Waiting(Duration firstGuess) {
            this.firstGuess = firstGuess;
            this.guess = firstGuess;
        }

        private boolean waitsAt(Instant now) {
            return until != null && now.isBefore(until);
        }

        private boolean sentBeforeWaitEnd(Instant sentAt) {
            return until != null && sentAt.isBefore(until);
        }

        private void begin(Instant now, Instant end, boolean statedByTheApi) {
            if (began != null) {
                // A wait begins only once the one before is over, so that one is counted whole.
                waitedBefore = waitedBefore.plus(Duration.between(began, until));
            }
            began = now;
            until = end;
            times++;
            if (statedByTheApi) {
                timesStated++;
            }
        }

        // The guess starts over, unless the request went out before the latest wait ended.
        private void answeredWithoutAWait(Instant sentAt) {
            if (!sentBeforeWaitEnd(sentAt)) {
                guess = firstGuess;
            }
        }

        private Duration waited(Instant end) {
            if (began == null) {
                return Duration.ZERO;
            }
            Instant last = until.isBefore(end) ? until : end;
            return last.isAfter(began) ? waitedBefore.plus(Duration.between(began, last))
                    : waitedBefore;
        }
    }
}
