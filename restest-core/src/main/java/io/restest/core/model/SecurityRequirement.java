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
package io.restest.core.model;

import io.restest.core.internal.Copies;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The {@code security} a document states, for the whole API or for one operation: alternatives, any
 * one of which a request may satisfy, each naming the {@link SecurityScheme}s it needs at once. An
 * alternative that names none lets a request prove nothing, and no alternative at all,
 * {@code security: []}, asks for nothing.
 */
public record SecurityRequirement(List<Set<String>> alternatives) {

    public SecurityRequirement {
        Objects.requireNonNull(alternatives, "alternatives");
        alternatives = alternatives.stream()
                .map(alternative -> Copies.orderedSet(alternative, "an alternative"))
                .toList();
    }

    /** What {@code security: []} says: nothing has to be proved. */
    public static SecurityRequirement none() {
        return new SecurityRequirement(List.of());
    }

    /**
     * Whether there is no alternative, as {@code security: []} states. An alternative that names no
     * scheme, {@code security: [{}]}, also lets a request prove nothing, and gives false.
     */
    public boolean asksForNothing() {
        return alternatives.isEmpty();
    }

    /** Every scheme some alternative names, each once, in the order the document names them. */
    public Set<String> schemesNamed() {
        Set<String> named = new LinkedHashSet<>();
        alternatives.forEach(named::addAll);
        return Copies.orderedSet(named, "the schemes named");
    }
}
