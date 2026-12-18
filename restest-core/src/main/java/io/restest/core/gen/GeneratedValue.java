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
package io.restest.core.gen;

import io.restest.core.execution.ValueOrigin;
import io.restest.core.json.JsonValue;
import java.util.Objects;

/** A value to put in a request, and where it came from. */
public record GeneratedValue(JsonValue value, ValueOrigin origin) {

    public GeneratedValue {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(origin, "origin");
    }

    /** A value the specification states, as a default, an allowed value or an example. */
    public static GeneratedValue declared(JsonValue value,
            ValueOrigin.Declared.Statement statement) {
        return new GeneratedValue(value, ValueOrigin.declared(statement));
    }

    /**
     * A value that a source made up or picked, named as a report prints it, such as {@code random}.
     */
    public static GeneratedValue generatedBy(JsonValue value, String source) {
        return new GeneratedValue(value, new ValueOrigin.Generated(source));
    }
}
