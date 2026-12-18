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

import java.util.Objects;

/**
 * A reference to a shape the document declares by name, which is how a recursive shape is held.
 * {@link io.restest.core.model.ApiModel#resolve} gives the shape, or nothing for a name the
 * document does not declare.
 *
 * @param metadata what the document states beside {@code $ref}, which OpenAPI 3.1 allows
 * @param name the name the shape is declared under: {@code Pet} for
 *     {@code #/components/schemas/Pet}
 */
public record SchemaReference(SchemaMetadata metadata, String name) implements CanonicalSchema {

    public SchemaReference {
        Objects.requireNonNull(metadata, "metadata");
        Objects.requireNonNull(name, "name");
        if (name.isBlank()) {
            throw new IllegalArgumentException("a reference names the schema it refers to");
        }
    }

    /** A reference to the named schema. */
    public static SchemaReference to(String name) {
        return new SchemaReference(SchemaMetadata.none(), name);
    }
}
