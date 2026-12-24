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

import io.restest.core.gen.ValueRequest;
import io.restest.core.json.JsonValue;
import io.restest.core.schema.AnySchema;
import io.restest.core.schema.ArraySchema;
import io.restest.core.schema.BooleanSchema;
import io.restest.core.schema.CanonicalSchema;
import io.restest.core.schema.ChoiceSchema;
import io.restest.core.schema.NothingSchema;
import io.restest.core.schema.NullSchema;
import io.restest.core.schema.NumberKind;
import io.restest.core.schema.NumberSchema;
import io.restest.core.schema.ObjectSchema;
import io.restest.core.schema.SchemaReference;
import io.restest.core.schema.StringSchema;
import io.restest.core.schema.UnsupportedSchema;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * A dictionary keyed by kind of value, in the type names of JSON Schema: the values under
 * {@code string} are offered for every string, and those under {@code any} for every input. The
 * fuzzing list RESTest carries has this shape, since it knows no API.
 */
final class ValuesByKind implements Dictionary {

    /** The key whose values are offered for every input. */
    static final String ANY = "any";

    private final String name;
    private final Map<String, List<JsonValue>> values;

    ValuesByKind(String name, Map<String, List<JsonValue>> values) {
        this.name = Objects.requireNonNull(name, "name");
        this.values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }

    @Override
    public List<JsonValue> valuesFor(ValueRequest request) {
        Objects.requireNonNull(request, "request");
        List<JsonValue> found = new ArrayList<>(typeOf(request.schema())
                .map(kind -> values.getOrDefault(kind, List.of()))
                .orElse(List.of()));
        found.addAll(values.getOrDefault(ANY, List.of()));
        return List.copyOf(found);
    }

    // No kind for a choice, whose alternatives may differ in kind, nor for a shape that allows
    // anything or nothing or is not resolved or read: such an input gets the values under any.
    private static Optional<String> typeOf(CanonicalSchema schema) {
        return switch (schema) {
            case StringSchema ignored -> Optional.of("string");
            case NumberSchema number -> Optional.of(
                    number.kind() == NumberKind.INTEGER ? "integer" : "number");
            case BooleanSchema ignored -> Optional.of("boolean");
            case ArraySchema ignored -> Optional.of("array");
            case ObjectSchema ignored -> Optional.of("object");
            case NullSchema ignored -> Optional.of("null");
            case AnySchema ignored -> Optional.empty();
            case ChoiceSchema ignored -> Optional.empty();
            case NothingSchema ignored -> Optional.empty();
            case SchemaReference ignored -> Optional.empty();
            case UnsupportedSchema ignored -> Optional.empty();
        };
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public String toString() {
        return "dictionary '" + name + "' keyed by kind of value";
    }
}
