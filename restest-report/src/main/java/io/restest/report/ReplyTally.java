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
 * How the requests of a run were sent and answered, as the summary on the screen counts them: how
 * many, to how many operations, by family of status code ({@link StatusClass}), how many pushed at
 * the API with awkward values, how many changed one thing in an accepted request, and the steps of
 * series about a thing the run created.
 */
final class ReplyTally {

    private final Set<OperationId> operations = new HashSet<>();
    private final Map<String, Long> byFamily = new TreeMap<>();
    private final Map<String, Long> stepsByShape = new LinkedHashMap<>();
    private long requests;
    private long pushing;
    private long changed;
    private long seriesBegun;
    private long seriesNotBegun;

    /** Takes note of one request, answered or not. */
    void note(Interaction interaction) {
        TestCase sent = interaction.testCase();
        requests++;
        operations.add(sent.operation());
        byFamily.merge(StatusClass.of(interaction), 1L, Long::sum);
        if (sent.intent() == Intent.PUSHING) {
            pushing++;
        }
        if (sent.mutation().isPresent()) {
            changed++;
        }
        sent.sequence().ifPresent(step -> noteStep(step, interaction));
    }

    private void noteStep(SequenceStep step, Interaction interaction) {
        // A creation refused made nothing for a series to be about, so it is no step of one: it is
        // an ordinary request that did not work.
        if (step.step() == 1 && !theApiAccepted(interaction)) {
            seriesNotBegun++;
            return;
        }
        stepsByShape.merge(step.shape(), 1L, Long::sum);
        if (step.step() == 1) {
            seriesBegun++;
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
     * How many requests ended in each family of status code, in the order of the families' names,
     * which puts every family of codes before {@link StatusClass#NO_REPLY}; a family no request ended
     * in is absent.
     */
    Map<String, Long> byFamily() {
        return Collections.unmodifiableMap(byFamily);
    }

    /** How many requests the API refused: those answered with a code of the {@code 4xx} family. */
    long refusals() {
        return byFamily.getOrDefault("4xx", 0L);
    }

    /** How many requests were built to push at the API with awkward values throughout. */
    long pushing() {
        return pushing;
    }

    /** How many requests changed one thing in a request the API had accepted. */
    long changed() {
        return changed;
    }

    /**
     * How many steps of series were sent, by kind of series ({@link SequenceStep#shape()}), in the
     * order the kinds were first heard of: every creation the API accepted, and every step after
     * one.
     */
    Map<String, Long> stepsByShape() {
        return Collections.unmodifiableMap(stepsByShape);
    }

    /** How many series began: the creations meant to begin one that the API accepted. */
    long seriesBegun() {
        return seriesBegun;
    }

    /** How many creations meant to begin a series the API did not accept, so that none began. */
    long seriesNotBegun() {
        return seriesNotBegun;
    }
}
