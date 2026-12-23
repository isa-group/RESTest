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

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.OffsetTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * Values of the formats a specification names, and of the kinds {@link ImpliedFormats} reads in a
 * name or a description.
 *
 * <p>Values are drawn at random: some are built, such as dates and e-mail addresses, and some are
 * taken from short lists, such as currency codes. Host names, e-mail addresses and IP addresses are
 * those set aside for documentation, and telephone numbers those set aside for drama.
 */
final class FormattedStrings {

    // Reserved for documentation by RFC 2606, section 3.
    private static final String EXAMPLE_DOMAIN = "example.com";

    // Reserved for documentation by RFC 5737 and RFC 3849.
    private static final String DOCUMENTATION_IPV4 = "192.0.2.";
    private static final String DOCUMENTATION_IPV6 = "2001:db8::";

    // 1990-01-01 and 2040-01-01 as days since 1970: dates are drawn from the first up to the day
    // before the second.
    private static final long EARLIEST_DAY = 7305L;
    private static final long LATEST_DAY = 25567L;

    private static final long SECONDS_IN_A_DAY = 86_400L;

    // The bytes of a value of format byte, before Base64.
    private static final int ENCODED_BYTES = 12;

    private static final int SHORTEST_WORD = 5;
    private static final int LONGEST_WORD = 10;

    private static final String LOWERCASE = "abcdefghijklmnopqrstuvwxyz";

    // Numbers set aside for drama: 07700 900000 to 900999 in the United Kingdom, by Ofcom, and
    // 555-0100 to 555-0199 in every North American area, by NANPA. Written in E.164 form.
    private static final String UK_FICTION = "+447700900";
    private static final String NORTH_AMERICAN_FICTION = "+120255501";

    // Card numbers published for testing; each passes the Luhn check.
    private static final List<String> TEST_CARD_NUMBERS = List.of("4111111111111111",
            "4242424242424242", "5555555555554444", "378282246310005", "6011111111111117");

    private static final List<String> CURRENCIES = List.of("USD", "EUR", "GBP", "JPY", "CHF",
            "CAD", "AUD", "CNY", "SEK", "NOK", "MXN", "BRL", "INR");

    private static final List<String> COUNTRIES = List.of("US", "GB", "DE", "FR", "ES", "IT", "NL",
            "PT", "SE", "JP", "CN", "BR", "IN", "CA", "AU", "MX");

    private static final List<String> LANGUAGES = List.of("en", "es", "fr", "de", "it", "pt",
            "en-US", "en-GB", "es-ES", "pt-BR", "de-DE", "fr-FR");

    private static final String UPPERCASE = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final String DIGITS = "0123456789";

    private static final String SYMBOLS = "@$!%*?&";

    private static final int SHORTEST_PASSWORD = 12;
    private static final int LONGEST_PASSWORD = 16;

    private static final int SHORTEST_USERNAME = 6;
    private static final int LONGEST_USERNAME = 11;

    private static final List<String> PERSON_NAMES = List.of("Alice", "Maria", "Laura", "Sofia",
            "Emma", "Olivia", "Grace", "Hannah", "John", "David", "Daniel", "Lucas", "Peter",
            "Thomas", "James", "Mark", "Smith", "Garcia", "Johnson", "Brown", "Miller", "Davis",
            "Martin", "Lopez", "Wilson", "Taylor", "Moore", "Clark", "Rossi", "Weber", "Novak",
            "Silva");

    private static final String CONSONANTS = "bcdfghjklmnprstvz";
    private static final String VOWELS = "aeiou";
    private static final int SHORTEST_NAME = 6;
    private static final int LONGEST_NAME = 9;

    private static final List<String> GENDERS = List.of("male", "female", "MALE", "FEMALE", "Male",
            "Female", "M", "F", "other");

    private FormattedStrings() {
    }

    /**
     * A password of 12 to 16 characters, with at least one capital, one small letter, one digit and
     * one of {@code @$!%*?&}, in random order.
     */
    static String password(RandomGenerator random) {
        int length = SHORTEST_PASSWORD + random.nextInt(LONGEST_PASSWORD - SHORTEST_PASSWORD + 1);
        String any = UPPERCASE + LOWERCASE + DIGITS + SYMBOLS;
        List<Character> characters = new ArrayList<>(length);
        characters.add(oneCharacterOf(UPPERCASE, random));
        characters.add(oneCharacterOf(LOWERCASE, random));
        characters.add(oneCharacterOf(DIGITS, random));
        characters.add(oneCharacterOf(SYMBOLS, random));
        while (characters.size() < length) {
            characters.add(oneCharacterOf(any, random));
        }
        // Shuffled by hand from the run's own numbers, so the same seed gives the same password.
        for (int i = characters.size() - 1; i > 0; i--) {
            Collections.swap(characters, i, random.nextInt(i + 1));
        }
        StringBuilder password = new StringBuilder(length);
        characters.forEach(password::append);
        return password.toString();
    }

    /** A user name of 6 to 11 characters: a small letter, then small letters and digits. */
    static String username(RandomGenerator random) {
        int length = SHORTEST_USERNAME + random.nextInt(LONGEST_USERNAME - SHORTEST_USERNAME + 1);
        StringBuilder name = new StringBuilder(length).append(oneCharacterOf(LOWERCASE, random));
        String rest = LOWERCASE + DIGITS;
        while (name.length() < length) {
            name.append(oneCharacterOf(rest, random));
        }
        return name.toString();
    }

    /** A given or family name of letters alone, from a short list. */
    static String personName(RandomGenerator random) {
        return oneOf(PERSON_NAMES, random);
    }

    /**
     * A made-up name of 6 to 9 letters: a capital, then consonants and vowels in turn, such as
     * {@code Kavimo}.
     */
    static String nameOfLetters(RandomGenerator random) {
        int length = SHORTEST_NAME + random.nextInt(LONGEST_NAME - SHORTEST_NAME + 1);
        StringBuilder name = new StringBuilder(length);
        for (int letter = 0; letter < length; letter++) {
            name.append(oneCharacterOf(letter % 2 == 0 ? CONSONANTS : VOWELS, random));
        }
        name.setCharAt(0, Character.toUpperCase(name.charAt(0)));
        return name.toString();
    }

    /** A gender, written one of nine ways, such as {@code male}, {@code FEMALE} or {@code M}. */
    static String gender(RandomGenerator random) {
        return oneOf(GENDERS, random);
    }

    private static char oneCharacterOf(String characters, RandomGenerator random) {
        return characters.charAt(random.nextInt(characters.length()));
    }

    /** A telephone number set aside for drama, in E.164 form. */
    static String phone(RandomGenerator random) {
        return random.nextBoolean()
                ? UK_FICTION + String.format(Locale.ROOT, "%03d", random.nextInt(1000))
                : NORTH_AMERICAN_FICTION + String.format(Locale.ROOT, "%02d", random.nextInt(100));
    }

    /** A card number published for testing. */
    static String testCardNumber(RandomGenerator random) {
        return oneOf(TEST_CARD_NUMBERS, random);
    }

    /** A currency code of ISO 4217, of three letters. */
    static String currency(RandomGenerator random) {
        return oneOf(CURRENCIES, random);
    }

    /** A country code of ISO 3166-1, of two letters. */
    static String country(RandomGenerator random) {
        return oneOf(COUNTRIES, random);
    }

    /** A language tag of BCP 47: a language, or a language and a region. */
    static String language(RandomGenerator random) {
        return oneOf(LANGUAGES, random);
    }

    /** A moment written as an HTTP date, such as {@code Sun, 06 Nov 1994 08:49:37 GMT}. */
    static String httpDate(RandomGenerator random) {
        return moment(random).format(HTTP_DATE);
    }

    private static final DateTimeFormatter HTTP_DATE =
            DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.ROOT);

    /** A moment written as the seconds since the start of 1970. */
    static String epochSeconds(RandomGenerator random) {
        return Long.toString(moment(random).toEpochSecond());
    }

    /** A moment written as the milliseconds since the start of 1970. */
    static String epochMillis(RandomGenerator random) {
        return Long.toString(moment(random).toInstant().toEpochMilli() + random.nextInt(1000));
    }

    /** A moment from 1990-01-01 to 2039-12-31, at UTC. */
    static LocalDateTime localMoment(RandomGenerator random) {
        return moment(random).toLocalDateTime();
    }

    private static String oneOf(List<String> values, RandomGenerator random) {
        return values.get(random.nextInt(values.size()));
    }

    /**
     * A value of the format named: {@code date-time}, {@code date}, {@code time}, {@code duration},
     * {@code email}, {@code idn-email}, {@code hostname}, {@code idn-hostname}, {@code ipv4},
     * {@code ipv6}, {@code uri}, {@code url}, {@code iri}, {@code uri-reference},
     * {@code iri-reference}, {@code uuid}, {@code byte}, {@code json-pointer} or
     * {@code relative-json-pointer}.
     *
     * @return the value, or nothing for another format
     */
    static Optional<String> of(String format, RandomGenerator random) {
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(random, "random");
        return Optional.ofNullable(switch (format) {
            case "date-time" -> moment(random).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
            case "date" -> LocalDate.ofEpochDay(day(random)).toString();
            case "time" -> OffsetTime.of(random.nextInt(24), random.nextInt(60), random.nextInt(60),
                    0, ZoneOffset.UTC).format(DateTimeFormatter.ISO_OFFSET_TIME);
            case "duration" -> Duration.ofSeconds(1 + random.nextInt((int) SECONDS_IN_A_DAY))
                    .toString();
            // An ASCII address or host name is also an internationalised one (RFC 6531, RFC 5890).
            case "email", "idn-email" -> word(random) + "@" + EXAMPLE_DOMAIN;
            case "hostname", "idn-hostname" -> word(random) + "." + EXAMPLE_DOMAIN;
            case "ipv4" -> DOCUMENTATION_IPV4 + (1 + random.nextInt(254));
            case "ipv6" -> DOCUMENTATION_IPV6 + Integer.toHexString(1 + random.nextInt(0xFFFF));
            // url is no format JSON Schema defines; it is read as uri.
            case "uri", "url", "iri" -> "https://" + EXAMPLE_DOMAIN + "/" + word(random);
            case "uri-reference", "iri-reference" -> "/" + word(random);
            case "uuid" -> identifier(random).toString();
            case "byte" -> Base64.getEncoder().encodeToString(bytes(random));
            case "json-pointer" -> "/" + word(random);
            case "relative-json-pointer" -> random.nextInt(4) + "/" + word(random);
            default -> null;
        });
    }

    private static OffsetDateTime moment(RandomGenerator random) {
        return Instant.ofEpochSecond(day(random) * SECONDS_IN_A_DAY
                + random.nextInt((int) SECONDS_IN_A_DAY)).atOffset(ZoneOffset.UTC);
    }

    private static long day(RandomGenerator random) {
        return EARLIEST_DAY + random.nextLong(LATEST_DAY - EARLIEST_DAY);
    }

    // A version 4 UUID of RFC 9562, drawn from random so that a seed gives the same.
    private static UUID identifier(RandomGenerator random) {
        long high = (random.nextLong() & ~0xF000L) | 0x4000L;
        long low = (random.nextLong() & 0x3FFFFFFFFFFFFFFFL) | Long.MIN_VALUE;
        return new UUID(high, low);
    }

    private static byte[] bytes(RandomGenerator random) {
        byte[] some = new byte[ENCODED_BYTES];
        random.nextBytes(some);
        return some;
    }

    private static String word(RandomGenerator random) {
        int length = SHORTEST_WORD + random.nextInt(LONGEST_WORD - SHORTEST_WORD + 1);
        StringBuilder word = new StringBuilder(length);
        for (int letter = 0; letter < length; letter++) {
            word.append(LOWERCASE.charAt(random.nextInt(LOWERCASE.length())));
        }
        return word.toString();
    }
}
