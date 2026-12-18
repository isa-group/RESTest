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
 * A shape RESTest could not represent, and why. Unlike {@link AnySchema}, it says nothing of what
 * the document allows.
 *
 * @param reason what could not be represented, fit to print, such as "a value declared as one of
 *     several plain JSON Schema types (string, integer) is not supported yet"
 */
public record UnsupportedSchema(SchemaMetadata metadata, String reason) implements CanonicalSchema {

    public UnsupportedSchema {
        Objects.requireNonNull(metadata, "metadata");
        Objects.requireNonNull(reason, "reason");
        if (reason.isBlank()) {
            throw new IllegalArgumentException(
                    "an unsupported schema must say what defeated it; a blank reason is a gap "
                            + "nobody can act on");
        }
    }

    /** An unrepresentable shape, with the reason it is unrepresentable. */
    public static UnsupportedSchema of(String reason) {
        return new UnsupportedSchema(SchemaMetadata.none(), reason);
    }
}
