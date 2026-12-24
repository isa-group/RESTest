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
package io.restest.gen;

import io.restest.core.event.RunEvent;
import io.restest.core.event.RunListener;
import io.restest.core.execution.Intent;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.InteractionId;
import io.restest.core.execution.StatusCodes;
import io.restest.core.execution.TestCase;
import io.restest.core.model.ApiModel;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.OperationId;
import io.restest.core.settings.MutationSettings;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.random.RandomGenerator;

/**
 * The requests the API accepted, kept by operation so that a strategy that mutates can send one
 * again with one thing changed.
 *
 * <p>It listens to every reply, and keeps the requests {@link #worthLearningFrom} accepts, the
 * latest ones per operation, as many as the settings say. Replies are heard on the thread that
 * carries the events and requests are taken on the one that builds them; the list of an operation
 * is replaced whole, so a reader always sees a complete list.
 */
final class AcceptedRequests implements RunListener {

    private final ApiModel model;
    private final MutationSettings settings;
    private final ConcurrentMap<OperationId, List<Accepted>> byOperation =
            new ConcurrentHashMap<>();

    /**
     * An empty memory of accepted requests.
     *
     * @param model the API being tested, which says which operations delete things
     * @param settings how many requests are kept for each operation
     */
    AcceptedRequests(ApiModel model, MutationSettings settings) {
        this.model = Objects.requireNonNull(model, "model");
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    @Override
    public void on(RunEvent event) {
        Objects.requireNonNull(event, "event");
        if (!(event instanceof RunEvent.InteractionCompleted completed)) {
            return;
        }
        Interaction interaction = completed.interaction();
        TestCase testCase = interaction.testCase();
        if (!worthLearningFrom(model, interaction)) {
            return;
        }
        byOperation.compute(testCase.operation(), (ignored, kept) -> {
            List<Accepted> latest = new ArrayList<>(kept == null ? List.of() : kept);
            latest.add(new Accepted(testCase, interaction.id()));
            while (latest.size() > settings.acceptedKept()) {
                latest.remove(0);
            }
            return List.copyOf(latest);
        });
    }

    /** The requests kept for this operation, the most recent last; empty when none is kept. */
    List<Accepted> of(OperationId operation) {
        return byOperation.getOrDefault(Objects.requireNonNull(operation, "operation"), List.of());
    }

    /**
     * One of the requests kept for this operation, chosen with these numbers; empty when none is
     * kept.
     */
    Optional<Accepted> oneOf(OperationId operation, RandomGenerator random) {
        List<Accepted> kept = of(operation);
        return kept.isEmpty()
                ? Optional.empty()
                : Optional.of(kept.get(random.nextInt(kept.size())));
    }

    /**
     * Whether a request the API answered is one to learn from: a success; not a mutation, so that a
     * change made to it is the only one; not a step of a series, which is its series' own; not
     * built to push at the API; and not a {@code DELETE}, since what it deleted is gone. While it
     * keeps accepted requests, {@link ObservedValues} applies it to them, not to a reply's values.
     *
     * @param model the API, which gives the method of the operation
     */
    static boolean worthLearningFrom(ApiModel model, Interaction interaction) {
        TestCase testCase = interaction.testCase();
        boolean accepted = interaction.statusCode().filter(StatusCodes::isSuccess).isPresent();
        return accepted
                && testCase.mutation().isEmpty()
                && testCase.sequence().isEmpty()
                && testCase.intent() != Intent.PUSHING
                && model.operation(testCase.operation())
                        .filter(operation -> operation.method() != HttpMethod.DELETE)
                        .isPresent();
    }

    /**
     * One request the API accepted, and the exchange in which it did.
     *
     * @param testCase what was sent
     * @param from the exchange that accepted it, which a change made to it names
     */
    record Accepted(TestCase testCase, InteractionId from) {

        Accepted {
            Objects.requireNonNull(testCase, "testCase");
            Objects.requireNonNull(from, "from");
        }
    }
}
