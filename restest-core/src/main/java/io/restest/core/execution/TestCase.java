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

import io.restest.core.model.OperationId;
import io.restest.core.model.ParameterLocation;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * One test to run: the operation to call and the value of each of its inputs. It is data, built
 * once and never changed, and names its operation by {@link OperationId}, so that a stored test
 * case can be read back without the model of the API. Besides its values it says what was expected
 * of the API, and, when it was made by changing a request the API accepted or is a step of a series
 * about a thing the run created, the change or the step: facts the request does not show.
 *
 * @param parameterValues the value of each parameter it supplies, one for a parameter at most
 * @param body absent when the operation takes none or none was chosen
 * @param mutation absent when it was not made by changing an accepted request
 * @param sequence absent when it is no step of a series
 */
public record TestCase(
        TestCaseId id,
        OperationId operation,
        List<ParameterValue> parameterValues,
        Optional<BodyValue> body,
        Intent intent,
        Optional<Mutation> mutation,
        Optional<SequenceStep> sequence) {

    public TestCase {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(parameterValues, "parameterValues");
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(intent, "intent");
        Objects.requireNonNull(mutation, "mutation");
        Objects.requireNonNull(sequence, "sequence");
        parameterValues = List.copyOf(parameterValues);
        rejectDuplicateParameterValues(parameterValues);
        rejectContradictions(intent, mutation, sequence);
    }

    /** A fresh test case with no body, expecting nothing in particular. */
    public static TestCase of(OperationId operation, List<ParameterValue> parameterValues) {
        return of(operation, parameterValues, Optional.empty(), Intent.UNKNOWN);
    }

    /** A fresh test case with a body, expecting nothing in particular. */
    public static TestCase of(OperationId operation, List<ParameterValue> parameterValues,
            BodyValue body) {
        return of(operation, parameterValues, Optional.of(Objects.requireNonNull(body, "body")),
                Intent.UNKNOWN);
    }

    /**
     * A fresh test case built from nothing; {@code intent} cannot be
     * {@link Intent#REFUSAL_EXPECTED}, which needs a change or a step to name its reason.
     */
    public static TestCase of(OperationId operation, List<ParameterValue> parameterValues,
            Optional<BodyValue> body, Intent intent) {
        return new TestCase(TestCaseId.generate(), operation, parameterValues, body, intent,
                Optional.empty(), Optional.empty());
    }

    /**
     * A fresh test case made by changing a request the API had accepted, as {@code mutation} says:
     * the same operation, with the values of that request but the changed one; {@code intent} is
     * {@link Intent#REFUSAL_EXPECTED} or {@link Intent#UNKNOWN}.
     */
    public static TestCase changed(OperationId operation, List<ParameterValue> parameterValues,
            Optional<BodyValue> body, Intent intent, Mutation mutation) {
        return new TestCase(TestCaseId.generate(), operation, parameterValues, body, intent,
                Optional.of(Objects.requireNonNull(mutation, "mutation")), Optional.empty());
    }

    /**
     * A fresh test case that is {@code step} of a series about a thing the run created;
     * {@code intent} is {@link Intent#REFUSAL_EXPECTED} when the steps before mean the API should
     * refuse it, such as after a deletion, or {@link Intent#UNKNOWN}.
     */
    public static TestCase stepOf(OperationId operation, List<ParameterValue> parameterValues,
            Optional<BodyValue> body, Intent intent, SequenceStep step) {
        return new TestCase(TestCaseId.generate(), operation, parameterValues, body, intent,
                Optional.empty(), Optional.of(Objects.requireNonNull(step, "step")));
    }

    /**
     * The value of the parameter {@code name} in {@code location}, if this test case supplies one.
     * The name is matched with its case, as OpenAPI declares parameter names case sensitive.
     */
    public Optional<ParameterValue> parameterValue(String name, ParameterLocation location) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(location, "location");
        return parameterValues.stream()
                .filter(value -> value.location() == location && value.name().equals(name))
                .findFirst();
    }

    // What a changed request or a step expects comes from its change or the steps before it: a
    // refusal or nothing in particular. A request is not both a change and a step: each would give
    // its own reason.
    private static void rejectContradictions(Intent intent, Optional<Mutation> mutation,
            Optional<SequenceStep> sequence) {
        // A step names what came before it only from its second on: the first follows nothing.
        boolean namesWhatCameBefore = sequence.filter(step -> !step.follows().isEmpty())
                .isPresent();
        if (intent == Intent.REFUSAL_EXPECTED && mutation.isEmpty() && !namesWhatCameBefore) {
            throw new IllegalArgumentException("a test case expecting to be refused says what it "
                    + "broke, or what came before it, and this one names neither");
        }
        if (mutation.isPresent() && sequence.isPresent()) {
            throw new IllegalArgumentException("a test case is either a change made to an accepted "
                    + "request or a step of a series, not both");
        }
        if (mutation.isPresent()
                && (intent == Intent.ACCEPTABLE || intent == Intent.PUSHING)) {
            throw new IllegalArgumentException("a test case made by changing one thing in an "
                    + "accepted request either expects a refusal or expects nothing in particular, "
                    + "not " + intent);
        }
        if (sequence.isPresent()
                && (intent == Intent.ACCEPTABLE || intent == Intent.PUSHING)) {
            throw new IllegalArgumentException("a step of a series either expects a refusal or "
                    + "expects nothing in particular, not " + intent);
        }
    }

    // parameterValue would answer only the first of two values given one parameter.
    private static void rejectDuplicateParameterValues(List<ParameterValue> values) {
        Set<String> seen = new HashSet<>();
        for (ParameterValue value : values) {
            if (!seen.add(value.location() + " " + value.name())) {
                throw new IllegalArgumentException("the parameter '" + value.name()
                        + "' is given two values in " + value.location());
            }
        }
    }
}
