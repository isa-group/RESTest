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
 * The numbers past what {@code int32}, {@code int64}, {@code float} and {@code double} can hold,
 * and one as long as an oversized string, for a change to an accepted request to send.
 */
final class NumberWidths {

    // Float.toString and Double.toString write the shortest decimal that reads back as the same
    // value.
    private static final Map<String, Width> WIDTHS = Map.of(
            "int32", Width.whole("an int32", Integer.MIN_VALUE, Integer.MAX_VALUE),
            "int64", Width.whole("an int64", Long.MIN_VALUE, Long.MAX_VALUE),
            "float", Width.fractional("a float", Float.toString(Float.MAX_VALUE)),
            "double", Width.fractional("a double", Double.toString(Double.MAX_VALUE)));

    private NumberWidths() {
    }

    /**
     * For the width the format of this shape names, in any case: a number past its largest, another
     * past its smallest and, inside a body, the number of {@code farPast}, in this order. One the
     * shape allows anyway, by a bound or by its enumeration, is left out. Empty for a format that
     * names no width.
     *
     * @param listed the enumeration of the place, or none
     * @param inTheBody whether the number is inside a body: outside one, the number of
     *     {@code farPast} could make the request too long to arrive, which is a different refusal
     * @param farPast a number as many digits long as an oversized string, asked for only inside a
     *     body when the format names a width, and past the width only when it has more digits
     */
    static List<Extreme> beyondTheWidth(NumberSchema number, List<JsonValue> listed,
            boolean inTheBody, Supplier<BigDecimal> farPast) {
        List<Extreme> beyond = new ArrayList<>();
        widthNamed(number).ifPresent(width -> {
            List<Extreme> extremes = new ArrayList<>(width.beyond());
            // A number that long may be past what a JSON parser reads at all: a limit of its own.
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
     * An integer of exactly this many digits, 9 down to 1 repeated, with no zero: a number ending
     * in zeros could be written shorter.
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

    // The format in any case: INT32 names an int32.
    private static Optional<Width> widthNamed(NumberSchema number) {
        return number.format().map(format -> WIDTHS.get(format.toLowerCase(Locale.ROOT)));
    }

    /**
     * A number for {@link #beyondTheWidth} to send, and what it is in words.
     *
     * @param value the number
     * @param what such as "one past the largest an int32 can hold"
     */
    record Extreme(BigDecimal value, String what) {
    }

    private record Width(String named, BigDecimal smallest, BigDecimal largest, boolean whole) {

        static Width whole(String named, long smallest, long largest) {
            return new Width(named, BigDecimal.valueOf(smallest), BigDecimal.valueOf(largest),
                    true);
        }

        static Width fractional(String named, String largest) {
            BigDecimal most = new BigDecimal(largest);
            return new Width(named, most.negate(), most, false);
        }

        // Ten times the edge for a float or a double rather than one past it: the largest float
        // plus one reads back as the same float.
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
