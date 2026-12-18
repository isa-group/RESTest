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
 * A value that can only be {@code null}: {@code type: "null"} of OpenAPI 3.1. A shape that also
 * accepts {@code null} says so with {@link SchemaMetadata#nullable()} instead.
 */
public record NullSchema(SchemaMetadata metadata) implements CanonicalSchema {

    public NullSchema {
        Objects.requireNonNull(metadata, "metadata");
    }

    /** The null-only schema. */
    public static NullSchema of() {
        return new NullSchema(SchemaMetadata.none());
    }
}
