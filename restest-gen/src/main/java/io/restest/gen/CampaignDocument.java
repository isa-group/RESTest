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

import io.restest.core.json.JsonException;
import io.restest.core.json.JsonValue;
import io.restest.core.json.YamlText;
import io.restest.core.model.HttpMethod;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * Reads a plan from the text of a YAML file.
 *
 * <p>A strategy says its {@code kind}: {@code nominal}, {@code fuzzing}, {@code mutation} or
 * {@code sequences}. A source is one of RESTest's own by a word ({@code source: random}), a
 * dictionary by its name ({@code dictionary: pet-clinic}), or a group, a map from each source to
 * its weight ({@code weighted: {example: 60, random: 40}}). A strategy of kind {@code fuzzing} asks
 * the fuzzing list before its sources. {@code operations} may keep a run to some {@code methods}
 * and to the operations named under {@code only}. A text that is not such a plan of this version is
 * refused whole, with a message that says why.
 */
final class CampaignDocument {

    /** The version of the format this build reads, and of the plan it carries. */
    static final long VERSION = 2;

    private static final List<String> MEMBERS = List.of("version", "strategies", "operations");

    private static final List<String> STRATEGY_MEMBERS = List.of("name", "share", "kind", "sources");

    private enum Kind {
        // Requests meant to work, from the strategy's sources.
        NOMINAL,
        // Requests that push at the API, from the fuzzing list first.
        FUZZING,
        // Requests the API accepted, sent again with one thing changed.
        MUTATION,
        // Requests meant to work, a creation among them starting a series.
        SEQUENCES;

        String word() {
            return name().toLowerCase(Locale.ROOT);
        }

        static Optional<Kind> written(String word) {
            return Arrays.stream(values()).filter(kind -> kind.word().equals(word))
                    .findFirst();
        }

        static String all() {
            return String.join(", ", Arrays.stream(values()).map(Kind::word).toList());
        }
    }

    private static final List<String> OPERATIONS_MEMBERS = List.of("methods", "only");

    private static final String SOURCE = "source";

    private static final String DICTIONARY = "dictionary";

    private static final String WEIGHTED = "weighted";

    private static final List<String> WAYS = List.of(SOURCE, DICTIONARY, WEIGHTED);

    private static final String EVERY_LIST_GIVEN = "dictionaries";

    // The words of RESTest's own sources, in the order they take in a group whatever order the file
    // wrote, so that a file whose keys a tool sorted draws the same from the same seed.
    private static final List<String> SOURCE_WORDS =
            List.of("example", "random", "observed", EVERY_LIST_GIVEN, "default", "enum");

    // Built as the class loads, so that a word of SOURCE_WORDS that names no source fails then.
    private static final Map<String, Campaign.Source> OWN_SOURCES = ownSources();

    private CampaignDocument() {
    }

    /**
     * The plan in the text of a file.
     *
     * @param describedAs where the text came from, which each refusal names
     * @throws JsonException if the text is not a plan of this version
     */
    static Campaign read(String text, String describedAs) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(describedAs, "describedAs");
        try {
            return readOrRefuse(text, describedAs);
        } catch (IllegalArgumentException notAPlan) {
            // The records of a plan refuse what is wrong in the file, such as shares that do not
            // add up, and the refusal is reported as one about the file.
            throw new JsonException(describedAs + ": " + notAPlan.getMessage());
        }
    }

    private static Campaign readOrRefuse(String text, String describedAs) {
        JsonValue.JsonObject document =
                YamlText.asObject(YamlText.read(text, describedAs), "a plan", describedAs);
        // The version first: a file of another version may hold members this one does not know, and
        // they are no misspelling.
        long version = YamlText.asWholeNumber(required(document, "version", describedAs),
                "'version'", describedAs);
        if (version != VERSION) {
            throw new JsonException(describedAs + " is a plan written in version " + version
                    + " of the format, and this version of RESTest reads version " + VERSION
                    + "; 'restest run --print-campaign' prints a plan it reads");
        }
        rejectAnythingUnrecognised(document, MEMBERS, "a plan", describedAs);

        List<Campaign.PlannedStrategy> strategies = new ArrayList<>();
        for (JsonValue held : YamlText.asList(required(document, "strategies", describedAs),
                "'strategies'", describedAs)) {
            strategies.add(strategy(YamlText.asObject(held, "a strategy", describedAs),
                    describedAs));
        }
        WhichOperations operations = document.member("operations")
                .map(stated -> operations(YamlText.asObject(stated, "'operations'", describedAs),
                        describedAs))
                .orElseGet(WhichOperations::everything);
        return new Campaign(strategies, operations);
    }

    private static Campaign.PlannedStrategy strategy(JsonValue.JsonObject stated,
            String describedAs) {
        rejectAnythingUnrecognised(stated, STRATEGY_MEMBERS, "a strategy", describedAs);
        String name = YamlText.asText(required(stated, "name", describedAs),
                "a strategy's 'name'", describedAs);
        String where = "the strategy called '" + name + "'";
        int share = upToAHundred(required(stated, "share", describedAs), where + "'s 'share'",
                describedAs);
        String written = YamlText.asText(stated.member("kind").orElseThrow(() -> new JsonException(
                describedAs + ": " + where + " says no 'kind', and every strategy says which it is: "
                        + Kind.all())), where + "'s 'kind'", describedAs);
        Kind kind = Kind.written(written).orElseThrow(() -> new JsonException(describedAs + ": "
                + where + " is of kind '" + written + "', and a strategy's kind is one of "
                + Kind.all()));
        List<Campaign.Entry> sources = new ArrayList<>();
        if (kind == Kind.FUZZING) {
            // The fuzzing list first, which makes the strategy push; its own sources answer where
            // the list has no value that can be sent.
            sources.add(new Campaign.Entry.Single(
                    new Campaign.Source.OneList(FuzzingList.NAME)));
        }
        List<JsonValue> items = YamlText.asList(required(stated, "sources", describedAs),
                where + "'s 'sources'", describedAs);
        if (items.isEmpty()) {
            throw new JsonException(describedAs + ": " + where + " has no sources, and every "
                    + "strategy needs at least one: it is where values come from, and for a "
                    + "strategy of kind fuzzing it is what is asked where RESTest's own awkward "
                    + "values have nothing to send");
        }
        for (JsonValue held : items) {
            sources.add(entry(YamlText.asObject(held, "a source of " + where, describedAs),
                    where, describedAs));
        }
        return new Campaign.PlannedStrategy(name, share, sources, kind == Kind.MUTATION,
                kind == Kind.SEQUENCES);
    }

    // The word an item is written under says which of the three it is, so that none is guessed from
    // its shape.
    private static Campaign.Entry entry(JsonValue.JsonObject stated, String where,
            String describedAs) {
        if (stated.member("weight").isPresent()) {
            throw new JsonException(describedAs + ": a source of " + where + " carries a "
                    + "'weight', and a weight only goes inside a '" + WEIGHTED + "' group, as "
                    + WEIGHTED + ": {example: 50, random: 50}");
        }
        rejectAnythingUnrecognised(stated, WAYS, "a source", describedAs);
        List<String> ways = WAYS.stream().filter(way -> stated.member(way).isPresent()).toList();
        if (ways.isEmpty()) {
            throw new JsonException(describedAs + ": a source of " + where + " says where its "
                    + "values come from, with '" + SOURCE + "' for one of RESTest's own, '"
                    + DICTIONARY + "' for one of your dictionaries by its name, or '" + WEIGHTED
                    + "' for a group to choose between. This one says none of them");
        }
        if (ways.size() > 1) {
            throw new JsonException(describedAs + ": a source of " + where + " is named one way, "
                    + "and this one is named " + ways.size() + " ways at once ("
                    + String.join(", ", ways) + ")");
        }
        JsonValue said = stated.member(ways.getFirst()).orElseThrow();
        return switch (ways.getFirst()) {
            case SOURCE -> new Campaign.Entry.Single(ownSource(
                    YamlText.asText(said, "a '" + SOURCE + "'", describedAs), describedAs));
            case DICTIONARY -> {
                if (said instanceof JsonValue.JsonObject) {
                    throw new JsonException(describedAs + ": a source of " + where + " gives '"
                            + DICTIONARY + "' a map of weights, and weights only go inside a '"
                            + WEIGHTED + "' group; on its own, one of your dictionaries is named "
                            + "as " + DICTIONARY + ": <its name>");
                }
                yield new Campaign.Entry.Single(oneList(
                        YamlText.asText(said, "a '" + DICTIONARY + "'", describedAs), describedAs));
            }
            case WEIGHTED -> group(said, where, describedAs);
            default -> throw new IllegalStateException("an item written as " + ways.getFirst());
        };
    }

    private static Campaign.Entry group(JsonValue said, String where, String describedAs) {
        String what = "a '" + WEIGHTED + "' group of " + where;
        if (!(said instanceof JsonValue.JsonObject map)) {
            throw new JsonException(describedAs + ": " + what + " is a map from each source to its "
                    + "weight, such as " + WEIGHTED + ": {example: 50, random: 50}");
        }
        Map<String, Integer> own = new HashMap<>();
        Map<String, Integer> lists = Map.of();
        for (Map.Entry<String, JsonValue> member : map.members().entrySet()) {
            String key = member.getKey();
            if (DICTIONARY.equals(key)) {
                lists = weightedLists(member.getValue(), what, describedAs);
                continue;
            }
            if (!OWN_SOURCES.containsKey(key)) {
                throw new JsonException(describedAs + ": " + what + " names '" + key + "': "
                        + notASource(key) + (FuzzingList.NAME.equals(key)
                                ? "" : "; your dictionaries go under '" + DICTIONARY + "'"));
            }
            own.put(key, upToAHundred(member.getValue(), "'" + key + "' in " + what,
                    describedAs));
        }
        // RESTest's own in the order of SOURCE_WORDS, then the dictionaries by name, so that the
        // order of the file never changes what a seed draws.
        List<Campaign.Share> among = new ArrayList<>();
        for (String word : SOURCE_WORDS) {
            if (own.containsKey(word)) {
                among.add(new Campaign.Share(OWN_SOURCES.get(word), own.get(word)));
            }
        }
        lists.forEach((name, weight) -> among.add(new Campaign.Share(oneList(name, describedAs),
                weight)));
        if (among.isEmpty()) {
            throw new JsonException(describedAs + ": " + what + " names no source, and a group "
                    + "chooses between at least two, as " + WEIGHTED + ": {example: 50, random: "
                    + "50}");
        }
        if (among.size() < 2) {
            // Said as the one source the file wrote, so that the fix can be copied as it stands.
            String alone = own.isEmpty()
                    ? DICTIONARY + ": " + lists.keySet().iterator().next()
                    : SOURCE + ": " + own.keySet().iterator().next();
            throw new JsonException(describedAs + ": " + what + " has one source in it, and a "
                    + "group is for choosing between several; one on its own is written on its "
                    + "own, as " + alone);
        }
        return new Campaign.Entry.Group(among);
    }

    private static Map<String, Integer> weightedLists(JsonValue said, String what,
            String describedAs) {
        if (!(said instanceof JsonValue.JsonObject names) || names.members().isEmpty()) {
            String besides = switch (said) {
                case JsonValue.JsonNumber number -> "; for every dictionary handed over at once, "
                        + "write " + EVERY_LIST_GIVEN + ": " + number.value().toPlainString();
                case JsonValue.JsonObject ignored -> ", and this one names none";
                default -> "";
            };
            throw new JsonException(describedAs + ": '" + DICTIONARY + "' in " + what + " names "
                    + "your dictionaries and the weight of each, as " + DICTIONARY
                    + ": {pet-clinic: 40}" + besides);
        }
        Map<String, Integer> weights = new TreeMap<>();
        names.members().forEach((name, weight) -> weights.put(name,
                upToAHundred(weight, "'" + name + "' in " + what, describedAs)));
        return weights;
    }

    // Checked as a long before the cast, which would wrap a number such as 4294967396 to 100.
    private static int upToAHundred(JsonValue said, String what, String describedAs) {
        long stated = YamlText.asWholeNumber(said, what, describedAs);
        if (stated < 1 || stated > Campaign.WHOLE) {
            throw new JsonException(describedAs + ": " + what + " is " + stated + ", and a share "
                    + "or a weight is a whole number from 1 to " + Campaign.WHOLE + "; what "
                    + "should get none of it is left out instead");
        }
        return (int) stated;
    }

    private static Campaign.Source ownSource(String word, String describedAs) {
        Campaign.Source named = OWN_SOURCES.get(word);
        if (named == null) {
            throw new JsonException(describedAs + ": " + notASource(word)
                    + (FuzzingList.NAME.equals(word) ? ""
                            : "; one of your dictionaries is named with '" + DICTIONARY
                                    + "' instead"));
        }
        return named;
    }

    private static Map<String, Campaign.Source> ownSources() {
        Map<String, Campaign.Source> sources = new LinkedHashMap<>();
        for (String word : SOURCE_WORDS) {
            sources.put(word, EVERY_LIST_GIVEN.equals(word)
                    ? new Campaign.Source.EveryListGiven()
                    : new Campaign.Source.Builtin(Campaign.Builtin.named(word).orElseThrow()));
        }
        return Collections.unmodifiableMap(sources);
    }

    /** The words that name RESTest's own sources in a plan, in the order a group holds them. */
    static List<String> sourceWords() {
        return SOURCE_WORDS;
    }

    private static Campaign.Source oneList(String name, String describedAs) {
        if (FuzzingList.NAME.equals(name)) {
            throw new JsonException(describedAs + ": " + whatFuzzingIs());
        }
        return new Campaign.Source.OneList(name);
    }

    private static String notASource(String word) {
        if (FuzzingList.NAME.equals(word)) {
            return whatFuzzingIs();
        }
        // 'dictionary' is the key under which a plan names a dictionary; RESTest's own source that
        // stands for every dictionary handed over is 'dictionaries'.
        if (DICTIONARY.equals(word)) {
            return "'" + word + "' is not one of RESTest's own sources: for every dictionary "
                    + "handed over, write '" + EVERY_LIST_GIVEN + "'";
        }
        return "'" + word + "' is not one of RESTest's own sources, which are "
                + String.join(", ", SOURCE_WORDS);
    }

    private static String whatFuzzingIs() {
        return "'" + FuzzingList.NAME + "' is RESTest's own list of "
                + "values to push with, which a strategy of kind fuzzing asks before its own "
                + "sources, and is not named as a source";
    }

    private static WhichOperations operations(JsonValue.JsonObject stated, String describedAs) {
        rejectAnythingUnrecognised(stated, OPERATIONS_MEMBERS, "'operations'", describedAs);
        Set<HttpMethod> methods = new LinkedHashSet<>();
        for (JsonValue held : stated.member("methods")
                .map(value -> YamlText.asList(value, "'methods'", describedAs))
                .orElse(List.of())) {
            String written = YamlText.asText(held, "a method", describedAs);
            methods.add(method(written, describedAs));
        }
        Set<String> only = new LinkedHashSet<>();
        for (JsonValue held : stated.member("only")
                .map(value -> YamlText.asList(value, "'only'", describedAs))
                .orElse(List.of())) {
            only.add(YamlText.asText(held, "an operation under 'only'", describedAs));
        }
        return WhichOperations.of(methods, only);
    }

    // Either case, since OpenAPI writes a method in lower case (get) and HTTP in upper case (GET).
    private static HttpMethod method(String written, String describedAs) {
        for (HttpMethod known : HttpMethod.values()) {
            if (known.name().equalsIgnoreCase(written)) {
                return known;
            }
        }
        throw new JsonException(describedAs + ": '" + written + "' is not an HTTP method. They are "
                + Arrays.stream(HttpMethod.values()).map(HttpMethod::name)
                        .reduce((a, b) -> a + ", " + b).orElseThrow()
                .toUpperCase(Locale.ROOT));
    }

    private static JsonValue required(JsonValue.JsonObject document, String member,
            String describedAs) {
        return document.member(member).orElseThrow(() -> new JsonException(
                describedAs + " has no '" + member + "' in it"));
    }

    // Strict, since accepting unknown members later breaks no plan, and refusing them later would.
    private static void rejectAnythingUnrecognised(JsonValue.JsonObject document,
            List<String> allowed, String what, String describedAs) {
        List<String> unrecognised = document.members().keySet().stream()
                .filter(member -> !allowed.contains(member))
                .toList();
        if (!unrecognised.isEmpty()) {
            throw new JsonException(describedAs + ": " + what + " has " + unrecognised.size()
                    + " thing(s) in it this version does not recognise ("
                    + String.join(", ", unrecognised) + "), which is usually a misspelling. What "
                    + "belongs there is " + String.join(", ", allowed));
        }
    }
}
