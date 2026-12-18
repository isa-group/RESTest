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

import io.restest.core.json.JsonValue;
import io.restest.core.schema.CanonicalSchema;
import java.util.List;
import java.util.Objects;

/**
 * What a request body accepts in one media type: the shape, and the examples the document gives for
 * that media type, apart from those of the shape. An example may break the shape's own rules.
 */
public record BodyContent(CanonicalSchema schema, List<JsonValue> examples) {

    public BodyContent {
        Objects.requireNonNull(schema, "schema");
        Objects.requireNonNull(examples, "examples");
        examples = List.copyOf(examples);
    }

    /** A shape with no example beside it. */
    public static BodyContent of(CanonicalSchema schema) {
        return new BodyContent(schema, List.of());
    }
}
