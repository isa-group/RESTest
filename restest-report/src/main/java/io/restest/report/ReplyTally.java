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

import io.restest.core.execution.Intent;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.SequenceStep;
import io.restest.core.execution.StatusCodes;
import io.restest.core.execution.TestCase;
import io.restest.core.model.OperationId;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The requests of a run as the console's summary counts them: in all, to how many operations, by
 * {@link StatusClass}, how many pushed and how many changed an accepted request, and the steps of
 * series.
 */
final class ReplyTally {

    private final Set<OperationId> operations = new HashSet<>();
    private final Map<String, Long> byStatusClass = new TreeMap<>();
    private final Map<String, Long> stepsByShape = new LinkedHashMap<>();
    private long requests;
    private long pushing;
    private long changed;
    private long sequencesBegun;
    private long sequencesNotBegun;

    void note(Interaction interaction) {
        TestCase sent = interaction.testCase();
        requests++;
        operations.add(sent.operation());
        byStatusClass.merge(StatusClass.of(interaction), 1L, Long::sum);
        if (sent.intent() == Intent.PUSHING) {
            pushing++;
        }
        if (sent.mutation().isPresent()) {
            changed++;
        }
        sent.sequence().ifPresent(step -> noteStep(step, interaction));
    }

    private void noteStep(SequenceStep step, Interaction interaction) {
        // A creation the API did not accept begins no series, so it is not counted as a step.
        if (step.step() == 1 && !theApiAccepted(interaction)) {
            sequencesNotBegun++;
            return;
        }
        stepsByShape.merge(step.shape(), 1L, Long::sum);
        if (step.step() == 1) {
            sequencesBegun++;
        }
    }

    private static boolean theApiAccepted(Interaction interaction) {
        return interaction.statusCode().filter(StatusCodes::isSuccess).isPresent();
    }

    long requests() {
        return requests;
    }

    /** How many operations at least one request went to. */
    int operations() {
        return operations.size();
    }

    /**
     * How many requests ended in each class of status code, ordered by name, which puts
     * {@link StatusClass#NO_REPLY} last; a class no request ended in is absent.
     */
    Map<String, Long> byStatusClass() {
        return Collections.unmodifiableMap(byStatusClass);
    }

    /** How many requests the API answered with a status from 400 to 499. */
    long refusals() {
        return byStatusClass.getOrDefault("4xx", 0L);
    }

    /** How many requests were sent with {@link Intent#PUSHING}. */
    long pushing() {
        return pushing;
    }

    /** How many requests carried a mutation: one change to a request the API had accepted. */
    long changed() {
        return changed;
    }

    /**
     * How many steps of series were sent, by {@link SequenceStep#shape()} in the order first seen:
     * every creation the API accepted, and every step after one.
     */
    Map<String, Long> stepsByShape() {
        return Collections.unmodifiableMap(stepsByShape);
    }

    /** How many series began: the creations meant to begin one that the API accepted. */
    long sequencesBegun() {
        return sequencesBegun;
    }

    /** How many creations meant to begin a series the API did not accept, so that none began. */
    long sequencesNotBegun() {
        return sequencesNotBegun;
    }
}
