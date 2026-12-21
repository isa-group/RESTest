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
import io.restest.core.schema.NumberSchema;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The kinds of number a format names - {@code int32}, {@code int64}, {@code float} and
 * {@code double} - and the numbers past what each can hold, for a change to an accepted request
 * to send.
 */
final class NumberWidths {

    // A float's and a double's largest as Java writes them: the shortest way that reads back as
    // exactly that number.
    private static final Map<String, Width> WIDTHS = Map.of(
            "int32", Width.whole("an int32", Integer.MIN_VALUE, Integer.MAX_VALUE),
            "int64", Width.whole("an int64", Long.MIN_VALUE, Long.MAX_VALUE),
            "float", Width.fractional("a float", Float.toString(Float.MAX_VALUE)),
            "double", Width.fractional("a double", Double.toString(Double.MAX_VALUE)));

    private NumberWidths() {
    }

    /**
     * The numbers at the edges of the kind of number this shape's format names, in their order:
     * past its largest, past its smallest and, inside a body, one as many digits long as an
     * oversized word. Except one the document lets through anyway, with a bound past that kind's
     * edge or a closed list naming it: a document that contradicts itself has not forbidden it.
     *
     * @param listed the closed list of values the document accepts, or none
     * @param inTheBody whether the number is inside a body: in a web address, a number that long
     *     makes the address too long to arrive, which is a different refusal
     * @param farPast the number as many digits long as an oversized word, asked for only inside a
     *     body and when the format names a width; past the width only when it has more digits
     */
    static List<Extreme> beyondTheWidth(NumberSchema number, List<JsonValue> listed,
            boolean inTheBody, Supplier<BigDecimal> farPast) {
        List<Extreme> beyond = new ArrayList<>();
        widthNamed(number).ifPresent(width -> {
            List<Extreme> extremes = new ArrayList<>(width.beyond());
            // A number that long may be past what a reader of numbers agrees to read at all, which
            // is a limit of its own and a check of its own.
            if (inTheBody) {
                extremes.add(new Extreme(farPast.get(), "far past what " + width.named()
                        + " can hold"));
            }
            for (Extreme extreme : extremes) {
                if (!letThrough(number, listed, extreme.value())) {
                    beyond.add(extreme);
                }
            }
        });
        return beyond;
    }

    /**
     * A whole number of exactly this many digits, counting down from nine and round again, with no
     * zero in it: a number ending in zeros could be written shorter, and would not be this long.
     */
    static BigDecimal ofDigits(int howMany) {
        StringBuilder written = new StringBuilder(howMany);
        for (int at = 0; at < howMany; at++) {
            written.append((char) ('9' - at % 9));
        }
        return new BigDecimal(written.toString());
    }

    private static boolean letThrough(NumberSchema number, List<JsonValue> listed, BigDecimal value) {
        if (listed.contains(JsonValue.of(value))) {
            return true;
        }
        if (value.signum() > 0) {
            return number.maximum().filter(most -> value.compareTo(most) <= 0).isPresent()
                    || number.exclusiveMaximum().filter(bound -> value.compareTo(bound) < 0)
                            .isPresent();
        }
        return number.minimum().filter(least -> value.compareTo(least) >= 0).isPresent()
                || number.exclusiveMinimum().filter(bound -> value.compareTo(bound) > 0)
                        .isPresent();
    }

    // The format in any capitals: INT32 names an int32.
    private static Optional<Width> widthNamed(NumberSchema number) {
        return number.format().map(format -> WIDTHS.get(format.toLowerCase(Locale.ROOT)));
    }

    /**
     * A number at an edge, and which edge it is in words.
     *
     * @param value the number
     * @param what the edge: "one past the largest an int32 can hold"
     */
    record Extreme(BigDecimal value, String what) {
    }

    // What a format names: how a description calls it, such as "an int32", the numbers at its
    // edges, and whether it holds whole numbers only.
    private record Width(String named, BigDecimal smallest, BigDecimal largest, boolean whole) {

        static Width whole(String named, long smallest, long largest) {
            return new Width(named, BigDecimal.valueOf(smallest), BigDecimal.valueOf(largest),
                    true);
        }

        static Width fractional(String named, String largest) {
            BigDecimal most = new BigDecimal(largest);
            return new Width(named, most.negate(), most, false);
        }

        // Ten times over for a fraction rather than by one: to a float, one more than the largest
        // it can hold is the same number.
        List<Extreme> beyond() {
            return whole
                    ? List.of(new Extreme(largest.add(BigDecimal.ONE), "one past the largest "
                                    + named + " can hold"),
                            new Extreme(smallest.subtract(BigDecimal.ONE), "one past the smallest "
                                    + named + " can hold"))
                    : List.of(new Extreme(largest.scaleByPowerOfTen(1), "ten times the largest "
                                    + named + " can hold"),
                            new Extreme(smallest.scaleByPowerOfTen(1), "ten times the smallest "
                                    + named + " can hold"));
        }
    }
}
