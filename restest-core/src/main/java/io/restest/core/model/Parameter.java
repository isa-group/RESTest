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
import java.util.Optional;

/**
 * One parameter of an operation. The document says how its value is written: by {@code style} and
 * {@code explode}, or as {@code mediaType}, such as JSON in a query string. A path parameter is
 * always required, and no parameter is in the body.
 *
 * @param mediaType normalised as every media type of the model
 * @param examples the parameter's own, apart from those of its schema, which OpenAPI says they
 *     override
 */
public record Parameter(
        String name,
        ParameterLocation location,
        boolean required,
        CanonicalSchema schema,
        ParameterStyle style,
        boolean explode,
        Optional<String> mediaType,
        Optional<String> description,
        List<JsonValue> examples) {

    public Parameter {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(location, "location");
        Objects.requireNonNull(schema, "schema");
        Objects.requireNonNull(style, "style");
        Objects.requireNonNull(mediaType, "mediaType");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(examples, "examples");
        examples = List.copyOf(examples);
        // Normalised as MediaTypes normalises every media type of the model, so that a comparison
        // with it needs no care for case or parameters.
        mediaType = mediaType.map(MediaTypes::normalise);
        if (name.isBlank()) {
            throw new IllegalArgumentException("a parameter has a name");
        }
        // ParameterLocation.BODY is for a value asked of a source, not for a parameter: a body is
        // the operation's RequestBodyModel, and nothing writes a parameter into it.
        if (location == ParameterLocation.BODY) {
            throw new IllegalArgumentException("'" + name + "' is declared in the body, and a body "
                    + "is not a parameter: it is the operation's request body");
        }
        // OpenAPI requires required: true for a path parameter, and no request can be built without
        // one; a document that leaves it out is read as if it said so.
        if (location == ParameterLocation.PATH) {
            required = true;
        }
    }

    /** A parameter with the default style and explode for its location. */
    public static Parameter of(String name, ParameterLocation location, boolean required,
            CanonicalSchema schema) {
        ParameterStyle style = ParameterStyle.defaultFor(location);
        return new Parameter(name, location, required, schema, style, style.explodesByDefault(),
                Optional.empty(), Optional.empty(), List.of());
    }

    /** A parameter whose value is serialised as the given media type rather than by style. */
    public static Parameter ofContent(String name, ParameterLocation location, boolean required,
            CanonicalSchema schema, String mediaType) {
        return new Parameter(name, location, required, schema,
                ParameterStyle.defaultFor(location), false,
                Optional.of(Objects.requireNonNull(mediaType, "mediaType")), Optional.empty(),
                List.of());
    }

    /** Whether the value is serialised as a media type rather than by style and explode. */
    public boolean isContentSerialised() {
        return mediaType.isPresent();
    }

    public Parameter withExamples(List<JsonValue> values) {
        return new Parameter(name, location, required, schema, style, explode, mediaType,
                description, values);
    }
}
