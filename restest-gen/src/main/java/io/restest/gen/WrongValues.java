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

import io.restest.core.json.JsonValue;
import io.restest.core.model.ApiModel;
import io.restest.core.model.ParameterLocation;
import io.restest.core.schema.BooleanSchema;
import io.restest.core.schema.CanonicalSchema;
import io.restest.core.schema.NumberKind;
import io.restest.core.schema.NumberSchema;
import io.restest.core.schema.StringSchema;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The values a change to an accepted request may send where the document declares something else:
 * values of another kind, words that are not the number or the yes-or-no a parameter is declared
 * as, words that look like a format and are not of it, and a word its pattern refuses. Each list
 * keeps its order, which the change draws from.
 */
final class WrongValues {

    /**
     * A word that is plainly neither a number nor a yes-or-no: sent where either is declared, and
     * by {@link BodyBreakage} as a body of the wrong kind.
     */
    static final String NEITHER_A_NUMBER_NOR_A_YES_OR_NO = "abc";

    // Besides the awkward values of the run: a word, a number and true; numbers with a fraction,
    // which no whole number is; a number and true written as words; an empty object; and lists
    // holding nothing, empty lists or an empty object.
    private static final List<JsonValue> OF_OTHER_KINDS = List.of(
            JsonValue.of(NEITHER_A_NUMBER_NOR_A_YES_OR_NO), JsonValue.of(1), JsonValue.TRUE,
            JsonValue.of(new BigDecimal("1.5")), JsonValue.of(new BigDecimal("0.5")),
            JsonValue.of("1"), JsonValue.of("1.5"), JsonValue.of("true"),
            JsonValue.object(Map.of()), JsonValue.array(List.of()),
            JsonValue.array(JsonValue.array(List.of())),
            JsonValue.array(JsonValue.array(List.of()), JsonValue.array(List.of())),
            JsonValue.array(JsonValue.object(Map.of())));

    // Besides the awkward words of the run: plainly neither, then what a reader of numbers or of
    // true and false may get wrong - a fraction, an exponent, a space at either end, hexadecimal,
    // a comma for a point, NaN, Infinity, a lone sign - and the yes or the 1 a person might write.
    private static final List<String> NEITHER_WRITTEN_AS_DECLARED = List.of(
            NEITHER_A_NUMBER_NOR_A_YES_OR_NO, "1.5", "1e3", " 1", "1 ", "0x1A", "1,5", "NaN",
            "Infinity", "-", "true", "yes", "1");

    // A number as JSON writes one.
    private static final Pattern ANY_NUMBER = Pattern.compile(
            "-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?");

    // For each format whose rules are fixed and widely known: a day, a month, an hour, a minute or
    // a second out of range, or written another way; an address or an identifier with a part
    // missing, doubled or out of range, or with a character its format forbids.
    private static final Map<String, List<String>> NOT_QUITE = Map.of(
            "date", List.of("2021-02-30", "2021-13-01", "2021-00-10", "2021-1-5", "2021/01/05"),
            "date-time", List.of("2021-02-30T10:00:00Z", "2021-01-01T25:00:00Z",
                    "2021-01-01T10:61:00Z", "2021-01-01T10:00:00", "2021-01-01 10:00:00Z"),
            "time", List.of("25:00:00Z", "10:61:00Z", "10:00:61Z", "10.00.00Z"),
            "email", List.of("a@b.", "@example.com", "user@", "a@@example.com",
                    "user.example.com", "user@exa mple.com"),
            "uuid", List.of("123e4567-e89b-12d3-a456", "123e4567-e89b-12d3-a456-42661417400g",
                    "123e4567e89b12d3a456426614174000x"),
            "uri", List.of("http//example.com", "://example.com", "http://exa mple.com"),
            "ipv4", List.of("256.1.1.1", "1.2.3", "1.2.3.4.5"),
            "ipv6", List.of("2001:db8::g", ":::1", "2001:db8:::1"),
            "hostname", List.of("-example.com", "exa_mple.com", "example..com"));

    private static final Map<String, String> ALSO_CALLED = Map.of("url", "uri");

    // Variations of a longer word are not tried: a badly written pattern, a repetition inside a
    // repetition, can outlast a run on a few dozen characters, on the thread that builds requests.
    // Sixteen keeps the worst case to tens of thousands of steps; a safeguard, not a decision.
    private static final int LONGEST_HELD_AGAINST_A_PATTERN = 16;

    private final ApiModel model;
    private final int hops;
    private final int oversizedLength;
    private final List<JsonValue> ofOtherKinds;

    /**
     * The wrong values for the places of this API.
     *
     * @param model the API, which says what a name for a shape points at
     * @param hops how many names for shapes are followed at most
     * @param awkward the awkward values the run holds, which follow a few of this class's own
     *     among the values of the wrong kind, {@code null} left out
     * @param oversizedLength how many characters an oversized word has: a word as long is left out
     *     of the words a number or a yes-or-no parameter is sent as
     */
    WrongValues(ApiModel model, int hops, List<JsonValue> awkward, int oversizedLength) {
        this.model = model;
        this.hops = hops;
        this.oversizedLength = oversizedLength;
        Set<JsonValue> kinds = new LinkedHashSet<>(OF_OTHER_KINDS);
        for (JsonValue value : Objects.requireNonNull(awkward, "awkward")) {
            if (!(value instanceof JsonValue.JsonNull)) {
                kinds.add(value);
            }
        }
        this.ofOtherKinds = List.copyOf(kinds);
    }

    /**
     * The values of the wrong kind that are not of the kind this shape declares, in their order: a
     * number with a fraction is not a whole number, a number written as a word is a word. Never
     * {@code null}, which is a change of its own. A value of the declared kind that breaks a limit
     * or a closed list is left to the changes that break those.
     */
    List<JsonValue> kindsItIsNot(CanonicalSchema declared) {
        List<JsonValue> others = new ArrayList<>();
        for (JsonValue candidate : ofOtherKinds) {
            if (!Shapes.ofTheKind(model, candidate, declared, hops)) {
                others.add(candidate);
            }
        }
        return others;
    }

    /**
     * Words that are not what a parameter of this shape is declared to be, where it is a number or
     * a yes-or-no: this class's own and every word among the values of the wrong kind, except the
     * ones that read as such a number, or as {@code true} or {@code false}. And only words that
     * arrive as written: not the empty word, which is a change of its own; not one that cannot
     * travel to this location; not, in a header, one with spaces at either end, which the client
     * that sends requests takes off; and not one as long as an oversized word, which in a web
     * address or a header makes the request too long to arrive at all.
     */
    List<JsonValue> wordsItIsNot(CanonicalSchema shape, ParameterLocation location) {
        if (!(shape instanceof NumberSchema) && !(shape instanceof BooleanSchema)) {
            return List.of();
        }
        Set<String> words = new LinkedHashSet<>(NEITHER_WRITTEN_AS_DECLARED);
        for (JsonValue candidate : ofOtherKinds) {
            if (candidate instanceof JsonValue.JsonString word) {
                words.add(word.value());
            }
        }
        List<JsonValue> others = new ArrayList<>();
        for (String word : words) {
            JsonValue value = JsonValue.of(word);
            boolean arrivesAsWritten = !word.isEmpty()
                    && word.codePointCount(0, word.length()) < oversizedLength
                    && RequestBuilder.canBeSentFrom(value, location)
                    && (location != ParameterLocation.HEADER || word.equals(word.strip()));
            if (arrivesAsWritten && !readsAsDeclared(word, shape)) {
                others.add(value);
            }
        }
        return others;
    }

    // As a value in a body is judged: a whole number where its value is one however it is
    // written, so that 1e3 is a whole number in either place.
    private static boolean readsAsDeclared(String word, CanonicalSchema shape) {
        return switch (shape) {
            case NumberSchema number -> ANY_NUMBER.matcher(word).matches()
                    && (number.kind() != NumberKind.INTEGER
                            || new BigDecimal(word).stripTrailingZeros().scale() <= 0);
            case BooleanSchema ignored -> word.equals("true") || word.equals("false");
            default -> true;
        };
    }

    /** The format a word of this shape is declared to have, in lower case, when it names one. */
    static Optional<String> formatOf(CanonicalSchema shape) {
        return shape instanceof StringSchema text
                ? text.format().map(format -> format.toLowerCase(Locale.ROOT))
                : Optional.empty();
    }

    /**
     * Words that look like the format of this shape and are not of it, other than the value
     * accepted: only for a word whose declared format has fixed rules, and not where the document
     * also states a closed list of accepted words, which breaking is a change of its own.
     *
     * @param closedList the values the document lists as the only ones accepted, or none
     */
    static List<String> notQuite(CanonicalSchema shape, JsonValue value,
            List<JsonValue> closedList) {
        if (!(value instanceof JsonValue.JsonString accepted) || !closedList.isEmpty()) {
            return List.of();
        }
        return formatOf(shape)
                .map(format -> NOT_QUITE.getOrDefault(ALSO_CALLED.getOrDefault(format, format),
                        List.of()))
                .orElse(List.of())
                .stream()
                .filter(word -> !word.equals(accepted.value()))
                .toList();
    }

    /**
     * A word close to this one that the pattern of its shape refuses: the first of a few short
     * variations the pattern turns down. Nothing when it accepts all of them, or cannot be read.
     *
     * @param shape a {@link StringSchema}
     * @param value a word
     */
    static Optional<JsonValue> refusedByThePattern(CanonicalSchema shape, JsonValue value) {
        StringSchema text = (StringSchema) shape;
        String word = ((JsonValue.JsonString) value).value();
        List<String> variations = new ArrayList<>();
        if (word.length() <= LONGEST_HELD_AGAINST_A_PATTERN) {
            if (!word.isEmpty()) {
                variations.add("!" + word.substring(word.offsetByCodePoints(0, 1)));
                int middle = word.offsetByCodePoints(0, word.codePointCount(0, word.length()) / 2);
                variations.add(word.substring(0, middle) + " " + word.substring(middle));
            }
            variations.add(word + "!");
        }
        variations.add("!");
        variations.add("!!!");
        for (String variation : variations) {
            if (!MatchingStrings.allows(text.pattern(), variation)) {
                return Optional.of(JsonValue.of(variation));
            }
        }
        return Optional.empty();
    }
}
