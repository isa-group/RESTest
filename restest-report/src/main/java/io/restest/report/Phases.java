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
package io.restest.report;

import io.restest.core.event.RunEvent;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.StatusCodes;
import io.restest.core.execution.TestCaseId;
import io.restest.core.model.OperationId;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * What each phase of a run achieved. The console and {@code report.json} both use it, so their
 * numbers agree.
 *
 * <p>A request counts in the phase it was sent in, even when it is answered after the next phase
 * began. Only requests still waiting for an answer are kept, until the run finishes.
 */
final class Phases {

    private final List<Phase> phases = new ArrayList<>();
    private final Map<TestCaseId, Phase> waitingForAnAnswer = new HashMap<>();
    private Phase open;

    /** Takes note of one event; those not about a phase are ignored. */
    void on(RunEvent event) {
        switch (event) {
            case RunEvent.PhaseStarted started -> {
                // A phase still open when another starts is closed as cut short.
                closeWhatIsOpen(started.at(), true);
                open = new Phase(started.phase(), started.at());
                phases.add(open);
            }
            case RunEvent.TestCasePlanned planned -> {
                if (open != null) {
                    open.countRequest(planned.testCase().operation());
                    waitingForAnAnswer.put(planned.testCase().id(), open);
                }
            }
            case RunEvent.InteractionCompleted completed -> {
                Phase belongsTo = waitingForAnAnswer.remove(completed.interaction().testCase().id());
                if (belongsTo != null) {
                    belongsTo.countReply(completed.interaction());
                }
            }
            case RunEvent.PhaseFinished finished -> {
                if (open != null && open.name().equals(finished.phase())) {
                    closeWhatIsOpen(finished.at(), finished.cutShort());
                }
            }
            case RunEvent.RunFinished finished -> {
                // A phase still open is closed as cut short, and no later answer is counted.
                closeWhatIsOpen(finished.at(), true);
                waitingForAnAnswer.clear();
            }
            case RunEvent.RunStarted ignored -> {
            }
            case RunEvent.OperationSkipped ignored -> {
            }
            case RunEvent.OperationSetAside ignored -> {
            }
            case RunEvent.DocumentRead ignored -> {
            }
            case RunEvent.DictionaryRead ignored -> {
            }
            case RunEvent.DictionaryRefused ignored -> {
            }
            case RunEvent.FaultFound ignored -> {
            }
            case RunEvent.ReplyNotJudged ignored -> {
            }
        }
    }

    /** Every phase the run announced, in the order they started. */
    List<Phase> all() {
        return List.copyOf(phases);
    }

    private void closeWhatIsOpen(Instant at, boolean cutShort) {
        if (open != null) {
            open.finish(at, cutShort);
            open = null;
        }
    }

    /**
     * One phase of a run and what it achieved. Its fields are plain: one thread delivers every
     * event.
     */
    static final class Phase {

        private final String name;
        private final Instant startedAt;
        private Instant finishedAt;
        private boolean cutShort;
        private int requests;
        private final Set<OperationId> operations = new LinkedHashSet<>();
        private final Set<OperationId> answering2xx = new LinkedHashSet<>();
        private final SortedMap<String, Integer> repliesByClass = new TreeMap<>();

        private Phase(String name, Instant startedAt) {
            this.name = name;
            this.startedAt = startedAt;
        }

        private void countRequest(OperationId operation) {
            requests++;
            operations.add(operation);
        }

        private void countReply(Interaction interaction) {
            repliesByClass.merge(StatusClass.of(interaction), 1, Integer::sum);
            interaction.statusCode().filter(StatusCodes::isSuccess).ifPresent(status ->
                    answering2xx.add(interaction.testCase().operation()));
        }

        private void finish(Instant at, boolean wasCutShort) {
            this.finishedAt = at;
            this.cutShort = wasCutShort;
        }

        String name() {
            return name;
        }

        Instant startedAt() {
            return startedAt;
        }

        /** When it ended, or when it started if it has not ended. */
        Instant finishedAt() {
            return finishedAt == null ? startedAt : finishedAt;
        }

        Duration elapsed() {
            return Duration.between(startedAt, finishedAt());
        }

        /**
         * Whether it ended cut short: as the run announced, or because another phase started or the
         * run finished while it was open.
         */
        boolean cutShort() {
            return cutShort;
        }

        /** How many requests were sent during it. */
        int requests() {
            return requests;
        }

        /** How many operations those requests went to. */
        int operations() {
            return operations.size();
        }

        /** How many operations answered at least one of those requests with a 2xx. */
        int operationsAnswering2xx() {
            return answering2xx.size();
        }

        /**
         * How many of its requests ended in each class of status code, ordered by name, which puts
         * {@link StatusClass#NO_REPLY} last.
         */
        SortedMap<String, Integer> repliesByClass() {
            return new TreeMap<>(repliesByClass);
        }
    }
}
