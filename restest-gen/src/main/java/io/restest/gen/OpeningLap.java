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

import io.restest.core.model.Operation;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * The steps of the opening lap, in which a run sends every operation it can test once: the reads of
 * a path with no gap, then every {@code POST}, then the reads of a path with a gap such as
 * {@code {petId}}, then every {@code PUT} and {@code PATCH}, and every {@code DELETE} last. A read
 * is a {@code GET}, {@code HEAD}, {@code OPTIONS}, {@code TRACE} or {@code QUERY}.
 *
 * <p>The {@link Scheduler} may wait for the answers between steps, so that a read can name what a
 * list or a creation just returned. A gap usually picks out one thing; where it does not, the
 * operation only goes one step later. Within a step, operations keep the order they are given in.
 */
final class OpeningLap {

    /** What one step of the round does, in the order the steps are taken. */
    enum Step {
        LISTS, CREATIONS, SINGLE_THINGS, CHANGES, DELETIONS
    }

    private OpeningLap() {
    }

    /**
     * These operations divided into the steps of the round: one list per step that has an
     * operation, in the order of {@link Step}, each in the order given.
     */
    static List<List<Operation>> steps(List<Operation> operations) {
        Map<Step, List<Operation>> byStep = new EnumMap<>(Step.class);
        for (Operation operation : operations) {
            byStep.computeIfAbsent(stepOf(operation), step -> new ArrayList<>()).add(operation);
        }
        // EnumMap walks its keys in the order the steps are declared, and a step with nothing in
        // it is never added, so no step is ever waited on for nothing.
        return byStep.values().stream().map(List::copyOf).toList();
    }

    /** Which step of the round this operation belongs to. */
    static Step stepOf(Operation operation) {
        return switch (operation.method()) {
            case GET, HEAD, OPTIONS, TRACE, QUERY ->
                    namesOneThing(operation) ? Step.SINGLE_THINGS : Step.LISTS;
            case POST -> Step.CREATIONS;
            case PUT, PATCH -> Step.CHANGES;
            case DELETE -> Step.DELETIONS;
        };
    }

    private static boolean namesOneThing(Operation operation) {
        return operation.path().contains("{");
    }
}
