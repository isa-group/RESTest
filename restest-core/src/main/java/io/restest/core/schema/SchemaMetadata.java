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

import io.restest.core.json.JsonValue;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * What a schema states about a value whatever its type, which every shape carries.
 *
 * @param nullable whether {@code null} is accepted: {@code nullable: true} in OpenAPI 3.0, or
 *     {@code "null"} among the types in 3.1
 * @param enumeration the values accepted; empty when the schema lists none
 * @param examples from {@code example} and {@code examples}; they constrain nothing, and may break
 *     the schema's own rules
 */
public record SchemaMetadata(
        Optional<String> description,
        boolean nullable,
        List<JsonValue> enumeration,
        Optional<JsonValue> defaultValue,
        List<JsonValue> examples,
        boolean deprecated,
        SchemaMetadata.Access access) {

    /** Which way a value travels, from {@code readOnly} and {@code writeOnly}. */
    public enum Access {
        /** Sent in requests and returned in responses. The default. */
        READ_WRITE,
        /** Returned in responses only. {@code readOnly: true}. */
        READ_ONLY,
        /** Sent in requests only. {@code writeOnly: true}. */
        WRITE_ONLY
    }

    private static final SchemaMetadata NONE = new SchemaMetadata(Optional.empty(), false,
            List.of(), Optional.empty(), List.of(), false, Access.READ_WRITE);

    public SchemaMetadata {
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(enumeration, "enumeration");
        Objects.requireNonNull(defaultValue, "defaultValue");
        Objects.requireNonNull(examples, "examples");
        Objects.requireNonNull(access, "access");
        enumeration = List.copyOf(enumeration);
        examples = List.copyOf(examples);
    }

    /**
     * Nothing stated: not nullable, not enumerated, no default, no sample values, readable and
     * writable.
     */
    public static SchemaMetadata none() {
        return NONE;
    }

    public SchemaMetadata withNullable(boolean value) {
        return new SchemaMetadata(description, value, enumeration, defaultValue, examples,
                deprecated, access);
    }

    public SchemaMetadata withEnumeration(List<JsonValue> values) {
        return new SchemaMetadata(description, nullable, values, defaultValue, examples, deprecated,
                access);
    }

    public SchemaMetadata withDefault(JsonValue value) {
        return new SchemaMetadata(description, nullable, enumeration,
                Optional.of(Objects.requireNonNull(value, "value")), examples, deprecated, access);
    }

    public SchemaMetadata withExamples(List<JsonValue> values) {
        return new SchemaMetadata(description, nullable, enumeration, defaultValue, values,
                deprecated, access);
    }

    public SchemaMetadata withDescription(String text) {
        return new SchemaMetadata(Optional.of(Objects.requireNonNull(text, "text")), nullable,
                enumeration, defaultValue, examples, deprecated, access);
    }

    public SchemaMetadata withAccess(Access value) {
        return new SchemaMetadata(description, nullable, enumeration, defaultValue, examples,
                deprecated, Objects.requireNonNull(value, "value"));
    }

    public boolean isEnumerated() {
        return !enumeration.isEmpty();
    }
}
