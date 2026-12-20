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

import io.restest.core.model.ParameterLocation;
import java.util.Objects;

/**
 * The one change that made a {@link TestCase} out of a request the API had accepted, such as a
 * required value left out or a number past its bound. The rest of the request is as accepted, so
 * what the API does can be put down to the change.
 *
 * @param of the interaction in which the API accepted the request this was made from
 * @param operator the kind of change, by the name of the switch that turns it off, such as
 *     {@code dropRequired}
 * @param location where the changed value is, or, for a value moved, where it was declared
 * @param path the way to the value: the name of a parameter, or {@code body.owner.email} and
 *     {@code body.tags[].label} in the body, {@code []} for an element of a list
 * @param description the change in words, for a person reading a stored run
 */
public record Mutation(InteractionId of, String operator, ParameterLocation location, String path,
        String description) {

    public Mutation {
        Objects.requireNonNull(of, "of");
        Objects.requireNonNull(operator, "operator");
        Objects.requireNonNull(location, "location");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(description, "description");
        if (operator.isBlank()) {
            throw new IllegalArgumentException("a change names the kind of change it was");
        }
        if (path.isBlank()) {
            throw new IllegalArgumentException("a change names the value it was made to");
        }
        if (description.isBlank()) {
            throw new IllegalArgumentException("a change says in words what it was");
        }
    }
}
