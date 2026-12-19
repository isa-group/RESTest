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
package io.restest.cli;

import io.restest.core.execution.Interaction;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the {@code Retry-After} header of a reply: a number of seconds, or a moment in any of the
 * three formats HTTP gives, such as {@code Sun, 06 Nov 1994 08:49:37 GMT}. A moment is counted from
 * the reply's {@code Date} header when that can be read, so that the clocks of the two sides need
 * not agree, and from the time of reading otherwise. A moment already past, or {@code 0}, is a wait
 * of no time. A value that cannot be read, such as a word or a negative number, counts as no
 * header, and nothing the header holds makes this throw.
 */
final class RetryAfter {

    private static final DateTimeFormatter IMF_FIXDATE = DateTimeFormatter.RFC_1123_DATE_TIME;

    // Removed before IMF_FIXDATE reads a moment, so that a wrong day name is ignored, as the two
    // old formats ignore it.
    private static final Pattern DAY_NAME = Pattern.compile("^[A-Za-z]{3}, ");

    // Sunday, 06-Nov-94 08:49:37 GMT
    private static final Pattern RFC_850 = Pattern.compile(
            "[A-Za-z]+, (\\d{2})-([A-Za-z]{3})-(\\d{2}) (\\d{2}):(\\d{2}):(\\d{2}) GMT");

    // Sun Nov  6 08:49:37 1994, a day of one digit padded with a space
    private static final Pattern ASCTIME = Pattern.compile(
            "[A-Za-z]{3} ([A-Za-z]{3}) ([ \\d]\\d) (\\d{2}):(\\d{2}):(\\d{2}) (\\d{4})");

    private static final List<String> MONTHS = List.of("jan", "feb", "mar", "apr", "may", "jun",
            "jul", "aug", "sep", "oct", "nov", "dec");

    private RetryAfter() {
    }

    /**
     * When the wait the reply asks for ends, read from the first of its {@code Retry-After}
     * headers that can be read: no earlier than {@code now}, and no later than {@code latest}
     * unless {@code latest} is not after {@code now}. Empty when no such header can be read.
     */
    static Optional<Instant> until(Interaction reply, Instant now, Instant latest) {
        for (String header : reply.responseHeaderValues("Retry-After")) {
            String value = header.strip();
            Optional<Instant> until = readSeconds(value, now, latest);
            if (until.isEmpty()) {
                Optional<Instant> moment = readMoment(value, now);
                if (moment.isPresent()) {
                    Instant sent = reply.responseHeaderValues("Date").stream()
                            .map(date -> readMoment(date.strip(), now))
                            .flatMap(Optional::stream)
                            .findFirst()
                            .orElse(now);
                    until = Optional.of(after(now, Duration.between(sent, moment.get()), latest));
                }
            }
            if (until.isPresent()) {
                return until;
            }
        }
        return Optional.empty();
    }

    private static Optional<Instant> readSeconds(String value, Instant now, Instant latest) {
        if (value.isEmpty() || !value.chars().allMatch(c -> c >= '0' && c <= '9')) {
            return Optional.empty();
        }
        long seconds;
        try {
            seconds = Long.parseLong(value);
        } catch (NumberFormatException tooLong) {
            // More digits than a long holds is still a number of seconds, and longer than any run.
            seconds = Long.MAX_VALUE;
        }
        return Optional.of(after(now, Duration.ofSeconds(seconds), latest));
    }

    /**
     * {@code now} plus {@code wait}, cut at {@code latest}, without overflow. {@code now} when
     * {@code wait} is negative or {@code latest} is not after {@code now}.
     */
    static Instant after(Instant now, Duration wait, Instant latest) {
        if (wait.isNegative() || !latest.isAfter(now)) {
            return now;
        }
        return wait.compareTo(Duration.between(now, latest)) >= 0 ? latest : now.plus(wait);
    }

    private static Optional<Instant> readMoment(String value, Instant now) {
        try {
            return Optional.of(ZonedDateTime.parse(DAY_NAME.matcher(value).replaceFirst(""),
                    IMF_FIXDATE).toInstant());
        } catch (DateTimeParseException notThisWay) {
            // Not IMF-fixdate: one of the two old formats, then.
        }
        Matcher rfc850 = RFC_850.matcher(value);
        if (rfc850.matches()) {
            return at(twoDigitYear(Integer.parseInt(rfc850.group(3)), now), rfc850.group(2),
                    rfc850.group(1), rfc850.group(4), rfc850.group(5), rfc850.group(6));
        }
        Matcher asctime = ASCTIME.matcher(value);
        if (asctime.matches()) {
            return at(Integer.parseInt(asctime.group(6)), asctime.group(1),
                    asctime.group(2).strip(), asctime.group(3), asctime.group(4),
                    asctime.group(5));
        }
        return Optional.empty();
    }

    // The year in this century, or the one before when that is more than 50 years ahead.
    private static int twoDigitYear(int digits, Instant now) {
        int thisYear = now.atZone(ZoneOffset.UTC).getYear();
        int year = thisYear - Math.floorMod(thisYear, 100) + digits;
        return year > thisYear + 50 ? year - 100 : year;
    }

    private static Optional<Instant> at(int year, String month, String day, String hour,
            String minute, String second) {
        int monthNumber = MONTHS.indexOf(month.toLowerCase(Locale.ROOT)) + 1;
        if (monthNumber == 0) {
            return Optional.empty();
        }
        try {
            return Optional.of(LocalDateTime.of(year, monthNumber, Integer.parseInt(day),
                    Integer.parseInt(hour), Integer.parseInt(minute), Integer.parseInt(second))
                    .toInstant(ZoneOffset.UTC));
        } catch (DateTimeException noSuchMoment) {
            return Optional.empty();
        }
    }
}
