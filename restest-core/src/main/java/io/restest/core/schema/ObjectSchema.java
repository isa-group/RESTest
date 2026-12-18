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

import io.restest.core.internal.Copies;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * An object: its properties, the names it requires, and what it says of any other property.
 *
 * @param properties in the document's order
 * @param required in the document's order; a name need not be among {@code properties}
 * @param additionalProperties the shape of a property not declared; absent when any is allowed, as
 *     when the document says nothing or {@code true}, and a {@link NothingSchema} for {@code false}
 */
public record ObjectSchema(
        SchemaMetadata metadata,
        Map<String, CanonicalSchema> properties,
        Set<String> required,
        Optional<CanonicalSchema> additionalProperties,
        Optional<Integer> minProperties,
        Optional<Integer> maxProperties) implements CanonicalSchema {

    public ObjectSchema {
        Objects.requireNonNull(metadata, "metadata");
        Objects.requireNonNull(additionalProperties, "additionalProperties");
        properties = Copies.orderedMap(properties, "properties");
        required = Copies.orderedSet(required, "required");
        minProperties = SchemaChecks.nonNegative(minProperties, "minProperties");
        maxProperties = SchemaChecks.nonNegative(maxProperties, "maxProperties");
        SchemaChecks.ordered(minProperties, "minProperties", maxProperties, "maxProperties");
    }

    /** An object with the given properties, none of them required. */
    public static ObjectSchema of(Map<String, CanonicalSchema> properties) {
        return of(properties, Set.of());
    }

    public static ObjectSchema of(Map<String, CanonicalSchema> properties, Set<String> required) {
        return new ObjectSchema(SchemaMetadata.none(), properties, required, Optional.empty(),
                Optional.empty(), Optional.empty());
    }

    /** The same object, accepting no property beyond those declared. */
    public ObjectSchema closed() {
        return new ObjectSchema(metadata, properties, required, Optional.of(NothingSchema.of()),
                minProperties, maxProperties);
    }

    /** Whether a property not declared is refused: {@code additionalProperties: false}. */
    public boolean isClosed() {
        return additionalProperties.orElse(null) instanceof NothingSchema;
    }

    /** The shape of the named property, if it is declared. */
    public Optional<CanonicalSchema> property(String name) {
        return Optional.ofNullable(properties.get(Objects.requireNonNull(name, "name")));
    }

    public boolean isRequired(String name) {
        return required.contains(Objects.requireNonNull(name, "name"));
    }
}
