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

import io.restest.core.json.JsonValue;
import io.restest.core.model.OperationId;
import io.restest.core.model.ParameterLocation;
import io.restest.core.schema.CanonicalSchema;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * What a source of values is asked: a value for one parameter, the body, or a piece of either.
 *
 * @param name the parameter's name, {@code body} for the body, or the last named segment of a
 *     piece: {@code email} in {@code body.owner.email}, {@code tags} in {@code tags[]}
 * @param path the way to the value: {@code ownerId}, {@code body}, {@code body.owner.email}, or
 *     {@code body.tags[].label}, where {@code []} stands for every element of a list
 * @param schema the shape of the value; it can be a {@link io.restest.core.schema.SchemaReference},
 *     such as when the document names a shape it never declares, or declares one name as another
 * @param examples those of the parameter, or of the body's media type; empty for a piece
 * @param shape the name of the shape, when the document refers to it by name
 */
public record ValueRequest(
        OperationId operation,
        String name,
        String path,
        ParameterLocation location,
        CanonicalSchema schema,
        List<JsonValue> examples,
        Optional<String> shape) {

    /**
     * The name and the first segment of the path of a request body, which has no name in OpenAPI
     * 3. With {@link #PATH_SEPARATOR} and {@link #EVERY_ELEMENT}, it spells the paths a dictionary
     * names, such as {@code body.tags[].label}.
     */
    public static final String THE_BODY = "body";

    /** What separates one segment of a path from the next. */
    public static final String PATH_SEPARATOR = ".";

    /** Stands for every element of a list in a path, in place of an index. */
    public static final String EVERY_ELEMENT = "[]";

    public ValueRequest {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(location, "location");
        Objects.requireNonNull(schema, "schema");
        Objects.requireNonNull(examples, "examples");
        Objects.requireNonNull(shape, "shape");
        examples = List.copyOf(examples);
        if (name.isBlank()) {
            throw new IllegalArgumentException("a value is asked for by the name of a parameter");
        }
        if (path.isBlank()) {
            throw new IllegalArgumentException("a value is asked for by the way down to it");
        }
    }

    /** A question about a parameter with no examples of its own; its path is its name. */
    public static ValueRequest of(OperationId operation, String name, ParameterLocation location,
            CanonicalSchema schema) {
        return new ValueRequest(operation, name, name, location, schema, List.of(),
                Optional.empty());
    }

    /** A question about a parameter with examples of its own; its path is its name. */
    public static ValueRequest of(OperationId operation, String name, ParameterLocation location,
            CanonicalSchema schema, List<JsonValue> examples) {
        return new ValueRequest(operation, name, name, location, schema, examples,
                Optional.empty());
    }

    /** The same question about another shape of the value, such as an alternative of a choice. */
    public ValueRequest about(CanonicalSchema value) {
        return new ValueRequest(operation, name, path, location, value, examples, shape);
    }

    /**
     * The same question about the shape declared under {@code named}, which becomes
     * {@link #shape()}.
     */
    public ValueRequest aboutTheShapeNamed(String named, CanonicalSchema value) {
        return new ValueRequest(operation, name, path, location, value, examples,
                Optional.of(Objects.requireNonNull(named, "named")));
    }

    /**
     * The question about one property of the value, such as {@code email}: the name becomes
     * {@code email}, the path gains {@code .email}, and the examples and {@code shape} of the whole
     * are dropped.
     */
    public ValueRequest about(String property, CanonicalSchema value) {
        return new ValueRequest(operation, property, path + PATH_SEPARATOR + property, location, value,
                List.of(), Optional.empty());
    }

    /**
     * The question about the elements of the list that is the value: the path gains {@code []}, the
     * name stays, and the examples and {@code shape} of the whole are dropped.
     */
    public ValueRequest aboutAPieceOf(CanonicalSchema value) {
        return new ValueRequest(operation, name, path + EVERY_ELEMENT, location, value, List.of(),
                Optional.empty());
    }
}
