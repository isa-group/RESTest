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
package io.restest.core.execution;

import java.util.List;
import java.util.Objects;

/**
 * Where a {@link TestCase} stands in a short series of requests about a thing the run created, such
 * as read it, delete it and read it again, each built once the reply to the one before has come.
 * Some faults show only across requests, such as a thing still there after the API said it deleted
 * it. A series is its steps and the interactions they name; nothing records it whole.
 *
 * @param shape the kind of series, by the name of the switch that turns it off, such as
 *     {@code readAfterDelete}
 * @param step which step this is, the creation being the first
 * @param follows the earlier interactions of the series that this step was built from or is
 *     compared with, in the order they happened; empty for the first step
 */
public record SequenceStep(String shape, int step, List<InteractionId> follows,
        String description) {

    public SequenceStep {
        Objects.requireNonNull(shape, "shape");
        Objects.requireNonNull(follows, "follows");
        Objects.requireNonNull(description, "description");
        follows = List.copyOf(follows);
        if (shape.isBlank()) {
            throw new IllegalArgumentException("a step names the kind of series it belongs to");
        }
        if (step < 1) {
            throw new IllegalArgumentException("steps are counted from one, the creation: " + step);
        }
        if (step == 1 && !follows.isEmpty()) {
            throw new IllegalArgumentException("the first step of a series follows nothing");
        }
        if (step > 1 && follows.isEmpty()) {
            throw new IllegalArgumentException("a later step names the exchange it was built from");
        }
        if (description.isBlank()) {
            throw new IllegalArgumentException("a step says in words what it does");
        }
    }

    /** The first step of a series, the creation, which follows nothing. */
    public static SequenceStep first(String shape, String description) {
        return new SequenceStep(shape, 1, List.of(), description);
    }
}
