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

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The plan a run follows: its strategies, each with its share of the run and the sources of its
 * values, and the operations the run may send.
 *
 * <p>A strategy asks its sources in the order written and takes the first answer, except in a
 * group, where every source is asked and one answer is chosen by chance in proportion to the
 * weights. {@link CampaignDocument} reads a plan from a file, and {@link PlannedSources} builds the
 * providers its sources name.
 *
 * @param strategies the strategies, whose shares add up to {@link #WHOLE}
 * @param operations the operations the run may send
 */
public record Campaign(List<PlannedStrategy> strategies, WhichOperations operations) {

    /** What the shares of a plan's strategies, and the weights within any one group, add up to. */
    public static final int WHOLE = 100;

    public Campaign {
        Objects.requireNonNull(operations, "operations");
        strategies = List.copyOf(Objects.requireNonNull(strategies, "strategies"));
        if (strategies.isEmpty()) {
            throw new IllegalArgumentException("a plan with no strategies in it would build no "
                    + "requests at all");
        }
        List<String> named = strategies.stream().map(PlannedStrategy::name).toList();
        if (named.size() != Set.copyOf(named).size()) {
            throw new IllegalArgumentException("two strategies of a plan cannot share a name, "
                    + "because a report names them and a reader could not tell which is which: "
                    + named);
        }
        int shares = strategies.stream().mapToInt(PlannedStrategy::share).sum();
        if (shares != WHOLE) {
            throw new IllegalArgumentException("the shares of a plan's strategies are how it "
                    + "divides the run's time between them, so they add up to " + WHOLE
                    + "; these add up to " + shares);
        }
    }

    /**
     * One strategy of a plan as written; {@link Strategy} is what it becomes once its sources are
     * built.
     *
     * <p>A strategy that mutates sends again a request the API accepted with one thing changed, and
     * builds from its sources when there is none to change. One that sends series makes a creation
     * it builds the first request of a series about the thing created; it neither mutates nor draws
     * on the fuzzing list.
     *
     * @param share how often it builds the request of an ordinary turn, out of {@link #WHOLE}; the
     *     later requests of its series go ahead of the ordinary turns, so it takes more of the run
     *     than its share
     * @param sources where its values come from, asked in the order written
     */
    public record PlannedStrategy(String name, int share, List<Entry> sources,
            boolean mutatesAccepted, boolean sendsSequences) {

        public PlannedStrategy {
            Objects.requireNonNull(name, "name");
            sources = List.copyOf(Objects.requireNonNull(sources, "sources"));
            if (name.isBlank()) {
                throw new IllegalArgumentException("a strategy has a name, which a report prints");
            }
            if (share <= 0) {
                throw new IllegalArgumentException("a strategy given none of the time would never "
                        + "run, so leaving it out is the way to say that: " + name + " asked for "
                        + share);
            }
            if (sources.isEmpty()) {
                throw new IllegalArgumentException("a strategy with no sources of values could "
                        + "not fill in a single request: " + name);
            }
            if (mutatesAccepted && sendsSequences) {
                throw new IllegalArgumentException("a strategy either changes accepted requests or "
                        + "sends series of requests, not both: " + name);
            }
            if (sendsSequences && usesFuzzingList(sources)) {
                throw new IllegalArgumentException("a strategy that sends series builds them from "
                        + "values meant to work, so it cannot draw on the list of values called '"
                        + FuzzingList.NAME + "': " + name);
            }
        }

        /** A strategy that sends no series. */
        public PlannedStrategy(String name, int share, List<Entry> sources,
                boolean mutatesAccepted) {
            this(name, share, sources, mutatesAccepted, false);
        }

        /** A strategy that neither mutates nor sends series. */
        public PlannedStrategy(String name, int share, List<Entry> sources) {
            this(name, share, sources, false);
        }

        /**
         * Whether it pushes at the API: whether one of its sources is the fuzzing list, which the
         * kind {@code fuzzing} of a plan's file puts first.
         */
        public boolean pushesAtTheApi() {
            return usesFuzzingList(sources);
        }

        /** Whether it is ordinary: it does not push, change accepted requests or send series. */
        public boolean isOrdinary() {
            return !pushesAtTheApi() && !mutatesAccepted && !sendsSequences;
        }

        // Static because the compact constructor calls it, before the record's fields are set.
        private static boolean usesFuzzingList(List<Entry> sources) {
            return sources.stream().flatMap(entry -> entry.sources().stream())
                    .anyMatch(source -> source instanceof Source.OneList list
                            && list.name().equals(FuzzingList.NAME));
        }
    }

    /** One item of a strategy's sources: a single source, or a group to choose among. */
    public sealed interface Entry {

        /** The sources this item names, which is one of them or all of a group's. */
        List<Source> sources();

        /** One source, asked on its own. */
        record Single(Source source) implements Entry {

            public Single {
                Objects.requireNonNull(source, "source");
            }

            @Override
            public List<Source> sources() {
                return List.of(source);
            }
        }

        /** Several sources, all asked, one of their answers chosen in proportion to its weight. */
        record Group(List<Share> among) implements Entry {

            public Group {
                among = List.copyOf(Objects.requireNonNull(among, "among"));
                if (among.size() < 2) {
                    throw new IllegalArgumentException("a group of sources to choose between has "
                            + "at least two in it; one on its own is written as one on its own");
                }
                int weights = among.stream().mapToInt(Share::weight).sum();
                if (weights != WHOLE) {
                    throw new IllegalArgumentException("the weights in a group are how the choice "
                            + "between its sources is divided, so they add up to " + WHOLE
                            + "; these add up to " + weights);
                }
            }

            @Override
            public List<Source> sources() {
                return among.stream().map(Share::source).toList();
            }
        }
    }

    /**
     * One source of a group, and its weight; the weights of a group add up to
     * {@link Campaign#WHOLE}.
     */
    public record Share(Source source, int weight) {

        public Share {
            Objects.requireNonNull(source, "source");
            if (weight <= 0) {
                throw new IllegalArgumentException("a source given no weight would never be "
                        + "chosen, so leaving it out is the way to say that: asked for " + weight);
            }
        }
    }

    /**
     * Where a plan takes values from: one of RESTest's own sources, one dictionary by its name, or
     * every dictionary of the run but the fuzzing list, which lets a plan use dictionaries whose
     * names it cannot know.
     */
    public sealed interface Source {

        /** One of the tool's own sources, named by a word this version knows. */
        record Builtin(Campaign.Builtin which) implements Source {

            public Builtin {
                Objects.requireNonNull(which, "which");
            }
        }

        /** One dictionary, by its name. */
        record OneList(String name) implements Source {

            public OneList {
                Objects.requireNonNull(name, "name");
                if (name.isBlank()) {
                    throw new IllegalArgumentException("a list of values is named by its name");
                }
            }
        }

        /** Every dictionary of the run but the fuzzing list. */
        record EveryListGiven() implements Source {
        }
    }

    /**
     * RESTest's own sources: what the document states about a value ({@link #ENUM},
     * {@link #EXAMPLE}, {@link #DEFAULT}), what the API returned ({@link #OBSERVED}) and invention
     * ({@link #RANDOM}).
     */
    public enum Builtin {

        /** The closed list of values the document says it accepts. */
        ENUM,
        /** The sample values the document's author wrote down. */
        EXAMPLE,
        /** The value the document says the API uses when the caller sends nothing. */
        DEFAULT,
        /**
         * What the API returned earlier in the same run. A run that draws on it depends on the
         * API's answers, so the same seed need not repeat it.
         */
        OBSERVED,
        /** A value invented to fit the schema. */
        RANDOM;

        /** How this is written in a plan. */
        public String inAPlan() {
            return name().toLowerCase(Locale.ROOT);
        }

        /** The source this word names in a plan, or empty when it names none of these. */
        public static Optional<Builtin> named(String word) {
            Objects.requireNonNull(word, "word");
            for (Builtin known : values()) {
                if (known.inAPlan().equals(word)) {
                    return Optional.of(known);
                }
            }
            return Optional.empty();
        }
    }
}
