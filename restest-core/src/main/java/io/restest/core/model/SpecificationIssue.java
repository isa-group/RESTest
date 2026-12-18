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
import java.util.Optional;

/**
 * Something in the document that RESTest could not use as written: where it is, what it cost and,
 * for every effect but {@link Effect#DOCUMENT}, the operation it concerns.
 *
 * @param location where in the document, such as {@code paths./pets.get.parameters[2]}
 */
public record SpecificationIssue(
        String location,
        String message,
        Optional<OperationId> operation,
        SpecificationIssue.Effect effect) {

    /** What a part of the document that could not be used as it is written cost. */
    public enum Effect {
        /** The operation is not being tested at all. */
        OPERATION_SKIPPED("operationSkipped"),
        /** The operation is kept, with less than the document says about it. */
        DEGRADED("degraded"),
        /**
         * The operation is kept whole, under a name of RESTest's own, since another operation
         * already has the name it would have had.
         */
        RENAMED("renamed"),
        /**
         * The operation is kept without a part that no request could carry, such as a path
         * parameter its path has no place for.
         */
        LEFT_OUT("leftOut"),
        /**
         * An issue with no operation: about the document as a whole, or about a part of it such as
         * a server, a named shape or a path.
         */
        DOCUMENT("document");

        private final String word;

        Effect(String word) {
            this.word = word;
        }

        /** The word a report writes for it, such as {@code leftOut}. */
        public String word() {
            return word;
        }
    }

    public SpecificationIssue {
        Objects.requireNonNull(location, "location");
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(effect, "effect");
        if (location.isBlank() || message.isBlank()) {
            throw new IllegalArgumentException(
                    "an issue that does not say where it is or what it is cannot be acted on");
        }
    }

    /** An operation that is not being tested at all. */
    public static SpecificationIssue skipped(String location, OperationId operation,
            String message) {
        return about(location, operation, message, Effect.OPERATION_SKIPPED);
    }

    /**
     * An operation kept with less than the document says. A reply set aside whole is located at the
     * reply, {@code paths./pets.get.responses.404}, and nothing else is:
     * {@link ApiModel#readInPart} relies on it.
     */
    public static SpecificationIssue degraded(String location, OperationId operation,
            String message) {
        return about(location, operation, message, Effect.DEGRADED);
    }

    /** An operation kept whole, under a name of RESTest's own. */
    public static SpecificationIssue renamed(String location, OperationId operation,
            String message) {
        return about(location, operation, message, Effect.RENAMED);
    }

    /** An operation kept without a part that no request could carry. */
    public static SpecificationIssue leftOut(String location, OperationId operation,
            String message) {
        return about(location, operation, message, Effect.LEFT_OUT);
    }

    private static SpecificationIssue about(String location, OperationId operation, String message,
            Effect effect) {
        return new SpecificationIssue(location, message,
                Optional.of(Objects.requireNonNull(operation, "operation")), effect);
    }

    /** An issue with no operation, of effect {@link Effect#DOCUMENT}. */
    public static SpecificationIssue document(String location, String message) {
        return new SpecificationIssue(location, message, Optional.empty(), Effect.DOCUMENT);
    }

    /** Whether this issue means an operation is not being tested. */
    public boolean skipsAnOperation() {
        return effect == Effect.OPERATION_SKIPPED;
    }

    @Override
    public String toString() {
        return location + ": " + message;
    }
}
