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
package io.restest.core.store;

import io.restest.core.execution.StatusCodes;
import io.restest.core.model.OperationId;
import java.util.Objects;
import java.util.Optional;

/**
 * A question to a store: which interactions to give back. The conditions given all apply, and a
 * query with none asks for every interaction. A status code is the one
 * {@link io.restest.core.execution.Interaction#statusCode()} gives, which a reply broken off after
 * its status line has too. A method that adds a condition returns a new query.
 *
 * @param operation only those of this operation
 * @param statusCode only those with exactly this status code
 * @param statusClass only those whose status code starts with this digit, 1 to 5
 * @param outcome only those that ended this way
 * @param limit at most this many, the oldest first
 */
public record InteractionQuery(
        Optional<OperationId> operation,
        Optional<Integer> statusCode,
        Optional<Integer> statusClass,
        Optional<Outcome> outcome,
        Optional<Integer> limit) {

    /**
     * The three ways an interaction can end, one for each kind of
     * {@link io.restest.core.execution.InteractionOutcome}.
     */
    public enum Outcome {

        /** A whole reply came back, whatever it says. */
        ANSWERED,

        /** Part of a reply came back, but not a whole one. */
        MALFORMED,

        /**
         * No reply came back, such as when a connection was refused or cut, a time limit ran out,
         * an address could not be found, or the request was never sent.
         */
        FAILED
    }

    private static final InteractionQuery ALL = new InteractionQuery(Optional.empty(),
            Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());

    public InteractionQuery {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(statusCode, "statusCode");
        Objects.requireNonNull(statusClass, "statusClass");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(limit, "limit");
        statusCode.ifPresent(code -> {
            if (!StatusCodes.isHttpStatus(code)) {
                throw new IllegalArgumentException(
                        "an HTTP status code is between 100 and 599: " + code);
            }
        });
        statusClass.ifPresent(digit -> {
            if (digit < 1 || digit > 5) {
                throw new IllegalArgumentException("a class of status codes is named by its first "
                        + "digit, 1 to 5, not by " + digit);
            }
        });
        limit.ifPresent(count -> {
            if (count < 1) {
                throw new IllegalArgumentException(
                        "asking for at most " + count + " interactions is asking for none");
            }
        });
    }

    /** Everything the store holds. */
    public static InteractionQuery all() {
        return ALL;
    }

    public static InteractionQuery forOperation(OperationId operation) {
        return ALL.andOperation(operation);
    }

    public static InteractionQuery withStatus(int statusCode) {
        return ALL.andStatus(statusCode);
    }

    /** Every interaction whose status code is 500 to 599. */
    public static InteractionQuery serverErrors() {
        return ALL.andStatusClass(5);
    }

    /**
     * Every interaction that got no reply, {@link Outcome#FAILED}; a reply broken off is
     * {@link Outcome#MALFORMED}.
     */
    public static InteractionQuery neverAnswered() {
        return ALL.andOutcome(Outcome.FAILED);
    }

    public InteractionQuery andOperation(OperationId value) {
        return new InteractionQuery(Optional.of(Objects.requireNonNull(value, "value")), statusCode,
                statusClass, outcome, limit);
    }

    public InteractionQuery andStatus(int value) {
        return new InteractionQuery(operation, Optional.of(value), statusClass, outcome, limit);
    }

    public InteractionQuery andStatusClass(int firstDigit) {
        return new InteractionQuery(operation, statusCode, Optional.of(firstDigit), outcome, limit);
    }

    public InteractionQuery andOutcome(Outcome value) {
        return new InteractionQuery(operation, statusCode, statusClass,
                Optional.of(Objects.requireNonNull(value, "value")), limit);
    }

    public InteractionQuery limitedTo(int count) {
        return new InteractionQuery(operation, statusCode, statusClass, outcome,
                Optional.of(count));
    }

    /** Whether the query has no condition; a limit is not one. */
    public boolean isUnfiltered() {
        return operation.isEmpty() && statusCode.isEmpty() && statusClass.isEmpty()
                && outcome.isEmpty();
    }
}
