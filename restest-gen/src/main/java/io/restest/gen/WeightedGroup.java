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

import io.restest.core.gen.GeneratedValue;
import io.restest.core.gen.ValueProvider;
import io.restest.core.gen.ValueRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.random.RandomGenerator;

/**
 * Several sources of values, all asked, with one of the values they offer chosen by chance in
 * proportion to the weights of the sources that offered one.
 *
 * <p>Unlike {@link ValueProviderChain}, which takes the first value offered, it hears every source:
 * a parameter with one sample in the document would otherwise get that sample in every request. A
 * source that offers none takes no part in the choice, so the shares a run achieves can differ from
 * the weights of the plan.
 */
public final class WeightedGroup implements ValueProvider {

    /** One source and how much of the choice it gets when it offers a value. */
    public record Weighted(ValueProvider source, int weight) {

        public Weighted {
            Objects.requireNonNull(source, "source");
            if (weight <= 0) {
                throw new IllegalArgumentException("a source given no weight would never be "
                        + "chosen, so leaving it out is the way to say that: " + source.name()
                        + " asked for " + weight);
            }
        }
    }

    private final List<Weighted> sources;
    private final RandomGenerator random;

    /** A group of these sources, choosing with these numbers. */
    public WeightedGroup(List<Weighted> sources, RandomGenerator random) {
        Objects.requireNonNull(sources, "sources");
        this.random = Objects.requireNonNull(random, "random");
        if (sources.isEmpty()) {
            throw new IllegalArgumentException("a group of sources with nothing in it would answer "
                    + "nothing, every time");
        }
        this.sources = List.copyOf(sources);
    }

    @Override
    public Optional<GeneratedValue> offer(ValueRequest request) {
        Objects.requireNonNull(request, "request");
        List<GeneratedValue> offeredValues = new ArrayList<>();
        List<Integer> weights = new ArrayList<>();
        int total = 0;
        for (Weighted held : sources) {
            // A source that throws counts as one that offers nothing, as in ValueProviderChain, so
            // that a broken source does not end the run.
            Optional<GeneratedValue> offered;
            try {
                offered = held.source().offer(request);
            } catch (RuntimeException broken) {
                offered = Optional.empty();
            }
            if (offered.isPresent()) {
                offeredValues.add(offered.get());
                weights.add(held.weight());
                total += held.weight();
            }
        }
        if (offeredValues.isEmpty()) {
            return Optional.empty();
        }
        int drawn = random.nextInt(total);
        for (int at = 0; at < offeredValues.size(); at++) {
            drawn -= weights.get(at);
            if (drawn < 0) {
                return Optional.of(offeredValues.get(at));
            }
        }
        return Optional.of(offeredValues.get(offeredValues.size() - 1));
    }

    /** The sources this group asks, with their weights. */
    public List<Weighted> sources() {
        return sources;
    }

    @Override
    public String name() {
        return sources.stream().map(held -> held.source().name())
                .reduce((a, b) -> a + " or " + b).orElse("nothing");
    }
}
