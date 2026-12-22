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

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.random.RandomGenerator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A form of date or time read from a description.
 *
 * <p>{@link #fromLetters} reads a template such as {@code yyyy-MM-dd'T'HH:mm:ssXXX}, and
 * {@link #fromSample} a sample date such as {@code 1996-08-01T00:00:00}; {@link ImpliedFormats}
 * finds both in a description. {@link #valueFor} writes values with the same parts in the same
 * order, with the same separators.
 */
final class DateTimeTemplate {

    private enum Part { YEAR, SHORT_YEAR, MONTH, DAY, HOUR, MINUTE, SECOND, FRACTION, UTC, OFFSET,
        OFFSET_WITHOUT_COLON, LITERAL }

    private record Piece(Part part, String text, int digits) {
    }

    // Groups: 1 year, 2 month, 3 day, 4 hour, 5 minute, 6 second, 7 fraction, 8 zone.
    private static final Pattern SAMPLE = Pattern.compile("(\\d{4})-(\\d{2})(?:-(\\d{2}))?"
            + "(?:T(\\d{2}):(\\d{2})(?::(\\d{2})(?:\\.(\\d{1,9}))?)?)?(Z|[+-]\\d{2}:?\\d{2})?");

    private final List<Piece> pieces;
    private final String written;

    private DateTimeTemplate(List<Piece> pieces, String written) {
        this.pieces = List.copyOf(pieces);
        this.written = written;
    }

    /**
     * The form a template of letters describes, such as {@code YYYY-MM-DDThh:mm:ssZ}.
     *
     * <p>Letters but {@code Z}, {@code z}, {@code T} and {@code TZD} are read in either case.
     * {@code yyyy} is the year, {@code yy} its last two digits and {@code dd} the day. Before
     * {@code hh}, the hour, {@code mm} is the month; after it, the first pair of m or s is the
     * minutes if it is mm, any other pair the seconds. A dot and s are a fraction of 9 digits at
     * most. After the hour, Z, TZD and each X write Z, XXX writes +00:00 and z UTC; a sign, + - or
     * ±, and hh write +00:00 when a colon and two characters follow, else +0000 with the next two.
     * Quoted text and {@code -/.: T} are written as they are; any other character refuses the
     * template.
     *
     * @return the form, or nothing when it is refused or has neither a year nor the minutes
     */
    static Optional<DateTimeTemplate> fromLetters(String template) {
        Objects.requireNonNull(template, "template");
        List<Piece> pieces = new ArrayList<>();
        boolean sawYear = false;
        boolean sawHour = false;
        boolean sawMinute = false;
        int timeFields = 0;
        int at = 0;
        while (at < template.length()) {
            String rest = template.substring(at);
            char letter = rest.charAt(0);
            if (rest.regionMatches(true, 0, "yyyy", 0, 4)) {
                pieces.add(new Piece(Part.YEAR, "", 0));
                sawYear = true;
                at += 4;
            } else if (rest.regionMatches(true, 0, "yy", 0, 2)) {
                pieces.add(new Piece(Part.SHORT_YEAR, "", 0));
                sawYear = true;
                at += 2;
            } else if (rest.startsWith("'") && rest.indexOf('\'', 1) > 1) {
                int end = rest.indexOf('\'', 1);
                pieces.add(new Piece(Part.LITERAL, rest.substring(1, end), 0));
                at += end + 1;
            } else if (sawHour && rest.startsWith("TZD")) {
                // How the W3C writes "a time zone": Z, or an offset from it.
                pieces.add(new Piece(Part.UTC, "", 0));
                at += 3;
            } else if (twice(rest, 'h')) {
                pieces.add(new Piece(Part.HOUR, "", 0));
                sawHour = true;
                timeFields = 1;
                at += 2;
            } else if (sawHour && (twice(rest, 'm') || twice(rest, 's'))) {
                boolean minutes = timeFields == 1 && twice(rest, 'm');
                pieces.add(new Piece(minutes ? Part.MINUTE : Part.SECOND, "", 0));
                sawMinute |= minutes;
                timeFields++;
                at += 2;
            } else if (twice(rest, 'm')) {
                pieces.add(new Piece(Part.MONTH, "", 0));
                at += 2;
            } else if (twice(rest, 'd')) {
                pieces.add(new Piece(Part.DAY, "", 0));
                at += 2;
            } else if (letter == '.' && rest.length() > 1
                    && Character.toLowerCase(rest.charAt(1)) == 's') {
                int digits = fractionDigits(rest);
                pieces.add(new Piece(Part.FRACTION, "", Math.min(digits, 9)));
                at += 1 + digits;
            } else if (letter == 'Z' && sawHour) {
                pieces.add(new Piece(Part.UTC, "", 0));
                at += 1;
            } else if (sawHour && rest.regionMatches(true, 0, "xxx", 0, 3)) {
                pieces.add(new Piece(Part.OFFSET, "", 0));
                at += 3;
            } else if (sawHour && (letter == 'X' || letter == 'x')) {
                // One X is UTC written as Z, the way Java's own patterns write it.
                pieces.add(new Piece(Part.UTC, "", 0));
                at += 1;
            } else if (sawHour && letter == 'z') {
                // A time zone's name, however many letters ask for it.
                pieces.add(new Piece(Part.LITERAL, "UTC", 0));
                while (at < template.length() && template.charAt(at) == 'z') {
                    at++;
                }
            } else if (sawHour && (letter == '+' || letter == '-' || letter == '±')
                    && rest.length() >= 5 && twice(rest.substring(1), 'h')) {
                boolean colon = rest.length() >= 6 && rest.charAt(3) == ':';
                pieces.add(new Piece(colon ? Part.OFFSET : Part.OFFSET_WITHOUT_COLON, "", 0));
                at += colon ? 6 : 5;
            } else if ("-/.: T".indexOf(letter) >= 0) {
                pieces.add(new Piece(Part.LITERAL, String.valueOf(letter), 0));
                at += 1;
            } else {
                return Optional.empty();
            }
        }
        return sawYear || (sawHour && sawMinute)
                ? Optional.of(new DateTimeTemplate(pieces, template)) : Optional.empty();
    }

    /**
     * The form a sample date shows, such as {@code 2011-01}, {@code 1996-08-01T00:00:00} or
     * {@code 2011-01-01T10:20:30.5+01:00}.
     *
     * @return the form, or nothing when the sample is not a year and a month with an optional day,
     *     time and zone, has a month outside 1 to 12, a day outside 1 to 31, an hour over 23 or a
     *     minute over 59, or a zone without a time
     */
    static Optional<DateTimeTemplate> fromSample(String sample) {
        Matcher parts = SAMPLE.matcher(Objects.requireNonNull(sample, "sample"));
        if (!parts.matches() || outOfRange(parts)
                || (parts.group(8) != null && parts.group(4) == null)) {
            return Optional.empty();
        }
        StringBuilder template = new StringBuilder("yyyy-MM");
        if (parts.group(3) != null) {
            template.append("-dd");
        }
        if (parts.group(4) != null) {
            template.append("'T'HH:mm");
            if (parts.group(6) != null) {
                template.append(":ss");
            }
            if (parts.group(7) != null) {
                template.append('.').append("S".repeat(parts.group(7).length()));
            }
        }
        if (parts.group(8) != null) {
            template.append(parts.group(8).equals("Z") ? "Z"
                    : parts.group(8).contains(":") ? "+hh:mm" : "+hhmm");
        }
        return fromLetters(template.toString());
    }

    /**
     * A value in this form. The moment comes from {@link FormattedStrings#localMoment}, the digits
     * of a fraction from {@code random}, and a zone is always UTC.
     */
    String valueFor(RandomGenerator random) {
        LocalDateTime moment = FormattedStrings.localMoment(random);
        StringBuilder value = new StringBuilder();
        for (Piece piece : pieces) {
            switch (piece.part()) {
                case YEAR -> value.append(String.format(Locale.ROOT, "%04d", moment.getYear()));
                case SHORT_YEAR -> value.append(
                        String.format(Locale.ROOT, "%02d", moment.getYear() % 100));
                case MONTH -> value.append(two(moment.getMonthValue()));
                case DAY -> value.append(two(moment.getDayOfMonth()));
                case HOUR -> value.append(two(moment.getHour()));
                case MINUTE -> value.append(two(moment.getMinute()));
                case SECOND -> value.append(two(moment.getSecond()));
                case FRACTION -> {
                    value.append('.');
                    for (int digit = 0; digit < piece.digits(); digit++) {
                        value.append(random.nextInt(10));
                    }
                }
                case UTC -> value.append('Z');
                case OFFSET -> value.append("+00:00");
                case OFFSET_WITHOUT_COLON -> value.append("+0000");
                case LITERAL -> value.append(piece.text());
            }
        }
        return value.toString();
    }

    /** The template as it was read, or as a sample was turned into one. */
    String written() {
        return written;
    }

    @Override
    public String toString() {
        return written;
    }

    private static boolean twice(String text, char letter) {
        return text.length() >= 2 && Character.toLowerCase(text.charAt(0)) == letter
                && Character.toLowerCase(text.charAt(1)) == letter;
    }

    // The s that follow the dot rest starts with.
    private static int fractionDigits(String rest) {
        int digits = 0;
        while (digits + 1 < rest.length()
                && Character.toLowerCase(rest.charAt(digits + 1)) == 's') {
            digits++;
        }
        return digits;
    }

    // Seconds, offsets and the length of each month are not checked: 2011-02-31 is read.
    private static boolean outOfRange(Matcher parts) {
        return !between(parts.group(2), 1, 12)
                || (parts.group(3) != null && !between(parts.group(3), 1, 31))
                || (parts.group(4) != null && (!between(parts.group(4), 0, 23)
                        || !between(parts.group(5), 0, 59)));
    }

    private static boolean between(String number, int lowest, int highest) {
        int value = Integer.parseInt(number);
        return value >= lowest && value <= highest;
    }

    private static String two(int number) {
        return String.format(Locale.ROOT, "%02d", number);
    }
}
