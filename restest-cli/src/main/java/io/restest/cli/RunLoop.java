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
import io.restest.core.event.RunEvent;
import io.restest.core.event.Unauthorized;
import io.restest.core.event.Waited;
import io.restest.core.exec.HttpEngine;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.TestCase;
import io.restest.core.json.JsonException;
import io.restest.core.model.Operation;
import io.restest.gen.RequestBuilder;
import io.restest.gen.Scheduler;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Spends a run's time. It asks the {@link Scheduler} what to send until the time is up, and sends
 * each request without waiting for the answers before it while fewer than
 * {@link Limits#workAhead()} wait for one; between the stages of the opening lap it waits for the
 * stage's answers, up to a limit. Each answer is dealt with on the thread it arrives on, whatever
 * the order. The loop stops early at {@link Limits#mostRequests()}, after a first ordinary round
 * whose every turn failed to build its request, at the end of a round once as many requests as
 * may be in flight went unanswered and none had been answered, and when its {@link Watchers} stop
 * it. A request that waited past the deadline is not sent. The loop then waits for the answers
 * still owed, up to a limit; an answer that comes later is not announced, and counts as still owed.
 */
final class RunLoop {

    private static final Duration CATCH_UP_PAUSE = Duration.ofMillis(5);

    // The longest the loop waits before it looks again for a stop from outside, and the most a
    // round with a request that could not be built is sat out.
    private static final Duration LOOK_AGAIN_AFTER = Duration.ofMillis(50);

    private RunLoop() {
    }

    /**
     * What the loop did with the time. Each request settled is {@code answered}, with a
     * well-formed reply, or unanswered. Unanswered too are those {@code lost}, for which the engine
     * failed or gave back nothing; {@code firstLoss} is the first such failure.
     * {@code noReplyInTime} counts the others that got no reply on an open connection before the
     * engine stopped waiting. {@code passes} leave out the opening lap. {@code stillOwed} were not
     * settled when the loop stopped waiting, and {@code cutShort} says the run was stopped from
     * outside by then. {@code refusedLap} is present when the loop stopped because the API refused
     * its opening lap, and {@code waited} empty when the run does not wait when told to.
     */
    record Outcome(long sent, long answered, long noReplyInTime, long notGenerated,
            long notAssembled, long passes, long stillOwed, long lost,
            Optional<Throwable> firstLoss, boolean cutShort, Optional<Unauthorized> refusedLap,
            Optional<Waited> waited) {

        Outcome {
            Objects.requireNonNull(firstLoss, "firstLoss");
            Objects.requireNonNull(refusedLap, "refusedLap");
            Objects.requireNonNull(waited, "waited");
        }

        /** Whether requests went out and none was answered before the loop stopped listening. */
        boolean nothingAnswered() {
            return sent > 0 && answered == 0;
        }

        /** Whether nothing was sent, and some test case could not be generated or assembled. */
        boolean nothingCouldBeBuilt() {
            return sent == 0 && notGenerated + notAssembled > 0;
        }
    }

    /**
     * Runs the loop on the calling thread, the only one that asks {@code scheduler} what to do, and
     * returns once the loop has stopped waiting for answers.
     *
     * @param clock the run's, by which the deadline is counted and every wait is made
     * @throws IllegalArgumentException if {@code limits.mostRequests()} is less than 1
     */
    static Outcome run(Scheduler scheduler, String baseUrl, Limits limits, Watchers watchers,
            HttpEngine engine, EventStream events, WaitingClock clock) {
        Objects.requireNonNull(scheduler, "scheduler");
        Objects.requireNonNull(baseUrl, "baseUrl");
        if (limits.mostRequests() < 1) {
            throw new IllegalArgumentException("a run that may send no request at all tests "
                    + "nothing: " + limits.mostRequests());
        }
        Objects.requireNonNull(limits.stragglerTimeout(), "stragglerTimeout");
        Objects.requireNonNull(limits.interruptGrace(), "interruptGrace");
        Objects.requireNonNull(watchers, "watchers");
        Objects.requireNonNull(engine, "engine");
        Objects.requireNonNull(events, "events");
        Objects.requireNonNull(clock, "clock");
        Deciding deciding = new Deciding(scheduler, baseUrl, limits, watchers, engine, events,
                clock);
        try {
            deciding.decideUntilItStops();
        } catch (Throwable broken) {
            // The run goes on to say it is over, so what arrives from here on is not announced.
            deciding.answers.stopListening();
            throw broken;
        } finally {
            // However the deciding ended: a first round still going is announced as cut short, and
            // no wait that begins from here on is counted.
            scheduler.stop();
            watchers.waits().stoppedSending();
        }

        // Requests a hold or the rate still keeps in the engine are given up, not sent late.
        engine.dropWhatIsHeld();
        // Stopping ends new requests, not the answers to those sent. They are evidence, and
        // without them the stored run would disagree with the number of requests sent.
        waitForStragglers(deciding.slots, limits.workAhead(),
                clock.instant().plus(limits.stragglerTimeout()), limits.interruptGrace(),
                watchers.stop(), clock);
        long settled = deciding.answers.stopListening();
        // Asked only now, so that a stop during that wait counts.
        boolean cutShort = watchers.stop().asked();
        return new Outcome(deciding.sent, deciding.answers.answered(),
                deciding.answers.noReplyInTime(), deciding.notGenerated, deciding.notAssembled,
                deciding.passes, deciding.sent - settled, deciding.answers.lost(),
                deciding.answers.firstLoss(), cutShort, deciding.refused,
                watchers.waits().summary());
    }

    /**
     * What bounds a run of the loop.
     *
     * @param workAhead how many requests may wait for an answer at once
     * @param announcementsAllowedToPileUp how many announcements may wait for the reports before
     *     the loop pauses for them
     * @param mostRequests how many requests it may send; {@link Long#MAX_VALUE} for no limit
     * @param stragglerTimeout how long it waits for the answers still owed once it stops sending
     * @param interruptGrace how long after a stop from outside it still waits for them, if that
     *     ends sooner
     */
    record Limits(int workAhead, int announcementsAllowedToPileUp, long mostRequests,
            Duration stragglerTimeout, Duration interruptGrace) {
    }

    /** What ends a run before its time or holds its requests back, each reading the run's clock. */
    record Watchers(StopFromOutside stop, RefusedOpeningLap lap, ToldToWait waits) {

        Watchers {
            Objects.requireNonNull(stop, "stop");
            Objects.requireNonNull(lap, "lap");
            Objects.requireNonNull(waits, "waits");
        }
    }

    // Does what the scheduler says. Its counts sent, notGenerated, notAssembled, passes,
    // turnsSentOrSkipped and sentInThisStage, its flags and refused are touched by the loop's
    // thread only. The threads of the answers use only shared and the semaphore of the stage.
    private static final class Deciding {

        private final Scheduler scheduler;
        private final String baseUrl;
        private final Limits limits;
        private final Watchers watchers;
        private final HttpEngine engine;
        private final EventStream events;
        private final WaitingClock clock;
        private final Instant deadline;

        // One permit for each request that may wait for an answer.
        private final Semaphore slots;
        private final Answers answers = new Answers();
        private final SharedWithAnswers shared;

        private long sent;
        private long notGenerated;
        private long notAssembled;
        private long passes;

        // Turns of the ordinary rounds that sent a request or were skipped: an operation is
        // skipped only once a request of it was answered with a wait.
        private long turnsSentOrSkipped;

        private boolean sentThisPass;
        private boolean skippedThisPass;
        private boolean unbuiltThisPass;

        // One permit for each answer to a request of the current stage of the opening lap.
        private Semaphore stageAnswered = new Semaphore(0);
        private int sentInThisStage;

        // Present only when the loop stops because of it: a lap that settles while the run waits
        // for its last answers did not stop the run.
        private Optional<Unauthorized> refused = Optional.empty();

        Deciding(Scheduler scheduler, String baseUrl, Limits limits, Watchers watchers,
                HttpEngine engine, EventStream events, WaitingClock clock) {
            this.scheduler = scheduler;
            this.baseUrl = baseUrl;
            this.limits = limits;
            this.watchers = watchers;
            this.engine = engine;
            this.events = events;
            this.clock = clock;
            this.deadline = scheduler.deadline();
            this.slots = new Semaphore(limits.workAhead());
            this.shared = new SharedWithAnswers(slots, answers, events, scheduler, watchers, engine,
                    clock);
        }

        void decideUntilItStops() {
            boolean goesOn = true;
            while (goesOn && !watchers.stop().asked()) {
                // finishPass and sendOrSkip answer whether the run goes on.
                goesOn = switch (scheduler.next()) {
                    case Scheduler.Instruction.TimeIsUp ignored -> false;
                    case Scheduler.Instruction.WaitForTheAnswers waiting -> {
                        finishStage(waiting);
                        yield true;
                    }
                    case Scheduler.Instruction.EndOfAPass end -> finishPass(end);
                    case Scheduler.Instruction.Send turn -> sendOrSkip(turn);
                };
            }
        }

        private void finishStage(Scheduler.Instruction.WaitForTheAnswers waiting) {
            waitForTheStage(stageAnswered, sentInThisStage, waiting.atMost(), events,
                    watchers.stop(), clock);
            // A new one, so that an answer too late for its stage does not count for the next.
            stageAnswered = new Semaphore(0);
            sentInThisStage = 0;
        }

        private boolean finishPass(Scheduler.Instruction.EndOfAPass end) {
            if (!end.ofTheOpeningLap()) {
                passes++;
                // Every ordinary turn so far failed to build its request.
                if (turnsSentOrSkipped == 0) {
                    return false;
                }
            }
            // As many as may be in flight, so that one unlucky moment does not end the run.
            if (answers.nothingIsThere(limits.workAhead())) {
                return false;
            }
            if (end.ofTheOpeningLap()) {
                watchers.lap().lapIsOver();
                if (recordRefusal()) {
                    return false;
                }
            }
            if (!sentThisPass && skippedThisPass) {
                sitOutARound();
            }
            sentThisPass = false;
            skippedThisPass = false;
            unbuiltThisPass = false;
            return true;
        }

        // Until the soonest wait is over, since a round before then would skip the same operations
        // again; after a request that could not be built, LOOK_AGAIN_AFTER at most, since the next
        // may be built.
        private void sitOutARound() {
            Optional<Instant> soonest = watchers.waits().soonestEnd();
            if (soonest.isPresent()) {
                Instant shortly = clock.instant().plus(LOOK_AGAIN_AFTER);
                sitOut(unbuiltThisPass && shortly.isBefore(soonest.get())
                        ? shortly : soonest.get(), deadline, watchers.stop(), engine,
                        watchers.waits(), clock);
            }
        }

        private boolean sendOrSkip(Scheduler.Instruction.Send turn) {
            // An ordinary turn means that the lap is over, or that the run has none.
            if (!turn.inTheOpeningLap()) {
                watchers.lap().lapIsOver();
            }
            // The refusal before the size, so that a refused run that reaches its size says so.
            if (recordRefusal() || sent >= limits.mostRequests()) {
                return false;
            }
            if (!waitToSend()) {
                return false;
            }
            // Asked only once there is room: the answer that made it may be the one asking to wait.
            if (watchers.waits().ownWaitAllowsSending(turn.operation().id())) {
                buildAndSend(turn);
            } else {
                skip(turn);
            }
            return true;
        }

        // Whether a request may go, once there is room for it and nothing holds it up. After a
        // quiet or the wait for the rate, everything is asked again: asking for room is what ends
        // this at the deadline.
        private boolean waitToSend() {
            while (waitForRoom(slots, deadline, watchers.stop(), clock)) {
                // The answer that made room may be the last one of the opening lap.
                if (recordRefusal()) {
                    return false;
                }
                waitWhileReportsLag(events, deadline,
                        limits.announcementsAllowedToPileUp(), watchers.stop(), clock);
                if (watchers.stop().asked()) {
                    return false;
                }
                Optional<Instant> quiet = watchers.waits().wholeApiWaitsUntil();
                if (quiet.isPresent()) {
                    sitOut(quiet.get(), deadline, watchers.stop(), engine, watchers.waits(),
                            clock);
                    continue;
                }
                // The rate is waited for here, not inside the engine, so that a request is built
                // from what is known when it goes. The engine counts this idle time itself.
                Duration untilItsTurn = engine.untilItsTurn();
                if (!untilItsTurn.isPositive()) {
                    // The deadline may have passed during the waits above.
                    return clock.instant().isBefore(deadline);
                }
                sleepUntil(clock.instant().plus(untilItsTurn), deadline, watchers.stop(), clock);
            }
            return false;
        }

        // A step of a series is handed back as not built, so that its series goes on or ends.
        private void skip(Scheduler.Instruction.Send turn) {
            scheduler.notSent(turn);
            skippedThisPass = true;
            if (!turn.inTheOpeningLap()) {
                turnsSentOrSkipped++;
            }
        }

        private void buildAndSend(Scheduler.Instruction.Send turn) {
            Optional<TestCase> testCase = scheduler.testCaseFor(turn);
            HttpRequestRecord request = testCase
                    .map(planned -> assemble(turn.operation(), planned, baseUrl))
                    .orElse(null);
            if (request == null) {
                unbuiltThisPass = true;
                if (testCase.isEmpty()) {
                    notGenerated++;
                } else {
                    notAssembled++;
                    // A step nothing came back to, so that its series goes on without it or ends.
                    scheduler.heard(testCase.get(), Optional.empty());
                }
                return;
            }
            events.publish(new RunEvent.TestCasePlanned(clock.instant(), testCase.get()));
            boolean inTheLap = turn.inTheOpeningLap();
            takeSlot();
            send(shared, testCase.get(), request, inTheLap ? stageAnswered : null, inTheLap);
            sent++;
            sentThisPass = true;
            if (inTheLap) {
                sentInThisStage++;
            } else {
                turnsSentOrSkipped++;
            }
        }

        private void takeSlot() {
            if (!slots.tryAcquire()) {
                throw new IllegalStateException("no room for a request, although there was room "
                        + "when it was asked for and only this thread takes it");
            }
        }

        // Keeps the refusal as the reason the run ends, so whoever gets true stops the run.
        private boolean recordRefusal() {
            refused = watchers.lap().refused();
            return refused.isPresent();
        }
    }

    // What the loop shares with the threads of the answers: objects that fields of Deciding hold
    // too. send and announce are static, so these threads see these objects, not Deciding itself.
    private record SharedWithAnswers(Semaphore slots, Answers answers, EventStream events,
            Scheduler scheduler, Watchers watchers, HttpEngine engine, WaitingClock clock) {
    }

    // Each answer is dealt with as soon as it arrives, whatever the order of the requests, so that
    // one slow operation does not hold up the others. stageAnswered is the stage's semaphore when
    // the request is sent, null outside the opening lap.
    private static void send(SharedWithAnswers shared, TestCase testCase, HttpRequestRecord request,
            Semaphore stageAnswered, boolean inTheLap) {
        if (inTheLap) {
            shared.watchers().lap().sentInTheLap();
        }
        try {
            shared.engine().sendAsync(testCase, request).whenComplete((interaction, wentWrong) -> {
                // First, before the slot and the stage are given back, so that the loop, when
                // either lets it go on, already knows what this request brought to the lap.
                shared.watchers().lap().settled(wentWrong != null || interaction == null
                        ? Optional.empty() : interaction.statusCode(), inTheLap);
                try {
                    shared.answers().ifStillListening(() -> {
                        if (wentWrong != null || interaction == null) {
                            shared.answers().recordLost(wentWrong);
                        } else {
                            announce(interaction, shared.answers(), shared.events(),
                                    shared.clock());
                        }
                    });
                    // Before the slot is given back: unless the announcement threw, the loop this
                    // slot lets go on already knows the wait this answer asks for, and the engine
                    // holds what it has at once.
                    if (interaction != null) {
                        Optional<Duration> hold = shared.watchers().waits().settled(
                                testCase.operation(), interaction);
                        if (hold.isPresent()) {
                            shared.engine().holdFor(hold.get());
                        }
                    }
                } finally {
                    try {
                        // Before the slot is given back, so that the next step of a series is ready
                        // when the loop next asks what to send; in a finally, so that no series
                        // waits for ever on an announcement that failed.
                        if (testCase.sequence().isPresent()) {
                            shared.scheduler().heard(testCase, Optional.ofNullable(interaction));
                        }
                    } finally {
                        shared.slots().release();
                        // After the announcement, never before: whoever waits on the stage waits to
                        // know that what came back is on its way to every listener.
                        if (stageAnswered != null) {
                            stageAnswered.release();
                        }
                    }
                }
            });
        } catch (RuntimeException couldNotEvenBeStarted) {
            shared.watchers().lap().settled(Optional.empty(), inTheLap);
            shared.slots().release();
            if (stageAnswered != null) {
                stageAnswered.release();
            }
            throw couldNotEvenBeStarted;
        }
    }

    private static void announce(Interaction interaction, Answers answers, EventStream events,
            WaitingClock clock) {
        answers.record(interaction);
        events.publish(new RunEvent.InteractionCompleted(clock.instant(), interaction));
    }

    // Null when the test case cannot become a request, such as for a value no address or header
    // can carry, or one JSON cannot write. buildAndSend counts it and goes on to the next turn.
    private static HttpRequestRecord assemble(Operation operation, TestCase testCase,
            String baseUrl) {
        try {
            return RequestBuilder.build(operation, testCase, baseUrl);
        } catch (IllegalArgumentException | JsonException cannotBeSent) {
            return null;
        }
    }

    // Waits for the answers to the requests of the stage, then for the listeners to hear them: the
    // next stage is built from what the listeners of the generator have heard. Both share the
    // limit. The idle time of the second is the tool's own, not quiet the API asked for.
    private static void waitForTheStage(Semaphore stageAnswered, int sentInThisStage, Duration atMost,
            EventStream events, StopFromOutside stop, WaitingClock clock) {
        // The monotonic reading, not the wall clock, which may be set meanwhile. It goes round
        // rather than overflows, so the time left is the end less now, however far off the end is.
        long giveUpAt = clock.nanoTime() + WaitingClock.nanosIn(atMost);
        try {
            while (!clock.tryAcquire(stageAnswered, sentInThisStage,
                    aLookAtMost(giveUpAt - clock.nanoTime()))) {
                if (stop.asked() || clock.nanoTime() - giveUpAt >= 0) {
                    return;
                }
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return;
        }
        long left;
        while (!stop.asked() && (left = giveUpAt - clock.nanoTime()) > 0) {
            if (clock.awaitDelivery(events, aLookAtMost(left))) {
                return;
            }
        }
    }

    // Waits for room for a request, until the deadline or a stop from outside. The slot is given
    // back at once, since the loop takes it only when the request goes. tryAcquire, since it waits
    // for an answer to free a slot; availablePermits() would only look.
    private static boolean waitForRoom(Semaphore slots, Instant deadline, StopFromOutside stop,
            WaitingClock clock) {
        while (!stop.asked()) {
            Duration left = Duration.between(clock.instant(), deadline);
            if (left.isNegative() || left.isZero()) {
                return false;
            }
            try {
                if (clock.tryAcquire(slots, 1, aLookAtMost(left))) {
                    slots.release();
                    return true;
                }
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }

    // A stop may come during the wait, so each look works out the end again: the grace counts from
    // the stop, and never makes the wait longer.
    private static void waitForStragglers(Semaphore slots, int workAhead,
            Instant giveUpAt, Duration interruptGrace, StopFromOutside stop, WaitingClock clock) {
        while (true) {
            Instant until = stop.askedAt().map(stoppedAt -> stoppedAt.plus(interruptGrace))
                    .filter(sooner -> sooner.isBefore(giveUpAt))
                    .orElse(giveUpAt);
            Duration left = Duration.between(clock.instant(), until);
            if (left.isNegative() || left.isZero()) {
                return;
            }
            try {
                if (clock.tryAcquire(slots, workAhead, aLookAtMost(left))) {
                    return;
                }
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    // Tells the waits how much of the sleep was idle: quiet the API asked for, not the tool's.
    private static void sitOut(Instant until, Instant deadline, StopFromOutside stop,
            HttpEngine engine, ToldToWait waits, WaitingClock clock) {
        Duration idleBefore = engine.statistics().idle();
        try {
            sleepUntil(until, deadline, stop, clock);
        } finally {
            waits.idleWhileWaiting(engine.statistics().idle().minus(idleBefore));
        }
    }

    private static void sleepUntil(Instant until, Instant deadline, StopFromOutside stop,
            WaitingClock clock) {
        Instant end = until.isBefore(deadline) ? until : deadline;
        try {
            Duration left;
            while (!stop.asked()
                    && (left = Duration.between(clock.instant(), end)).isPositive()) {
                clock.sleep(aLookAtMost(left));
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }

    private static Duration aLookAtMost(long nanosLeft) {
        return aLookAtMost(Duration.ofNanos(nanosLeft));
    }

    // A deadline may be centuries away, longer than a long can count in nanoseconds.
    private static Duration aLookAtMost(Duration left) {
        if (left.isNegative()) {
            return Duration.ZERO;
        }
        return left.compareTo(LOOK_AGAIN_AFTER) < 0 ? left : LOOK_AGAIN_AFTER;
    }

    private static void waitWhileReportsLag(EventStream events, Instant deadline,
            int allowedToPileUp, StopFromOutside stop, WaitingClock clock) {
        while (events.undelivered() > allowedToPileUp
                && clock.instant().isBefore(deadline) && !stop.asked()) {
            try {
                clock.sleep(CATCH_UP_PAUSE);
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    // Counts the answers, from whichever thread each arrives on. A request RESTest lost counts
    // apart, and as unanswered too, so that a run that loses every request stops as early as one
    // whose address answers nothing.
    private static final class Answers {

        private final AtomicLong answered = new AtomicLong();
        private final AtomicLong unanswered = new AtomicLong();
        private final AtomicLong noReplyInTime = new AtomicLong();
        private final AtomicLong lost = new AtomicLong();
        private final AtomicReference<Throwable> firstLoss = new AtomicReference<>();

        // Read-locked while an answer is counted and announced, write-locked to stop listening: an
        // answer announced after that would reach the stored run and not the report.
        private final ReadWriteLock listening = new ReentrantReadWriteLock();
        private boolean stoppedListening;

        /** Deals with an answer that has just arrived, unless the loop has stopped listening. */
        void ifStillListening(Runnable dealWithIt) {
            listening.readLock().lock();
            try {
                if (!stoppedListening) {
                    dealWithIt.run();
                }
            } finally {
                listening.readLock().unlock();
            }
        }

        /** Stops listening once the answers being dealt with are done; returns how many settled. */
        long stopListening() {
            listening.writeLock().lock();
            try {
                stoppedListening = true;
                return answered.get() + unanswered.get();
            } finally {
                listening.writeLock().unlock();
            }
        }

        void record(Interaction interaction) {
            if (interaction.isAnswered()) {
                answered.incrementAndGet();
            } else {
                unanswered.incrementAndGet();
                if (interaction.isReplyTimeout()) {
                    noReplyInTime.incrementAndGet();
                }
            }
        }

        /** A request RESTest lost: the engine failed, with {@code wentWrong} when it threw. */
        void recordLost(Throwable wentWrong) {
            if (wentWrong != null) {
                // The failure itself: the CompletionException around it says only that it was
                // asynchronous.
                Throwable failure = wentWrong instanceof CompletionException wrapped
                        && wrapped.getCause() != null ? wrapped.getCause() : wentWrong;
                firstLoss.compareAndSet(null, failure);
            }
            lost.incrementAndGet();
            unanswered.incrementAndGet();
        }

        long answered() {
            return answered.get();
        }

        long noReplyInTime() {
            return noReplyInTime.get();
        }

        long lost() {
            return lost.get();
        }

        Optional<Throwable> firstLoss() {
            return Optional.ofNullable(firstLoss.get());
        }

        /**
         * Whether at least {@code evidenceNeeded} requests went unanswered and none was answered:
         * nothing at the address answers, or RESTest loses every request.
         */
        boolean nothingIsThere(int evidenceNeeded) {
            return answered.get() == 0 && unanswered.get() >= evidenceNeeded;
        }
    }
}
