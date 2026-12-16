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
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Spends the time a run was given, asking the API one question after another until it runs out.
 *
 * <p>It goes round the operations it can test, over and over, until the deadline: an operation is
 * not tried once and then forgotten, because every attempt invents fresh values and is therefore a
 * different test. A run given thirty seconds uses thirty seconds. That matters for more than
 * thoroughness - the headline number a run reports is how much of its time nothing was happening,
 * and a run that stopped after a fifth of a second would make that number meaningless.
 *
 * <p>Requests are sent without waiting for the previous answer, and - this is the part that is easy
 * to get subtly wrong - without waiting for them <em>in the order they were sent</em>. Almost every
 * API has one operation slower than the rest, and a loop that insisted on the oldest answer before
 * asking anything else would spend the run waiting on that one operation while every other request
 * had long since come back. It would also look efficient while doing it, because "nothing in
 * flight" is how wasted time is measured and there would always be that one request in flight. So
 * each answer is dealt with the moment it arrives, whichever it is, and outside the first round of
 * a run the loop waits only when every slot it is allowed is genuinely occupied.
 *
 * <p>What to send next, and when the time is up, it does not decide. It asks the {@link Scheduler},
 * which holds the deadline and the order the operations go in, and does what it is told: send a
 * request for this operation, wait for the answers still owed, or stop. A request it was told to
 * send, and could not send before the deadline because it first waited for room or for the reports
 * to catch up, is not sent after it. What it does decide for itself is to stop early on its own
 * evidence - a round in which nothing could be sent, a run in which nothing is answered, whether
 * because nothing is there or because RESTest itself is losing the requests on the way, and a run
 * whose whole first round the API refused with 401, which {@link RefusedOpeningLap} keeps watch
 * for. The one waiting it does on the scheduler's behalf is at the start of a run, where the first
 * round goes in steps and each step waits for the answers to the one before - and even that wait
 * has a limit, so one request the API never answers costs the run that limit once rather than the
 * whole budget.
 *
 * <p>Some requests are steps of a short series about a thing the run has just created. The loop
 * hands what came back to every one of them to the scheduler the moment it arrives, before the slot
 * the request held is given back, so that the next step of that series is waiting by the time there
 * is room to send it.
 *
 * <p>An API that is asked too much can say so - 429, "too many requests", or 503 with a
 * {@code Retry-After} - and {@link ToldToWait} keeps track of what it asked. An operation it asked
 * to be left alone has its turns skipped until its wait is over: nothing is built for it and nothing
 * is sent, while every other operation goes on. When the whole API asked for quiet, the loop sends
 * nothing at all until it is over - the engine holds back what it already has - and then sends the
 * request it was about to. A whole round in which every operation was waiting, or could not be
 * built, is not gone round again at once: the loop sits it out until the soonest wait is over.
 *
 * <p>A run can also be stopped from outside - Ctrl-C, {@code kill}, a container being stopped - at
 * any moment, and {@link StopFromOutside} is where the loop hears it. It looks there between one
 * decision and the next and at least every few hundredths of a second while it waits, and when it
 * has been stopped it hands nothing more to the part of the tool that sends, waits a short while for
 * the answers it is still owed, and hands back what it did, as it would at the end of its time. The
 * requests it had already handed over go out all the same, those waiting their turn in the sending
 * part included - never more than may be waiting for an answer at once.
 *
 * <p>However a run ends, an answer that arrives after the loop has stopped waiting for it is not
 * announced: it counts as never answered, so that what the reports say and what the stored run
 * keeps are the same requests.
 */
final class RunLoop {

    /** How long to wait before looking again at whether the reports have caught up. */
    private static final Duration CATCH_UP_PAUSE = Duration.ofMillis(5);

    /**
     * The longest any one wait lasts before the loop looks again at whether it has been stopped from
     * outside. How soon a stop is noticed, not how long anything waits: every wait still ends when
     * what it waits for arrives.
     */
    private static final Duration LOOK_AGAIN_AFTER = Duration.ofMillis(50);

    private RunLoop() {
    }

    /**
     * What the loop did with the time.
     *
     * @param sent how many requests were sent
     * @param answered how many of them came back with a reply, rather than failing on the way
     * @param noReplyInTime how many of the others were sent on a connection open to the API and got
     *     no reply before the engine stopped waiting: what the API, or whatever is listening at its
     *     address, does with a request it takes and sits on
     * @param notGenerated how many times no test case could be invented for an operation
     * @param notAssembled how many test cases could not be turned into a request that could be sent
     * @param passes how many times the loop went round the whole list of operations, not counting
     *     the first round a run may begin with
     * @param stillOwed how many answers had still not arrived when the run stopped waiting for them.
     *     Normally zero, because the engine gives up on a request of its own accord long before this
     *     does
     * @param lost how many requests RESTest itself lost on the way to the API or back: the part of
     *     the tool that sends them failed, rather than the API or the network, so nothing about the
     *     API can be said from them. Normally zero
     * @param firstLoss what went wrong with the first of them, when anything did go wrong rather
     *     than the sending part simply handing back nothing
     * @param cutShort whether the run was stopped from outside before it had stopped waiting for
     *     its answers: what it did is then what it did until it was stopped
     * @param refusedLap when the loop stopped sending because the API answered 401 to every request
     *     of the opening lap, when it did and how many requests that lap sent
     * @param waited who the API asked the loop to leave alone, how often and for how long; empty
     *     when the run does not wait when told to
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

        /** Whether requests went out and not one of them was ever answered. */
        boolean nothingAnswered() {
            return sent > 0 && answered == 0;
        }

        /** Whether nothing was sent because nothing in the document could be turned into a request. */
        boolean nothingCouldBeBuilt() {
            return sent == 0 && notGenerated + notAssembled > 0;
        }
    }

    /**
     * Sends what the scheduler decides until the time is up or the run has a reason to stop before,
     * then waits for the answers still owed. Only this thread asks the scheduler what to do.
     *
     * @param workAhead how many requests may wait for an answer at once
     * @param announcementsAllowedToPileUp how many announcements may wait for the reports before
     *     the loop pauses to let them catch up
     * @param mostRequests how many requests it may send; {@link Long#MAX_VALUE} for no limit
     * @param howLongToWaitForStragglers how long it waits for those answers once it stops sending
     * @param interruptGrace how long it waits for them after a stop from outside, if that is sooner
     * @throws IllegalArgumentException if {@code mostRequests} is less than 1
     */
    static Outcome run(Scheduler scheduler, String baseUrl, int workAhead,
            int announcementsAllowedToPileUp, long mostRequests,
            Duration howLongToWaitForStragglers, Duration interruptGrace, StopFromOutside stop,
            RefusedOpeningLap lap, ToldToWait waits, HttpEngine engine, EventStream events) {
        Objects.requireNonNull(scheduler, "scheduler");
        Objects.requireNonNull(baseUrl, "baseUrl");
        if (mostRequests < 1) {
            throw new IllegalArgumentException("a run that may send no request at all tests "
                    + "nothing: " + mostRequests);
        }
        Objects.requireNonNull(howLongToWaitForStragglers, "howLongToWaitForStragglers");
        Objects.requireNonNull(interruptGrace, "interruptGrace");
        Objects.requireNonNull(stop, "stop");
        Objects.requireNonNull(lap, "lap");
        Objects.requireNonNull(waits, "waits");
        Objects.requireNonNull(engine, "engine");
        Objects.requireNonNull(events, "events");
        Deciding deciding = new Deciding(scheduler, baseUrl,
                new Limits(workAhead, announcementsAllowedToPileUp, mostRequests),
                new Watchers(stop, lap, waits), engine, events);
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
            waits.stoppedSending();
        }

        engine.dropWhatIsHeld();
        // The deadline stops new requests, not the answers to those sent. They are evidence, and
        // without them the stored run would disagree with the number of requests sent.
        waitForTheAnswersStillOwed(deciding.slots, workAhead,
                Instant.now().plus(howLongToWaitForStragglers), interruptGrace, stop);
        long settled = deciding.answers.stopListening();
        // Asked only now, so that a stop during that wait counts.
        boolean cutShort = stop.asked();
        return new Outcome(deciding.sent, deciding.answers.answered(),
                deciding.answers.noReplyInTime(), deciding.notGenerated, deciding.notAssembled,
                deciding.passes, deciding.sent - settled, deciding.answers.lost(),
                deciding.answers.firstLoss(), cutShort, deciding.refused, waits.summary());
    }

    private record Limits(int workAhead, int announcementsAllowedToPileUp, long mostRequests) {
    }

    private record Watchers(StopFromOutside stop, RefusedOpeningLap lap, ToldToWait waits) {
    }

    // Does what the scheduler says. Its counts, flags and refusal belong to the thread of the run.
    // The threads of the answers share its semaphores and its Answers, and call the scheduler, the
    // engine, the events, the lap and the waits: those calls must be safe from any thread.
    private static final class Deciding {

        private final Scheduler scheduler;
        private final String baseUrl;
        private final Limits limits;
        private final Watchers watchers;
        private final HttpEngine engine;
        private final EventStream events;
        private final Instant deadline;

        // One permit for each request that may wait for an answer.
        private final Semaphore slots;
        private final Answers answers = new Answers();

        private long sent;
        private long notGenerated;
        private long notAssembled;
        private long passes;

        // Turns of the ordinary rounds that sent a request, or skipped it because the API asked for
        // its operation to be left alone: either shows the document has something to send.
        private long ordinaryTurns;

        private boolean sentThisPass;
        private boolean skippedThisPass;
        private boolean unbuiltThisPass;

        // One permit for each answer to a request of the current step of the opening lap.
        private Semaphore stepAnswered = new Semaphore(0);
        private int sentInThisStep;

        // Present only when the loop stops because of it: a lap that settles while the run waits
        // for its last answers did not stop the run.
        private Optional<Unauthorized> refused = Optional.empty();

        Deciding(Scheduler scheduler, String baseUrl, Limits limits, Watchers watchers,
                HttpEngine engine, EventStream events) {
            this.scheduler = scheduler;
            this.baseUrl = baseUrl;
            this.limits = limits;
            this.watchers = watchers;
            this.engine = engine;
            this.events = events;
            this.deadline = scheduler.deadline();
            this.slots = new Semaphore(limits.workAhead());
        }

        void decideUntilItStops() {
            boolean goesOn = true;
            while (goesOn && !watchers.stop().asked()) {
                // finishPass and sendOrSkip answer whether the run goes on.
                goesOn = switch (scheduler.next()) {
                    case Scheduler.Step.TimeIsUp ignored -> false;
                    case Scheduler.Step.WaitForTheAnswers waiting -> {
                        finishLapStep(waiting);
                        yield true;
                    }
                    case Scheduler.Step.EndOfAPass end -> finishPass(end);
                    case Scheduler.Step.Send turn -> sendOrSkip(turn);
                };
            }
        }

        private void finishLapStep(Scheduler.Step.WaitForTheAnswers waiting) {
            waitForTheStep(stepAnswered, sentInThisStep, waiting.atMost(), events,
                    watchers.stop());
            // A new one, so that an answer too late for its step does not count for the next.
            stepAnswered = new Semaphore(0);
            sentInThisStep = 0;
        }

        private boolean finishPass(Scheduler.Step.EndOfAPass end) {
            if (!end.ofTheOpeningLap()) {
                passes++;
                // Nothing in the document can be sent, and another round would find the same.
                if (ordinaryTurns == 0) {
                    return false;
                }
            }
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

        // Waits until the soonest wait is over: a round before that would skip every operation
        // again. After a request that could not be built it waits less: the next may be built.
        private void sitOutARound() {
            Optional<Instant> soonest = watchers.waits().soonestEnd();
            if (soonest.isPresent()) {
                Instant shortly = Instant.now().plus(LOOK_AGAIN_AFTER);
                sitOut(unbuiltThisPass && shortly.isBefore(soonest.get())
                        ? shortly : soonest.get(), deadline, watchers.stop(), engine,
                        watchers.waits());
            }
        }

        private boolean sendOrSkip(Scheduler.Step.Send turn) {
            if (!turn.inTheOpeningLap()) {
                watchers.lap().lapIsOver();
            }
            // The refusal first, so that a refused run says so whatever else would have ended it.
            if (recordRefusal() || sent >= limits.mostRequests()) {
                return false;
            }
            if (!waitToSend()) {
                return false;
            }
            // Asked only once there is room: the answer that made it may be the one asking to wait.
            if (watchers.waits().mayBeSent(turn.operation().id())) {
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
            while (waitForRoom(slots, deadline, watchers.stop())) {
                // The answer that made room may be the last one of the opening lap.
                if (recordRefusal()) {
                    return false;
                }
                pauseWhileTheReportsCatchUp(events, deadline,
                        limits.announcementsAllowedToPileUp(), watchers.stop());
                if (watchers.stop().asked()) {
                    return false;
                }
                Optional<Instant> quiet = watchers.waits().wholeApiWaitsUntil();
                if (quiet.isPresent()) {
                    sitOut(quiet.get(), deadline, watchers.stop(), engine, watchers.waits());
                    continue;
                }
                // The rate is waited for here, not inside the engine, so that a request is built
                // from what is known when it goes. The engine counts this idle time itself.
                Duration untilItsTurn = engine.untilItsTurn();
                if (!untilItsTurn.isPositive()) {
                    // The deadline may have passed during the waits above.
                    return Instant.now().isBefore(deadline);
                }
                sleepUntil(Instant.now().plus(untilItsTurn), deadline, watchers.stop());
            }
            return false;
        }

        // Handed back as a step that could not be built, so that its series goes on without it.
        private void skip(Scheduler.Step.Send turn) {
            scheduler.notSent(turn);
            skippedThisPass = true;
            if (!turn.inTheOpeningLap()) {
                ordinaryTurns++;
            }
        }

        private void buildAndSend(Scheduler.Step.Send turn) {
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
            events.publish(new RunEvent.TestCasePlanned(Instant.now(), testCase.get()));
            boolean inTheLap = turn.inTheOpeningLap();
            takeSlot();
            send(engine, testCase.get(), request, slots, inTheLap ? stepAnswered : null, answers,
                    events, scheduler, watchers.lap(), watchers.waits(), inTheLap);
            sent++;
            sentThisPass = true;
            if (inTheLap) {
                sentInThisStep++;
            } else {
                ordinaryTurns++;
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

    /**
     * Sends one request, and arranges for its answer to be announced the moment it arrives.
     *
     * <p>Dealing with each answer where it lands, rather than collecting them in the order they went
     * out, is what stops one slow operation from holding up every other request in the run.
     */
    private static void send(HttpEngine engine, TestCase testCase, HttpRequestRecord request,
            Semaphore slots, Semaphore alsoTell, Answers answers, EventStream events,
            Scheduler scheduler, RefusedOpeningLap lap, ToldToWait waits, boolean inTheLap) {
        if (inTheLap) {
            lap.sentInTheLap();
        }
        try {
            engine.sendAsync(testCase, request).whenComplete((interaction, wentWrong) -> {
                // First, and whatever happens next: before the slot and the step are given back,
                // so that a loop that has just been let go on by either already knows what this
                // request brought back.
                lap.settled(wentWrong != null || interaction == null ? Optional.empty()
                        : interaction.statusCode(), inTheLap);
                try {
                    answers.ifStillListening(() -> {
                        if (wentWrong != null || interaction == null) {
                            answers.recordLost(wentWrong);
                        } else {
                            announce(interaction, answers, events);
                        }
                    });
                    // Inside what gives the slot back whatever happens, and before it: an answer
                    // asking for quiet is known before the loop is let go on, and the engine holds
                    // what it already has at once.
                    if (interaction != null) {
                        Optional<Duration> hold = waits.settled(testCase.operation(), interaction);
                        if (hold.isPresent()) {
                            engine.holdFor(hold.get());
                        }
                    }
                } finally {
                    try {
                        // Before the slot is given back, so that the next step of a series is
                        // waiting by the time the loop next decides what to send - which comes
                        // after it sends whatever it had already decided on and was waiting for
                        // room to send; and whatever the announcement did, so that no series is
                        // left waiting for ever.
                        if (testCase.sequence().isPresent()) {
                            scheduler.heard(testCase, Optional.ofNullable(interaction));
                        }
                    } finally {
                        slots.release();
                        // After the announcement, never before: whoever is waiting on this is
                        // waiting to know that what came back is on its way to everybody listening.
                        if (alsoTell != null) {
                            alsoTell.release();
                        }
                    }
                }
            });
        } catch (RuntimeException couldNotEvenBeStarted) {
            lap.settled(Optional.empty(), inTheLap);
            slots.release();
            if (alsoTell != null) {
                alsoTell.release();
            }
            throw couldNotEvenBeStarted;
        }
    }

    /** Announces one answer, the moment it arrives. */
    private static void announce(Interaction interaction, Answers answers, EventStream events) {
        answers.record(interaction);
        events.publish(new RunEvent.InteractionCompleted(Instant.now(), interaction));
    }

    /**
     * Turns a test case into a request, or says it could not be done.
     *
     * <p>This catch is doing real work rather than being defensive. Assembling a request fails on
     * values that look perfectly reasonable until they are put in a web address - an empty string
     * chosen for something that fills a gap in the path, most often - and there is no way to ask in
     * advance whether a particular value will do. Without the catch, one unlucky value out of
     * thousands ends the whole run, which is exactly what this tool promises not to do to a document
     * it does not entirely understand.
     *
     * <p>A value that cannot be <em>written down</em> is caught here for the same reason and was
     * not, until a value read out of an API's own reply reached this - a number can be eight
     * characters on the wire and beyond anything JSON can write out in full. It is not only that
     * source: a list of values somebody wrote by hand can hold one too, and one of those ended a
     * run rather than costing it a request.
     *
     * @return the request, or {@code null} if this test case cannot be sent
     */
    private static HttpRequestRecord assemble(Operation operation, TestCase testCase,
            String baseUrl) {
        try {
            return RequestBuilder.build(operation, testCase, baseUrl);
        } catch (IllegalArgumentException | JsonException cannotBeSent) {
            return null;
        }
    }

    /**
     * Waits until every request of one step of the first round has been answered, and until what
     * came back has been heard by everybody listening, but no longer than the scheduler allows.
     *
     * <p>Both halves matter. An answer that has arrived but not yet been heard by whoever keeps
     * what the API returns is, for the next request, no answer at all: the identifier in it cannot
     * be sent until it has been taken in. Waiting for the announcements is waiting on the tool's own
     * work rather than on the API, and it is counted as time the tool wasted, like every other
     * pause.
     *
     * @param answered one permit per answer to a request of this step
     * @param sent how many requests this step sent
     * @param atMost the longest the two waits may take together
     * @param stop where a stop from outside is heard, which ends the wait at once
     */
    private static void waitForTheStep(Semaphore answered, int sent, Duration atMost,
            EventStream events, StopFromOutside stop) {
        // Counted in the clock's own units, which go round rather than overflow: however far off the
        // end is, the time left is the end less now.
        long giveUpAt = System.nanoTime() + StopFromOutside.nanosIn(atMost);
        try {
            while (!answered.tryAcquire(sent, aLookAtMost(giveUpAt - System.nanoTime()),
                    TimeUnit.NANOSECONDS)) {
                if (stop.asked() || System.nanoTime() - giveUpAt >= 0) {
                    return;
                }
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return;
        }
        long left;
        while (!stop.asked() && (left = giveUpAt - System.nanoTime()) > 0) {
            if (events.awaitDelivery(Duration.ofNanos(aLookAtMost(left)))) {
                return;
            }
        }
    }

    // Waits for room for a request, until the deadline or a stop from outside. The slot is given
    // back at once, since the loop takes it only when the request goes. Not availablePermits():
    // only tryAcquire waits for an answer to bring a slot back.
    private static boolean waitForRoom(Semaphore slots, Instant deadline, StopFromOutside stop) {
        while (!stop.asked()) {
            Duration left = Duration.between(Instant.now(), deadline);
            if (left.isNegative() || left.isZero()) {
                return false;
            }
            try {
                if (slots.tryAcquire(aLookAtMost(left), TimeUnit.NANOSECONDS)) {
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

    /**
     * Waits for every request already sent to be answered, until the given moment - or, once the
     * run has been stopped from outside, until the grace it is given from then, if that comes
     * sooner.
     */
    private static void waitForTheAnswersStillOwed(Semaphore slots, int workAhead,
            Instant giveUpAt, Duration interruptGrace, StopFromOutside stop) {
        while (true) {
            Instant until = stop.askedAt().map(stoppedAt -> stoppedAt.plus(interruptGrace))
                    .filter(sooner -> sooner.isBefore(giveUpAt))
                    .orElse(giveUpAt);
            Duration left = Duration.between(Instant.now(), until);
            if (left.isNegative() || left.isZero()) {
                return;
            }
            try {
                if (slots.tryAcquire(workAhead, aLookAtMost(left), TimeUnit.NANOSECONDS)) {
                    return;
                }
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    /**
     * Sends nothing until the given moment, the deadline or a stop from outside, whichever comes
     * first, and tells the waits how much of that time the engine had nothing at all in flight:
     * idle time that was the API's asking, not the tool's.
     */
    private static void sitOut(Instant until, Instant deadline, StopFromOutside stop,
            HttpEngine engine, ToldToWait waits) {
        Duration idleBefore = engine.statistics().idle();
        try {
            sleepUntil(until, deadline, stop);
        } finally {
            waits.idleWhileWaiting(engine.statistics().idle().minus(idleBefore));
        }
    }

    /** Sends nothing until the given moment, the deadline or a stop from outside. */
    private static void sleepUntil(Instant until, Instant deadline, StopFromOutside stop) {
        Instant end = until.isBefore(deadline) ? until : deadline;
        try {
            Duration left;
            while (!stop.asked()
                    && (left = Duration.between(Instant.now(), end)).compareTo(Duration.ZERO) > 0) {
                Thread.sleep(Duration.ofNanos(aLookAtMost(left)));
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }

    /** How long one wait of the loop may last, in nanoseconds, given how many are left in all. */
    private static long aLookAtMost(long nanosLeft) {
        return Math.max(0, Math.min(nanosLeft, LOOK_AGAIN_AFTER.toNanos()));
    }

    /**
     * The same, given how long is left in all - which may be longer than can be counted in
     * nanoseconds, for a deadline or a wait somebody set centuries away.
     */
    private static long aLookAtMost(Duration left) {
        return aLookAtMost(left.compareTo(LOOK_AGAIN_AFTER) < 0 ? left.toNanos()
                : LOOK_AGAIN_AFTER.toNanos());
    }

    private static void pauseWhileTheReportsCatchUp(EventStream events, Instant deadline,
            int allowedToPileUp, StopFromOutside stop) {
        while (events.undelivered() > allowedToPileUp
                && Instant.now().isBefore(deadline) && !stop.asked()) {
            try {
                Thread.sleep(CATCH_UP_PAUSE);
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    /**
     * Keeps track of how many requests actually came back with something.
     *
     * <p>A reply saying the API is broken is a result. A request that never reached anything at all
     * is not: it says something about the address it was sent to, and nothing whatsoever about the
     * API. Telling the two apart is what lets a run notice it is shouting into an empty room.
     *
     * <p>A request RESTest itself lost is a third thing, and says nothing about the API or the
     * address. The engine turns everything the API or the network can do - a refused connection, a
     * reply cut off, a wait that ran out - into an answer of its own, so what reaches here as a
     * failure is the tool's: running out of memory while a reply is read, say. It is counted apart,
     * with the first such failure kept to be shown, because a run that lost part of its own work must
     * not end as if it had done all of it. It still counts as unanswered too, so that a run losing
     * every request stops as early as one whose address answers nothing.
     *
     * <p>Counted from whichever thread the answer arrives on, so the counts are atomic. Once the
     * loop has stopped waiting, nothing more is counted, or announced: an answer that comes later
     * counts as never having come.
     */
    private static final class Answers {

        private final AtomicLong answered = new AtomicLong();
        private final AtomicLong unanswered = new AtomicLong();
        private final AtomicLong noReplyInTime = new AtomicLong();
        private final AtomicLong lost = new AtomicLong();
        private final AtomicReference<Throwable> firstLoss = new AtomicReference<>();

        /**
         * Held while an answer is counted and announced, and held exclusively to stop listening.
         * Without it, an answer found still wanted could be announced after the loop had stopped
         * listening, and after the run had said it was over: in the stored run, and not in the
         * report. Any number of answers are dealt with at once; only stopping waits.
         */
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

        /**
         * Stops listening, once every answer being dealt with has been.
         *
         * @return how many requests had ended by then, one way or another
         */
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
                if (interaction.timedOutWaitingForAReply()) {
                    noReplyInTime.incrementAndGet();
                }
            }
        }

        /**
         * A request RESTest lost: nothing came back from the part of the tool that sends it, with
         * what went wrong, or with nothing at all.
         */
        void recordLost(Throwable wentWrong) {
            if (wentWrong != null) {
                // The failure itself rather than the wrapping the asynchronous machinery adds to it,
                // which says only that something failed asynchronously.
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
         * Whether enough has come back, with nothing answered, to conclude the address is wrong.
         *
         * @param evidenceNeeded how many unanswered requests count as enough. As many as may be in
         *     flight at once, so the judgement is never made on one unlucky moment
         */
        boolean nothingIsThere(int evidenceNeeded) {
            return answered.get() == 0 && unanswered.get() >= evidenceNeeded;
        }
    }
}
