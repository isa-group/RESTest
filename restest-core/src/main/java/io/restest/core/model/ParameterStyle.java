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

import java.util.Objects;

/** The {@code style} of a parameter, which with {@code explode} says how its value is written. */
public enum ParameterStyle {
    /** {@code ;name=value}, path only. */
    MATRIX,
    /** {@code .value}, path only. */
    LABEL,
    /** {@code name=value}, the default for query and cookie parameters. */
    FORM,
    /** {@code value}, the default for path and header parameters. */
    SIMPLE,
    /** Space-separated array values, query only. */
    SPACE_DELIMITED,
    /** Pipe-separated array values, query only. */
    PIPE_DELIMITED,
    /** {@code name[property]=value} for objects, query only. */
    DEEP_OBJECT;

    /**
     * The style OpenAPI gives a parameter in that location that names none.
     *
     * @throws IllegalArgumentException for {@link ParameterLocation#BODY}
     */
    public static ParameterStyle defaultFor(ParameterLocation location) {
        return switch (Objects.requireNonNull(location, "location")) {
            case PATH, HEADER -> SIMPLE;
            case QUERY, COOKIE -> FORM;
            case BODY -> throw new IllegalArgumentException(
                    "a request body has a media type rather than a parameter style");
        };
    }

    /** The style as a document writes it, such as {@code deepObject}. */
    public String written() {
        return switch (this) {
            case MATRIX -> "matrix";
            case LABEL -> "label";
            case FORM -> "form";
            case SIMPLE -> "simple";
            case SPACE_DELIMITED -> "spaceDelimited";
            case PIPE_DELIMITED -> "pipeDelimited";
            case DEEP_OBJECT -> "deepObject";
        };
    }

    /**
     * The default of {@code explode} that OpenAPI gives this style: true for {@link #FORM} alone.
     */
    public boolean explodesByDefault() {
        return this == FORM;
    }
}
