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
 * The values a change to an accepted request sends where the document declares something else:
 * values of another kind, strings that are not the number or boolean a parameter is declared as,
 * strings close to a format but not of it, and a string its pattern refuses. Each list keeps its
 * order, which the change draws from.
 */
final class WrongValues {

    static final String NEITHER_A_NUMBER_NOR_A_YES_OR_NO = "abc";

    // Before the awkward values of the run, in this order.
    private static final List<JsonValue> OF_OTHER_KINDS = List.of(
            JsonValue.of(NEITHER_A_NUMBER_NOR_A_YES_OR_NO), JsonValue.of(1), JsonValue.TRUE,
            JsonValue.of(new BigDecimal("1.5")), JsonValue.of(new BigDecimal("0.5")),
            JsonValue.of("1"), JsonValue.of("1.5"), JsonValue.of("true"),
            JsonValue.object(Map.of()), JsonValue.array(List.of()),
            JsonValue.array(JsonValue.array(List.of())),
            JsonValue.array(JsonValue.array(List.of()), JsonValue.array(List.of())),
            JsonValue.array(JsonValue.object(Map.of())));

    // Before the awkward strings of the run: plainly neither, then what a parser of numbers or
    // booleans may get wrong - a fraction, an exponent, a space at either end, hexadecimal, a comma
    // for a point, NaN, Infinity, a lone sign - then true, and the yes or 1 a person might write.
    private static final List<String> NEITHER_WRITTEN_AS_DECLARED = List.of(
            NEITHER_A_NUMBER_NOR_A_YES_OR_NO, "1.5", "1e3", " 1", "1 ", "0x1A", "1,5", "NaN",
            "Infinity", "-", "true", "yes", "1");

    // The grammar of a number in RFC 8259, section 6.
    private static final Pattern ANY_NUMBER = Pattern.compile(
            "-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?");

    // For formats with fixed rules: a day, a month, an hour, a minute or a second out of range, or
    // written another way; an address or an identifier with a part missing, doubled or out of
    // range, or with a character its format forbids.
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

    // Variations of a longer string are not tried: matching a pattern with a repetition inside a
    // repetition can take time exponential in the length. A safeguard, not a tuning decision.
    private static final int LONGEST_HELD_AGAINST_A_PATTERN = 16;

    private final ApiModel model;
    private final int hops;
    private final int oversizedLength;
    private final List<JsonValue> ofOtherKinds;

    /**
     * The wrong values for the places of this API.
     *
     * @param hops how many references are followed at most
     * @param awkward values that follow this class's own values of the wrong kind, {@code null}
     *     left out
     * @param oversizedLength the length of an oversized string: no string as long is sent for a
     *     number or boolean parameter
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
     * The values of the wrong kind that are not of the kind this shape declares, in their order:
     * {@code 1.5} is not an integer, and {@code "1"} is a string. Only the kind is judged, not a
     * bound or an enumeration. Never {@code null}, which is a change of its own.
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
     * Strings a number or boolean parameter is not, in their order: this class's own, then those
     * among the values of the wrong kind, except any that reads as such a number, or as
     * {@code true} or {@code false}. Only strings that arrive as written: not empty, shorter than
     * an oversized string, sendable from this location, and in a header without spaces at either
     * end, which the HTTP client strips. Empty for a shape that is neither.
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

    // As a value in a body is judged: an integer when its value is whole however it is written,
    // so that 1e3 is an integer in either place.
    private static boolean readsAsDeclared(String word, CanonicalSchema shape) {
        return switch (shape) {
            case NumberSchema number -> ANY_NUMBER.matcher(word).matches()
                    && (number.kind() != NumberKind.INTEGER
                            || new BigDecimal(word).stripTrailingZeros().scale() <= 0);
            case BooleanSchema ignored -> word.equals("true") || word.equals("false");
            // Only a number and a boolean refuse a word by how it is written.
            default -> true;
        };
    }

    /** The format of a string shape, in lower case. */
    static Optional<String> formatOf(CanonicalSchema shape) {
        return shape instanceof StringSchema text
                ? text.format().map(format -> format.toLowerCase(Locale.ROOT))
                : Optional.empty();
    }

    /**
     * Strings close to the format of this shape and not of it, other than the accepted value. Empty
     * unless the value is a string and the format one with fixed rules, and empty when the place
     * has an enumeration, which breaking is a change of its own.
     *
     * @param closedList the enumeration of the place, or none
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
     * The first of a few variations of this string that the pattern of its shape refuses: nothing
     * when the pattern accepts all of them, or cannot be read.
     *
     * @param shape a {@link StringSchema}
     * @param value a string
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
