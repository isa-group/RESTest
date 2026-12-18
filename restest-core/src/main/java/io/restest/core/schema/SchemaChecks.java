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
 * Checks the schema records share: they refuse a negative count, such as {@code minItems: -1}, and
 * bounds that contradict each other on their face, such as {@code minLength: 5} with
 * {@code maxLength: 3}. Bounds that pass may still allow no value, such as
 * {@code type: integer, minimum: 1.2, maximum: 1.8}.
 */
final class SchemaChecks {

    private SchemaChecks() {
    }

    /** Refuses a negative count; an absent one passes. */
    static Optional<Integer> nonNegative(Optional<Integer> value, String what) {
        Objects.requireNonNull(value, what);
        value.ifPresent(count -> {
            if (count < 0) {
                throw new IllegalArgumentException(what + " cannot be negative: " + count);
            }
        });
        return value;
    }

    /** Requires a lower bound not to exceed an upper bound, when both are present. */
    static void ordered(Optional<Integer> lower, String lowerName,
            Optional<Integer> upper, String upperName) {
        if (lower.isPresent() && upper.isPresent() && lower.get() > upper.get()) {
            throw new IllegalArgumentException(lowerName + " (" + lower.get() + ") is greater than "
                    + upperName + " (" + upper.get() + "), so no value can satisfy both");
        }
    }

    /**
     * Refuses bounds that leave no number between them: {@code minimum: 5} with {@code maximum: 5}
     * passes, and {@code exclusiveMinimum: 5} with {@code maximum: 5} is refused.
     */
    static void numericRange(Optional<BigDecimal> minimum, Optional<BigDecimal> exclusiveMinimum,
            Optional<BigDecimal> maximum, Optional<BigDecimal> exclusiveMaximum) {
        requireOrdered(minimum, "minimum", maximum, "maximum", false);
        requireOrdered(exclusiveMinimum, "exclusiveMinimum", maximum, "maximum", true);
        requireOrdered(minimum, "minimum", exclusiveMaximum, "exclusiveMaximum", true);
        requireOrdered(exclusiveMinimum, "exclusiveMinimum", exclusiveMaximum, "exclusiveMaximum",
                true);
    }

    private static void requireOrdered(Optional<BigDecimal> lower, String lowerName,
            Optional<BigDecimal> upper, String upperName, boolean exclusive) {
        if (lower.isEmpty() || upper.isEmpty()) {
            return;
        }
        int order = lower.get().compareTo(upper.get());
        if (order > 0 || (exclusive && order == 0)) {
            throw new IllegalArgumentException(lowerName + " (" + lower.get().toPlainString()
                    + ") leaves nothing below " + upperName + " (" + upper.get().toPlainString()
                    + "), so no value can satisfy both");
        }
    }
}
