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

import io.restest.core.exec.EngineStatistics;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.TestCase;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.SpecificationIssue;
import io.restest.core.oracle.CouldNotJudge;
import io.restest.core.oracle.Finding;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Something that happened during a run, published on the {@link EventStream} for its listeners,
 * such as the reports, the oracles and the store. A run does not call them, so a new report is a
 * new listener. Sealed, so that a {@code switch} over the kinds of event is exhaustive.
 */
public sealed interface RunEvent {

    /** When it happened. */
    Instant at();

    /**
     * A run has begun, with a budget of time that reading the document counts against. The reports
     * show the run against it: what came back in each stretch of it, and whether the run used it
     * all.
     *
     * @param at when the run began, which is when its budget began to run
     * @param api the title the document gives the API
     * @param baseUrl where the requests are sent
     */
    record RunStarted(Instant at, String api, String baseUrl, Duration budget)
            implements RunEvent {
        public RunStarted {
            Objects.requireNonNull(at, "at");
            Objects.requireNonNull(api, "api");
            Objects.requireNonNull(baseUrl, "baseUrl");
            Objects.requireNonNull(budget, "budget");
            if (budget.isNegative() || budget.isZero()) {
                throw new IllegalArgumentException("a run is given some time to test, or it would "
                        + "end before it began: " + budget);
            }
        }
    }

    /**
     * An operation will not be tried in this run, and why, so that a report does not let "nothing
     * wrong" cover it. Not said of one the plan set aside, but said of one that could not be read
     * at all, whatever the plan asks, since there was none for the plan to judge.
     *
     * @param reason why not, in the words a report prints
     */
    record OperationSkipped(Instant at, OperationId operation, String reason)
            implements RunEvent {
        public OperationSkipped {
            Objects.requireNonNull(at, "at");
            Objects.requireNonNull(operation, "operation");
            Objects.requireNonNull(reason, "reason");
            if (reason.isBlank()) {
                throw new IllegalArgumentException("an operation that is skipped is skipped for a "
                        + "reason, which a report prints");
            }
        }
    }

    /**
     * What the document describes, said once before the first request, so that a report can show
     * every operation, those never sent included. An operation that could not be read is not in it:
     * an {@link OperationSkipped} names it, and an issue says why.
     *
     * @param operations every operation that could be read, path by path in the order of the
     *     document
     * @param issues every part of the document that could not be used as written, in the order
     *     found
     */
    record DocumentRead(Instant at, List<Operation> operations, List<SpecificationIssue> issues)
            implements RunEvent {
        public DocumentRead {
            Objects.requireNonNull(at, "at");
            operations = List.copyOf(operations);
            issues = List.copyOf(issues);
        }
    }

    /**
     * An operation will not be tried because the plan set it aside: never said of one that is
     * skipped, so that a report keeps an operation left alone on purpose apart from one the run
     * could not try.
     *
     * @param operation the operation the plan left alone
     */
    record OperationSetAside(Instant at, OperationId operation) implements RunEvent {
        public OperationSetAside {
            Objects.requireNonNull(at, "at");
            Objects.requireNonNull(operation, "operation");
        }
    }

    /**
     * A list of values was read and the run holds it: the one RESTest carries or one handed over. A
     * run that holds a list may send nothing from it, since the plan decides which lists each kind
     * of request draws on.
     *
     * @param name what the list is called, which is how a plan names it
     * @param from the file it was read from, as it was named, or the list RESTest carries
     */
    record DictionaryRead(Instant at, String name, String from) implements RunEvent {
        public DictionaryRead {
            Objects.requireNonNull(at, "at");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(from, "from");
        }
    }

    /**
     * A list of values could not be read, and the run goes on without it: a file or a directory
     * handed over, or the list RESTest carries, which would be a fault of RESTest. A report repeats
     * it beside the verdict, since the warning printed as the run starts is easy to miss.
     *
     * @param from the file or directory as it was named, or the list RESTest carries
     * @param reason why nothing could be read from it, in the words a report prints
     */
    record DictionaryRefused(Instant at, String from, String reason) implements RunEvent {
        public DictionaryRefused {
            Objects.requireNonNull(at, "at");
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(reason, "reason");
            if (reason.isBlank()) {
                throw new IllegalArgumentException("a list that could not be read could not be "
                        + "read for a reason, which a report prints");
            }
        }
    }

    /** A request has been decided on, but not yet sent. */
    record TestCasePlanned(Instant at, TestCase testCase) implements RunEvent {
        public TestCasePlanned {
            Objects.requireNonNull(at, "at");
            Objects.requireNonNull(testCase, "testCase");
        }
    }

    /**
     * An attempt is over, whether a reply came back or not: the oracles judge it and the store
     * keeps it.
     */
    record InteractionCompleted(Instant at, Interaction interaction) implements RunEvent {
        public InteractionCompleted {
            Objects.requireNonNull(at, "at");
            Objects.requireNonNull(interaction, "interaction");
        }
    }

    /** An oracle has decided something was wrong, and said what. */
    record FaultFound(Instant at, Finding finding) implements RunEvent {
        public FaultFound {
            Objects.requireNonNull(at, "at");
            Objects.requireNonNull(finding, "finding");
        }
    }

    /**
     * Some checks could not judge a reply, and said why, such as a body whose shape the document
     * does not give. At most one for each reply, listing every check that could not judge it; none
     * for a reply every check judged. A report counts from it how much of the run was not looked
     * at.
     *
     * @param interaction the attempt whose reply could not be judged
     * @param checks each check that could not judge it, and why; never empty
     */
    record ReplyNotJudged(Instant at, Interaction interaction, List<CouldNotJudge> checks)
            implements RunEvent {
        public ReplyNotJudged {
            Objects.requireNonNull(at, "at");
            Objects.requireNonNull(interaction, "interaction");
            checks = List.copyOf(checks);
            if (checks.isEmpty()) {
                throw new IllegalArgumentException("a reply every check could judge is not "
                        + "announced as one that could not be judged");
            }
        }
    }

    /**
     * A stretch of the run with a purpose of its own has begun, such as the opening lap, which
     * sends each operation it can test once. A report counts the requests planned until the
     * matching {@link PhaseFinished} as its own: how long it took, how many it sent, how many
     * operations answered.
     *
     * @param phase its name, as a report prints it
     */
    record PhaseStarted(Instant at, String phase) implements RunEvent {
        public PhaseStarted {
            Objects.requireNonNull(at, "at");
            Objects.requireNonNull(phase, "phase");
            if (phase.isBlank()) {
                throw new IllegalArgumentException("a stretch of the run has a name, which a "
                        + "report prints");
            }
        }
    }

    /**
     * That stretch of the run is over.
     *
     * @param phase its name, the one it began with
     * @param cutShort whether it ended before it had done all it set out to: when the time ran out,
     *     or the run was stopped another way
     */
    record PhaseFinished(Instant at, String phase, boolean cutShort) implements RunEvent {
        public PhaseFinished {
            Objects.requireNonNull(at, "at");
            Objects.requireNonNull(phase, "phase");
            if (phase.isBlank()) {
                throw new IllegalArgumentException("a stretch of the run has a name, which a "
                        + "report prints");
            }
        }
    }

    /**
     * The run is over, with how long it took and what the engine saw, so that a report can say how
     * much of the time went waiting for the API rather than working.
     *
     * @param cutShort whether it was stopped from outside, with Ctrl-C say, before its time was up
     *     or while it waited for answers still owed; it then reports what it found until then
     * @param unauthorized why the run stopped sending, when the API answered 401 to every request
     *     of its opening lap; a run stopped from outside afterwards says both
     * @param waited who the API asked the run to leave alone, how often and for how long; empty
     *     when the run does not wait when told to, or when its loop failed
     */
    record RunFinished(Instant at, Duration elapsed, EngineStatistics engine, boolean cutShort,
            Optional<Unauthorized> unauthorized, Optional<Waited> waited) implements RunEvent {
        public RunFinished {
            Objects.requireNonNull(at, "at");
            Objects.requireNonNull(elapsed, "elapsed");
            Objects.requireNonNull(engine, "engine");
            Objects.requireNonNull(unauthorized, "unauthorized");
            Objects.requireNonNull(waited, "waited");
            if (elapsed.isNegative()) {
                throw new IllegalArgumentException("a run cannot take less time than none: "
                        + elapsed);
            }
        }

        /** A run that says nothing about waiting. */
        public RunFinished(Instant at, Duration elapsed, EngineStatistics engine,
                boolean cutShort, Optional<Unauthorized> unauthorized) {
            this(at, elapsed, engine, cutShort, unauthorized, Optional.empty());
        }

        /** A run that the API never stopped. */
        public RunFinished(Instant at, Duration elapsed, EngineStatistics engine,
                boolean cutShort) {
            this(at, elapsed, engine, cutShort, Optional.empty());
        }

        /** A run that was not stopped from outside, and that the API never stopped. */
        public RunFinished(Instant at, Duration elapsed, EngineStatistics engine) {
            this(at, elapsed, engine, false);
        }
    }
}
