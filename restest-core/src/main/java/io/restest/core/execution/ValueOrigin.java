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
package io.restest.core.execution;

import java.util.Objects;
import java.util.Optional;

/**
 * Where a value of a {@link TestCase} came from: the document of the API ({@link Declared}),
 * something that made it ({@link Generated}), or an earlier interaction ({@link Derived}), out of
 * its reply or out of a request the API accepted in it.
 */
public sealed interface ValueOrigin {

    /**
     * A value the document stated, without saying which statement: what a run stored before the
     * statements were told apart reads back as.
     */
    ValueOrigin DECLARED = new Declared(Optional.empty());

    /**
     * A value the document states: a default, one of an enumeration, or an example.
     *
     * @param statement which of them; empty when not known, as for a run stored before they were
     *     told apart
     */
    record Declared(Optional<Statement> statement) implements ValueOrigin {

        public Declared {
            Objects.requireNonNull(statement, "statement");
        }

        /**
         * The three things a document states that give a value, kept apart because the value alone
         * cannot tell them apart: a default may also be one of an enumeration.
         */
        public enum Statement {
            /** The value the API uses when the caller sends none. */
            DEFAULT,
            /** One of the fixed set of values the API accepts. */
            ENUMERATION,
            /** A value the author of the document wrote down to show what a real one looks like. */
            EXAMPLE
        }
    }

    /** The origin of a value the document states as {@code statement}. */
    static Declared declared(Declared.Statement statement) {
        return new Declared(Optional.of(Objects.requireNonNull(statement, "statement")));
    }

    /**
     * Made by something other than the document or an earlier interaction, such as a source of
     * values or a kind of change.
     *
     * @param source its name, fit to print in a report; any text that is not blank
     */
    record Generated(String source) implements ValueOrigin {
        public Generated {
            Objects.requireNonNull(source, "source");
            if (source.isBlank()) {
                throw new IllegalArgumentException("a generated value must name what generated it");
            }
        }
    }

    /**
     * A value taken from an earlier interaction, out of its reply or out of a request the API
     * accepted in it: what a step that depends on an earlier one is built from. Nothing checks that
     * {@code from} has happened; a builder names an interaction whose reply it has read.
     *
     * @param from the interaction the value came from, rather than its test case, since the value
     *     came from that one exchange
     * @param description what was taken from it, in words for a person
     */
    record Derived(InteractionId from, String description) implements ValueOrigin {
        public Derived {
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(description, "description");
            if (description.isBlank()) {
                throw new IllegalArgumentException(
                        "a derived value must say what was taken from " + from);
            }
        }
    }
}
