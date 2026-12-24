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
package io.restest.gen;

import io.restest.core.event.RunEvent;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.TestCase;
import io.restest.core.model.Operation;
import io.restest.core.settings.ScheduleSettings;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;

/**
 * Decides what a run sends next, and when its time is up.
 *
 * <p>It sends nothing itself: the loop that sends asks it for an {@link Instruction}, carries it
 * out and asks again. Unless the settings switch it off or every strategy pushes at the API, a run
 * begins with the {@link OpeningLap}, announced as a phase, with a wait for the answers after each
 * of its stages unless the patience is zero. Then it makes pass after pass over the testable
 * operations in order, a series ready for its next step going before the ordinary request. Each
 * series has at most one step awaiting its answer. It draws no random number itself.
 *
 * <p>{@link #heard} may be called from any thread; the other methods from one.
 */
public final class Scheduler {

    /** What the opening lap is called when it is announced and reported. */
    public static final String OPENING_LAP = "opening lap";

    private final RandomTestCaseGenerator generator;
    private final List<Operation> operations;
    private final List<List<Operation>> lap;
    private final Duration patience;
    private final Instant deadline;
    private final InstantSource clock;
    private final Consumer<? super RunEvent> announce;

    // null when the run sends no series.
    private final Sequences sequences;

    // Filled from any thread and drained by the one that decides: an unbounded queue that never
    // blocks, so telling the scheduler never waits.
    private final Queue<Ready> ready = new ConcurrentLinkedQueue<>();

    // The stage of the opening lap being sent, and how far through it.
    private int stage;
    private int inStage;
    private boolean lapBegun;
    private boolean lapOver;

    // The operation of the next ordinary turn.
    private int next;
    private boolean passEndPending;
    private boolean stopped;

    /**
     * A scheduler for one run.
     *
     * @param generator what builds each request, and says which operations can be tested
     * @param settings whether the run begins with an opening lap, and how long each of its waits
     *     lasts at most
     * @param announce where the beginning and the end of the opening lap are announced
     * @throws IllegalArgumentException if no operation can be tested
     */
    public Scheduler(RandomTestCaseGenerator generator, ScheduleSettings settings, Instant deadline,
            InstantSource clock, Consumer<? super RunEvent> announce) {
        this.generator = Objects.requireNonNull(generator, "generator");
        Objects.requireNonNull(settings, "settings");
        this.deadline = Objects.requireNonNull(deadline, "deadline");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.announce = Objects.requireNonNull(announce, "announce");
        this.operations = generator.testableOperations();
        if (operations.isEmpty()) {
            throw new IllegalArgumentException("a run with no operations to test has nothing to do");
        }
        // No opening lap when every strategy pushes at the API, since the lap sends the likeliest
        // requests.
        this.lap = settings.openingLap() && generator.hasLikeliestStrategy()
                ? OpeningLap.stages(operations) : List.of();
        this.patience = settings.openingLapPatience();
        this.sequences = generator.sequences().orElse(null);
    }

    /** When the run's time is up. */
    public Instant deadline() {
        return deadline;
    }

    /**
     * What to do next.
     *
     * <p>Asked again after every instruction has been carried out. Once it has answered that the
     * time is up, it goes on answering that.
     */
    public Instruction next() {
        if (passEndPending) {
            // Before the time is checked, so that a pass finished just before the deadline is still
            // counted.
            passEndPending = false;
            return new Instruction.EndOfAPass(false);
        }
        if (stopped || !clock.instant().isBefore(deadline)) {
            stop();
            return new Instruction.TimeIsUp();
        }
        while (stage < lap.size()) {
            List<Operation> current = lap.get(stage);
            if (inStage < current.size()) {
                if (!lapBegun) {
                    // Announced with the lap's first stage rather than beforehand, so a run whose
                    // time is up before the lap began has no opening lap to report.
                    lapBegun = true;
                    announce.accept(new RunEvent.PhaseStarted(clock.instant(), OPENING_LAP));
                }
                return new Instruction.Send(current.get(inStage++), true);
            }
            stage++;
            inStage = 0;
            if (!patience.isZero()) {
                Duration left = Duration.between(clock.instant(), deadline);
                return new Instruction.WaitForTheAnswers(patience.compareTo(left) < 0 ? patience : left);
            }
        }
        if (lapBegun && !lapOver) {
            lapOver = true;
            announce.accept(new RunEvent.PhaseFinished(clock.instant(), OPENING_LAP, false));
            return new Instruction.EndOfAPass(true);
        }
        // A series ready for its next step goes before the ordinary turn, so that it goes on as
        // soon as there is room; one with no step left is dropped.
        for (Ready waiting = ready.poll(); waiting != null; waiting = ready.poll()) {
            Optional<Sequences.Next> following = switch (waiting) {
                case Ready.Heard heard -> sequences.heard(heard.step(), heard.answer());
                case Ready.NotBuilt unbuilt -> sequences.notBuilt(unbuilt.next());
            };
            if (following.isPresent()) {
                return new Instruction.Send(following.get().operation(), false,
                        Optional.of(new Continuation(following.get())));
            }
        }
        Operation operation = operations.get(next++);
        if (next == operations.size()) {
            next = 0;
            passEndPending = true;
        }
        return new Instruction.Send(operation, false);
    }

    /**
     * The request for this instruction, built now; empty when none could be built. To be asked once
     * there is room to send it, so that the request is built from what the API has said up to then.
     */
    public Optional<TestCase> testCaseFor(Instruction.Send send) {
        Objects.requireNonNull(send, "send");
        if (send.continuation().isPresent()) {
            Sequences.Next next = send.continuation().get().next;
            Optional<TestCase> built = sequences.build(next);
            if (built.isEmpty()) {
                // Said here rather than by whoever sends, who has no test case to say it with: the
                // series goes on without the step, or ends if it cannot.
                ready.add(new Ready.NotBuilt(next));
            }
            return built;
        }
        return send.inTheOpeningLap()
                ? generator.likeliestRequest(send.operation())
                : generator.generate(send.operation());
    }

    /**
     * Tells the scheduler what came back to a request it built, so that a series it is a step of
     * can go on.
     *
     * <p>May be called from any thread; {@link #next} takes the news. A request that is not a step
     * of a series is ignored.
     *
     * @param answer what came back, or empty when the request could not be sent
     */
    public void heard(TestCase sent, Optional<Interaction> answer) {
        Objects.requireNonNull(sent, "sent");
        Objects.requireNonNull(answer, "answer");
        if (sequences != null && sent.sequence().isPresent()) {
            ready.add(new Ready.Heard(sent, answer));
        }
    }

    /**
     * Tells the scheduler that a {@link Instruction.Send} it returned will not be carried out, and
     * nothing was built for it. A step of a series counts as one that could not be built: the
     * series goes on without it, or ends.
     */
    public void notSent(Instruction.Send send) {
        Objects.requireNonNull(send, "send");
        send.continuation().ifPresent(continuation ->
                ready.add(new Ready.NotBuilt(continuation.next)));
    }

    // A series ready for what comes after a step.
    private sealed interface Ready {

        /** The step was answered, or could not be sent. */
        record Heard(TestCase step, Optional<Interaction> answer) implements Ready {
        }

        /** The step could not be built, so it was never sent. */
        record NotBuilt(Sequences.Next next) implements Ready {
        }
    }

    /**
     * Ends the scheduling of the run, announcing an opening lap still going as cut short. To be
     * called however the run ends, so that no report hears of a lap that began and did not end;
     * calling it again does nothing.
     */
    public void stop() {
        stopped = true;
        if (lapBegun && !lapOver) {
            lapOver = true;
            announce.accept(new RunEvent.PhaseFinished(clock.instant(), OPENING_LAP, true));
        }
    }

    /** One instruction to the loop that sends requests, as {@link #next} returns it. */
    public sealed interface Instruction {

        /**
         * Send one request for this operation.
         *
         * @param inTheOpeningLap whether it belongs to the opening lap
         * @param continuation the series this request is the next step of, if any
         */
        record Send(Operation operation, boolean inTheOpeningLap,
                Optional<Continuation> continuation) implements Instruction {
            public Send {
                Objects.requireNonNull(operation, "operation");
                Objects.requireNonNull(continuation, "continuation");
            }

            /** A request that is not a step of a series. */
            public Send(Operation operation, boolean inTheOpeningLap) {
                this(operation, inTheOpeningLap, Optional.empty());
            }
        }

        /**
         * Wait until every request the opening lap has sent since the last wait has been answered,
         * and until what came back has been heard by everybody listening, but no longer than this.
         *
         * @param atMost the longest to wait, never beyond the deadline
         */
        record WaitForTheAnswers(Duration atMost) implements Instruction {
            public WaitForTheAnswers {
                Objects.requireNonNull(atMost, "atMost");
            }
        }

        /**
         * A pass over every operation is complete.
         *
         * @param ofTheOpeningLap whether it was the opening lap
         */
        record EndOfAPass(boolean ofTheOpeningLap) implements Instruction {
        }

        /** The time is up: send nothing more. */
        record TimeIsUp() implements Instruction {
        }
    }

    /**
     * The next step of a series, which {@link #testCaseFor} builds; whoever sends only carries it.
     */
    public static final class Continuation {

        private final Sequences.Next next;

        private Continuation(Sequences.Next next) {
            this.next = next;
        }

        @Override
        public String toString() {
            return next.toString();
        }
    }
}
