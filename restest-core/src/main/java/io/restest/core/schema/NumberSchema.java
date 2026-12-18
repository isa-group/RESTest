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

import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;

/**
 * A number, whole or not, with the bounds the document states, kept as {@link BigDecimal} so that
 * none is rounded. A side may have both an inclusive and an exclusive bound, and both apply. An
 * OpenAPI 3.0 {@code exclusiveMinimum: true} beside {@code minimum: 5} arrives as an exclusive
 * minimum of 5, and a maximum the same way. Refuses a {@code multipleOf} that is not positive, and
 * bounds that leave no number between them.
 *
 * @param format such as {@code int32} or {@code double}, as the document writes it
 */
public record NumberSchema(
        SchemaMetadata metadata,
        NumberKind kind,
        Optional<BigDecimal> minimum,
        Optional<BigDecimal> exclusiveMinimum,
        Optional<BigDecimal> maximum,
        Optional<BigDecimal> exclusiveMaximum,
        Optional<BigDecimal> multipleOf,
        Optional<String> format) implements CanonicalSchema {

    public NumberSchema {
        Objects.requireNonNull(metadata, "metadata");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(minimum, "minimum");
        Objects.requireNonNull(exclusiveMinimum, "exclusiveMinimum");
        Objects.requireNonNull(maximum, "maximum");
        Objects.requireNonNull(exclusiveMaximum, "exclusiveMaximum");
        Objects.requireNonNull(multipleOf, "multipleOf");
        Objects.requireNonNull(format, "format");
        multipleOf.ifPresent(factor -> {
            if (factor.signum() <= 0) {
                throw new IllegalArgumentException(
                        "multipleOf must be greater than zero: " + factor.toPlainString());
            }
        });
        SchemaChecks.numericRange(minimum, exclusiveMinimum, maximum, exclusiveMaximum);
    }

    /** A number of the given kind, unbounded. */
    public static NumberSchema of(NumberKind kind) {
        return new NumberSchema(SchemaMetadata.none(), kind, Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    /** A number of the given kind, between the two bounds, both accepted. */
    public static NumberSchema between(NumberKind kind, BigDecimal minimum, BigDecimal maximum) {
        return new NumberSchema(SchemaMetadata.none(), kind,
                Optional.of(Objects.requireNonNull(minimum, "minimum")), Optional.empty(),
                Optional.of(Objects.requireNonNull(maximum, "maximum")), Optional.empty(),
                Optional.empty(), Optional.empty());
    }
}
