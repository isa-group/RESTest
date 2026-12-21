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

import io.restest.core.gen.ValueProvider;
import io.restest.core.model.ApiModel;
import io.restest.core.settings.GenerationSettings;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.random.RandomGenerator;

/**
 * Turns the sources a plan names into the providers that fill in values: each source named by word
 * is found, each list named by name is looked up among the dictionaries of the run, and each
 * strategy is built in the arrangement the plan wrote.
 */
final class PlannedSources {

    private PlannedSources() {
    }

    /**
     * What every provider of a strategy is built from.
     *
     * @param dictionaries every list of values the run holds
     * @param random the source of the numbers every provider built from these draws on
     * @param observed what the API has returned so far, or {@code null} when the plan never asks
     *     for it
     * @param inventing the generation settings: what an invented value may look like, and how
     *     many times the observed source asks for a fresh value to put into a remembered thing
     */
    record Ingredients(List<Dictionary> dictionaries, ApiModel model, RandomGenerator random,
            ObservedValues observed, GenerationSettings inventing) {

        Ingredients drawingOn(RandomGenerator random) {
            return new Ingredients(dictionaries, model, random, observed, inventing);
        }
    }

    /** Whether a strategy of this plan names the source {@code observed}, in a group or alone. */
    static boolean namesWhatTheApiReturns(Campaign campaign) {
        return campaign.strategies().stream()
                .flatMap(strategy -> strategy.sources().stream())
                .flatMap(entry -> entry.sources().stream())
                .anyMatch(source -> source instanceof Campaign.Source.Builtin builtin
                        && builtin.which() == Campaign.Builtin.OBSERVED);
    }

    /**
     * One working strategy for each strategy of the plan that is kept, in the plan's order. A
     * strategy that pushes at the API is left out when the run lacks {@link FuzzingList}, RESTest's
     * own list of awkward values. Strategies with the same entries, in the same order and with the
     * same weights, share one provider.
     *
     * @throws IllegalArgumentException if a strategy that is kept names no source the run holds, or
     *     if every strategy is left out
     */
    static List<Strategy> strategiesFor(Campaign campaign, Ingredients ingredients) {
        List<Strategy> ways = new ArrayList<>();
        // Each provider remembers the spelling rules it has read, and reading one for the first
        // time draws numbers. Two providers for the same entries would draw apart, so a strategy
        // with its extra behaviour switched off would not build what its twin builds.
        Map<List<Campaign.Entry>, ValueProvider> built = new LinkedHashMap<>();
        for (Campaign.PlannedStrategy planned : campaign.strategies()) {
            if (pushesWithNothingToPushWith(planned, ingredients.dictionaries())) {
                continue;
            }
            ValueProvider values = built.computeIfAbsent(planned.sources(), same ->
                    valuesFor(planned, ingredients));
            if (values instanceof ValueProviderChain chain && chain.providers().isEmpty()) {
                // Every source it names is a list nobody handed over. If kept, it would still be
                // drawn for its share, and each of its requests would be abandoned unbuilt.
                throw new IllegalArgumentException("the strategy called '" + planned.name()
                        + "' names no source that this run has, so it could not fill in a single "
                        + "value");
            }
            ways.add(new Strategy(planned.name(), planned.share(), planned.pushesAtTheApi(),
                    values, planned.mutatesAccepted(), planned.sendsSequences()));
        }
        if (ways.isEmpty()) {
            // Falling back on another plan would make the summary claim that the person got the
            // plan they asked for.
            throw new IllegalArgumentException("every strategy in this plan pushes at the API, "
                    + "and this run holds no list of values to push with, so there is nothing for "
                    + "the run to do");
        }
        // The shares are counted against each other rather than out of a hundred, so dropping one
        // strategy leaves the rest in the same proportion to one another as the plan wrote them.
        return List.copyOf(ways);
    }

    // Without RESTest's own list, a strategy that pushes has none of the awkward values it is for,
    // only its other sources, so the run leaves it out. A missing dictionary of another name
    // leaves no strategy out.
    private static boolean pushesWithNothingToPushWith(Campaign.PlannedStrategy planned,
            List<Dictionary> dictionaries) {
        return planned.pushesAtTheApi() && dictionaries.stream()
                .noneMatch(held -> held.name().equals(FuzzingList.NAME));
    }

    /**
     * The same strategy with each group asked in turn rather than chosen among, ranked: the closed
     * list of accepted values, a value the API returned, a dictionary, the document's sample, its
     * default, then invention. A request with one chance should carry the best value there is.
     * Sources outside a group keep the place the plan gave them.
     */
    static Campaign.PlannedStrategy askedInTurn(Campaign.PlannedStrategy planned) {
        List<Campaign.Entry> inTurn = new ArrayList<>();
        for (Campaign.Entry entry : planned.sources()) {
            switch (entry) {
                case Campaign.Entry.Single single -> inTurn.add(single);
                case Campaign.Entry.Group group -> group.among().stream()
                        .map(Campaign.Share::source)
                        .sorted(Comparator.comparingInt(PlannedSources::trustedFirst))
                        .forEach(source -> inTurn.add(new Campaign.Entry.Single(source)));
            }
        }
        return new Campaign.PlannedStrategy(planned.name(), planned.share(), inTurn,
                planned.mutatesAccepted(), planned.sendsSequences());
    }

    // A closed list first, since nothing outside it may be sent; then a value the API handed back,
    // which names something that exists, such as an identifier the API generated and no document
    // can know.
    private static int trustedFirst(Campaign.Source source) {
        return switch (source) {
            case Campaign.Source.Builtin builtin -> switch (builtin.which()) {
                case ENUM -> 0;
                case OBSERVED -> 1;
                case EXAMPLE -> 3;
                case DEFAULT -> 4;
                case RANDOM -> 5;
            };
            case Campaign.Source.OneList ignored -> 2;
            case Campaign.Source.EveryListGiven ignored -> 2;
        };
    }

    /**
     * Where one strategy's values come from, drawing on the numbers of these ingredients. The
     * answer is a {@link ValueProviderChain} with no provider when the run holds none of the
     * sources the strategy names; each caller decides what that means.
     */
    static ValueProvider valuesFor(Campaign.PlannedStrategy planned, Ingredients ingredients) {
        // Invention asks the rest of the strategy about everything nested in a value, so the
        // strategy is built without it first, then again with it where the plan put it.
        ValueProvider knownValues = asPlanned(planned, ingredients, null);
        ValueProvider invention = new RandomValueProvider(ingredients.model(),
                ingredients.random(), knownValues, ingredients.inventing());
        return asPlanned(planned, ingredients,
                new Assembled(invention, ValueProviderChain.of(knownValues, invention)));
    }

    // everythingThisStrategyKnows is what the observed source asks when it fills a value of its
    // own: invention alone would ignore a closed list of accepted values that the document states.
    private record Assembled(ValueProvider invention, ValueProvider everythingThisStrategyKnows) {
    }

    // A null assembled leaves invention out and gives the observed source nothing to fill a
    // changed value with: that is how the strategy that invention consults is built.
    private static ValueProvider asPlanned(Campaign.PlannedStrategy planned,
            Ingredients ingredients, Assembled assembled) {
        List<ValueProvider> asked = new ArrayList<>();
        for (Campaign.Entry entry : planned.sources()) {
            switch (entry) {
                case Campaign.Entry.Single single -> built(single.source(), ingredients, assembled)
                        .ifPresent(asked::add);
                case Campaign.Entry.Group group -> {
                    List<WeightedGroup.Weighted> among = new ArrayList<>();
                    for (Campaign.Share share : group.among()) {
                        built(share.source(), ingredients, assembled)
                                .ifPresent(source -> among.add(
                                        new WeightedGroup.Weighted(source, share.weight())));
                    }
                    // With one source left there is nothing to choose between. A source goes
                    // missing when the plan names a list nobody handed over, and invention is
                    // missing while the strategy it consults is built.
                    if (among.size() == 1) {
                        asked.add(among.get(0).source());
                    } else if (!among.isEmpty()) {
                        asked.add(new WeightedGroup(among, ingredients.random()));
                    }
                }
            }
        }
        return ValueProviderChain.of(asked);
    }

    // One provider even for several dictionaries, which it asks in turn: a source in a group has
    // one weight, and a provider for each dictionary would give the source that weight each time.
    private static Optional<ValueProvider> built(Campaign.Source source, Ingredients ingredients,
            Assembled assembled) {
        RandomGenerator random = ingredients.random();
        return switch (source) {
            case Campaign.Source.Builtin builtin -> switch (builtin.which()) {
                case ENUM -> Optional.of(DeclaredValueProvider.onlyTheAcceptedList(random));
                case EXAMPLE -> Optional.of(new ExampleValueProvider(random));
                case DEFAULT -> Optional.of(DeclaredValueProvider.onlyTheStatedDefault(random));
                case OBSERVED -> Optional.ofNullable(ingredients.observed()).map(memory ->
                        new ObservedValueProvider(ingredients.model(), memory, random,
                                assembled == null ? null : assembled.everythingThisStrategyKnows(),
                                ingredients.inventing().changedValueAttempts()));
                case RANDOM -> Optional.ofNullable(assembled).map(Assembled::invention);
            };
            case Campaign.Source.OneList list -> asOne(ingredients.dictionaries().stream()
                    .filter(held -> held.name().equals(list.name())).toList(), random);
            // Every dictionary of the run except RESTest's own list, whose values are there to push
            // at the API. A strategy of kind fuzzing draws on that list through a OneList source.
            case Campaign.Source.EveryListGiven ignored -> asOne(ingredients.dictionaries().stream()
                    .filter(held -> !held.name().equals(FuzzingList.NAME)).toList(), random);
        };
    }

    private static Optional<ValueProvider> asOne(List<Dictionary> lists, RandomGenerator random) {
        if (lists.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(ValueProviderChain.of(lists.stream()
                .map(held -> (ValueProvider) new DictionaryValueProvider(held, random)).toList()));
    }
}
