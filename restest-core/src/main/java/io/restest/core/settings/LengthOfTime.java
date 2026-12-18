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
package io.restest.core.settings;

import java.time.Duration;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads and writes a length of time as {@code 500ms}, {@code 30s}, {@code 5m} or {@code 2h}. Also
 * reads a number of seconds with no unit, and a text that begins with {@code P} and that
 * {@link Duration#parse} reads, such as {@code PT1M30S}.
 */
public final class LengthOfTime {

    private static final Pattern AMOUNT_AND_UNIT =
            Pattern.compile("(\\d+)\\s*(ms|s|m|h)?", Pattern.CASE_INSENSITIVE);

    private LengthOfTime() {
    }

    /**
     * Does not refuse zero or a negative length, such as {@code PT-5S}.
     *
     * @throws IllegalArgumentException if the text is not a length of time, or the length is finer
     *     than a millisecond or too long to count in milliseconds
     */
    public static Duration parse(String value) {
        String text = value == null ? "" : value.trim();
        if (text.isEmpty()) {
            throw refuse(value);
        }
        return requireWritable(text.regionMatches(true, 0, "P", 0, 1) ? parseFormal(text, value)
                : parseAmountAndUnit(text, value), value);
    }

    private static Duration requireWritable(Duration parsed, String asTyped) {
        if (parsed.getNano() % 1_000_000 != 0) {
            throw new IllegalArgumentException("'" + asTyped + "' is finer than a millisecond, and "
                    + "a millisecond is the smallest length of time RESTest can write down");
        }
        try {
            parsed.toMillis();
        } catch (ArithmeticException tooLong) {
            throw new IllegalArgumentException("'" + asTyped + "' is longer than any length of "
                    + "time RESTest can write down, which is about 292 million years");
        }
        return parsed;
    }

    /**
     * The length in the largest unit that divides it exactly, such as {@code 90s} or {@code 2m},
     * and {@code 0s} for zero. Drops what is finer than a millisecond.
     */
    public static String written(Duration length) {
        long milliseconds = length.toMillis();
        if (milliseconds == 0) {
            return "0s";
        }
        if (milliseconds % 3_600_000 == 0) {
            return milliseconds / 3_600_000 + "h";
        }
        if (milliseconds % 60_000 == 0) {
            return milliseconds / 60_000 + "m";
        }
        if (milliseconds % 1_000 == 0) {
            return milliseconds / 1_000 + "s";
        }
        return milliseconds + "ms";
    }

    /** Returns the refusal of a text that is not a length of time, for the caller to throw. */
    public static IllegalArgumentException refuse(String value) {
        return new IllegalArgumentException("'" + value + "' is not a length of time. Write it as "
                + "500ms, 30s, 5m or 2h, as a plain number of seconds such as 90, or in the formal "
                + "spelling PT1M30S");
    }

    private static Duration parseFormal(String text, String asTyped) {
        try {
            return Duration.parse(text);
        } catch (DateTimeParseException notADuration) {
            // Duration.parse throws the same for a text that is no length of time and for one that
            // overflows. The cause tells them apart, but a number too large for a long counts as
            // the first.
            throw notADuration.getCause() instanceof ArithmeticException
                    ? refuseTooLong(asTyped)
                    : refuse(asTyped);
        }
    }

    private static IllegalArgumentException refuseTooLong(String value) {
        return new IllegalArgumentException("'" + value + "' is longer than any length of time "
                + "RESTest can write down, which is about 292 million years");
    }

    private static Duration parseAmountAndUnit(String text, String asTyped) {
        Matcher matched = AMOUNT_AND_UNIT.matcher(text);
        if (!matched.matches()) {
            throw refuse(asTyped);
        }
        long amount;
        try {
            amount = Long.parseLong(matched.group(1));
        } catch (NumberFormatException tooLong) {
            throw refuseTooLong(asTyped);
        }
        String unit = matched.group(2) == null ? "s" : matched.group(2).toLowerCase(Locale.ROOT);
        try {
            return switch (unit) {
                case "ms" -> Duration.ofMillis(amount);
                case "s" -> Duration.ofSeconds(amount);
                case "m" -> Duration.ofMinutes(amount);
                case "h" -> Duration.ofHours(amount);
                default -> throw refuse(asTyped);
            };
        } catch (ArithmeticException overflowed) {
            throw refuseTooLong(asTyped);
        }
    }
}
