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
package io.restest.core.schema;

import java.util.List;
import java.util.Objects;

/**
 * A value that may take any one of several shapes: a {@code oneOf} or an {@code anyOf}, which the
 * model does not tell apart.
 *
 * @param alternatives the shapes, in the document's order; a {@link SchemaReference} among them is
 *     how a recursive choice is held. Never empty
 */
public record ChoiceSchema(SchemaMetadata metadata, List<CanonicalSchema> alternatives)
        implements CanonicalSchema {

    public ChoiceSchema {
        Objects.requireNonNull(metadata, "metadata");
        Objects.requireNonNull(alternatives, "alternatives");
        alternatives = List.copyOf(alternatives);
        if (alternatives.isEmpty()) {
            throw new IllegalArgumentException(
                    "a choice offers at least one shape to choose from");
        }
    }

    /** A choice between the given shapes, with nothing else stated about the value. */
    public static ChoiceSchema of(List<CanonicalSchema> alternatives) {
        return new ChoiceSchema(SchemaMetadata.none(), alternatives);
    }
}
