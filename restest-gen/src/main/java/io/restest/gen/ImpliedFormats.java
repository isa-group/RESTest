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

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.random.RandomGenerator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The kind of value a piece of text is meant to be, read from its name or its description:
 * {@code billing_email} is an e-mail address, and a description naming ISO 3166-1 asks for a
 * country code.
 *
 * <p>{@link #of} reads the description first and the name after it. A date or a time written out is
 * read by {@link DateTimeTemplate}. Whether to send a value of the kind is the decision of the
 * caller.
 */
final class ImpliedFormats {

    /** The kinds a name or a description can imply. */
    enum Kind { EMAIL, URI, UUID, DATE, DATE_TIME, DURATION, PHONE, CARD, CURRENCY, COUNTRY,
        LANGUAGE, HTTP_DATE, EPOCH_SECONDS, EPOCH_MILLIS, TEMPLATE, PASSWORD, USERNAME,
        PERSON_NAME, NAME, GENDER }

    /**
     * What a name or a description implies, and the rule that recognised it.
     *
     * @param rule the rule, by its id in the table, such as {@code D7}
     * @param template the form of a date or a time, present for a {@link Kind#TEMPLATE}
     */
    record Implied(Kind kind, String rule, Optional<DateTimeTemplate> template) {

        Implied {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(rule, "rule");
            Objects.requireNonNull(template, "template");
        }

        /** A value of this kind, from {@link FormattedStrings} or from the template. */
        String valueFor(RandomGenerator random) {
            return switch (kind) {
                case EMAIL -> FormattedStrings.of("email", random).orElseThrow();
                case URI -> FormattedStrings.of("uri", random).orElseThrow();
                case UUID -> FormattedStrings.of("uuid", random).orElseThrow();
                case DATE -> FormattedStrings.of("date", random).orElseThrow();
                case DATE_TIME -> FormattedStrings.of("date-time", random).orElseThrow();
                case DURATION -> FormattedStrings.of("duration", random).orElseThrow();
                case PHONE -> FormattedStrings.phone(random);
                case CARD -> FormattedStrings.testCardNumber(random);
                case CURRENCY -> FormattedStrings.currency(random);
                case COUNTRY -> FormattedStrings.country(random);
                case LANGUAGE -> FormattedStrings.language(random);
                case HTTP_DATE -> FormattedStrings.httpDate(random);
                case EPOCH_SECONDS -> FormattedStrings.epochSeconds(random);
                case EPOCH_MILLIS -> FormattedStrings.epochMillis(random);
                case TEMPLATE -> template.orElseThrow().valueFor(random);
                case PASSWORD -> FormattedStrings.password(random);
                case USERNAME -> FormattedStrings.username(random);
                case PERSON_NAME -> FormattedStrings.personName(random);
                case NAME -> FormattedStrings.nameOfLetters(random);
                case GENDER -> FormattedStrings.gender(random);
            };
        }
    }

    private record DescribedName(String name, List<String> words, String description) {
    }

    private interface Rule {
        Optional<Implied> match(DescribedName described);
    }

    // The words a description may start with before it names the kind, such as "a valid".
    private static final String AT_THE_START =
            "^\\s*(?:(?:a valid|an optional|the|an|a|optional)\\s+)?";

    // A run of the characters templates are written with, from the start of a word. template takes
    // the run whole or not at all: a part of it would be another form.
    private static final Pattern A_TEMPLATE = Pattern.compile("(?<![A-Za-z'])[yYmMdDhH]"
            + "(?:[yYmMdDhHsSTZXxz'±+:\\-/.]| (?=[hH]{2}))*+(?![A-Za-z0-9'])");

    // A date after "format", "e.g.", "example", "for instance", "such as" or "like". A date only
    // mentioned elsewhere in the text is no sample.
    private static final Pattern A_SAMPLE = Pattern.compile("(?i:\\bformat\\b|\\be\\.?g\\.|"
            + "\\bexample\\b|\\bfor instance\\b|\\bsuch as\\b|\\blike\\b)[\\s:(\"'`]{0,3}"
            + "(?<![\\d-])(\\d{4}-\\d{2}(?:-\\d{2})?(?:T\\d{2}:\\d{2}(?::\\d{2}(?:\\.\\d{1,9})?)?"
            + "(?:Z|[+-]\\d{2}:?\\d{2})?)?)(?![\\d-])");

    private static final String SINCE_1970 = "\\bunix\\b|\\bepoch\\b|\\bsince (?:the start of )?1970\\b";

    // Short forms of each kind in a name. A closed list: count and cursor only begin like country
    // and currency.
    private static final Map<String, Set<String>> SHORT_FOR = Map.of(
            "country", Set.of("ctry", "cntry"),
            "currency", Set.of("cur", "curr", "ccy"),
            "language", Set.of("lang", "lng"),
            "locale", Set.of("loc"));

    private static final Pattern A_CODE_FOR = Pattern.compile(
            "\\b(country|currency|language|locale)[ -](codes?|tags?)\\b", Pattern.CASE_INSENSITIVE);

    // Read in this order; the first rule that recognises a described name decides.
    private static final List<Rule> RULES = List.of(
            // First a template or a sample date: the most precise thing a description can say.
            template("T1"),
            sample("T2"),
            contains("D1", "\\bISO[ -]?639|\\bBCP[ -]?47\\b|\\bRFC[ -]?5646|\\bIETF language tag",
                    Kind.LANGUAGE),
            // ISO 3166-2 codes name subdivisions, such as provinces, not countries.
            containsUnless("D2", "\\bISO[ -]?3166", "\\b3166-2(?![\\d-])", Kind.COUNTRY),
            contains("D3", "\\bISO[ -]?4217", Kind.CURRENCY),
            contains("T3", "\\bRFC[ -]?3339", Kind.DATE_TIME),
            containsBoth("T4", "\\bISO[ -]?8601", "\\bdurations?\\b", Kind.DURATION),
            // Not RFC 822, 2822 or 7231, which are also the standards for e-mail addresses and for
            // the headers an HTTP request carries.
            contains("T5", "\\bRFC[ -]?1123\\b|\\bHTTP-date\\b|\\bIMF-fixdate\\b", Kind.HTTP_DATE),
            containsBoth("T6m", SINCE_1970, "\\bmilli", Kind.EPOCH_MILLIS),
            contains("T6", SINCE_1970, Kind.EPOCH_SECONDS),
            contains("D6", "\\bE\\.?164\\b", Kind.PHONE),
            codeMatchingName("D7"),
            startsWith("D8", "(?:uuid|guid)\\b", Kind.UUID),
            startsWith("D9", "(?:e-?mail(?: address)?|email address)\\b", Kind.EMAIL),
            startsWith("D10", "(?:url|uri|link|web address|web ?site)\\b", Kind.URI),
            startsWith("D11", "(?:(?:tele)?phone|mobile)(?: number)?\\b", Kind.PHONE),
            // Then the name, by the words it ends in.
            lastWordAt("N1", Kind.DATE_TIME),
            endsIn("N2", Kind.EMAIL, "email", "mail"),
            endsIn("N3", Kind.URI, "url", "uri", "website", "homepage"),
            endsIn("N4", Kind.UUID, "uuid", "guid"),
            endsIn("N5", Kind.DATE_TIME, "timestamp"),
            endsIn("N6", Kind.DATE, "birthday", "dob"),
            endsIn("N7", Kind.PHONE, "phone", "mobile", "tel", "telephone"),
            endsIn("N8", Kind.CARD, "card", "creditcard", "cardnumber", "ccnumber"),
            endsIn("N9", Kind.CURRENCY, "currency"),
            endsIn("N10", Kind.LANGUAGE, "language", "lang", "locale", "mothertongue"),
            endsIn("N11", Kind.PASSWORD, "password", "passwd", "pwd", "passphrase"),
            // login alone is a user name; no rule reads lastLogin. Neither rule applies where the
            // description mentions an e-mail address.
            unless("\\be-?mail", endsIn("N12", Kind.USERNAME, "username", "loginname", "nickname")),
            unless("\\be-?mail", wholeName("N12", Kind.USERNAME, "login")),
            endsIn("N13", Kind.PERSON_NAME, "firstname", "givenname", "forename", "middlename",
                    "lastname", "surname", "familyname", "fullname"),
            endsIn("N14", Kind.GENDER, "gender", "sex"),
            // A bare name may name anything, so a made-up name of letters is sent. companyName or
            // fileName is left alone.
            wholeName("N15", Kind.NAME, "name"));

    private ImpliedFormats() {
    }

    /**
     * What the name and the description of a parameter or property imply it is meant to be.
     *
     * @param name the name of the parameter or property, or of the list a piece belongs to
     * @param description the description, or null
     * @return the kind and the rule that recognised it, or nothing when no rule does
     */
    static Optional<Implied> of(String name, String description) {
        Objects.requireNonNull(name, "name");
        DescribedName described = new DescribedName(name, wordsOf(name), description == null ? "" : description);
        for (Rule rule : RULES) {
            Optional<Implied> implied = rule.match(described);
            if (implied.isPresent()) {
                return implied;
            }
        }
        return Optional.empty();
    }

    /**
     * A name taken apart into the words it is written with, in lower case: at every capital that
     * follows a small letter or a digit, at the end of a run of capitals, and at anything that is
     * not a letter or a digit. {@code billing_email}, {@code ccNumber} and {@code HTTPProxyURL}
     * are {@code billing email}, {@code cc number} and {@code http proxy url}.
     */
    static List<String> wordsOf(String name) {
        String spaced = name.replaceAll("([a-z0-9])([A-Z])", "$1 $2")
                .replaceAll("([A-Z]+)([A-Z][a-z])", "$1 $2");
        return Arrays.stream(spaced.split("[^A-Za-z0-9]+"))
                .filter(word -> !word.isEmpty())
                .map(word -> word.toLowerCase(Locale.ROOT))
                .toList();
    }

    private static Rule template(String id) {
        return described -> {
            Matcher found = A_TEMPLATE.matcher(described.description());
            Optional<DateTimeTemplate> longest = Optional.empty();
            while (found.find()) {
                // Separators at the end, such as the dot of a sentence, are not part of the
                // template.
                String run = found.group().replaceAll("[.:,/-]+$", "");
                Optional<DateTimeTemplate> read = DateTimeTemplate.fromLetters(run);
                // The fullest form a description writes is the one it means: "YYYY-MM or YYYY"
                // means months, and "±hh:mm after yyyy-MM-ddTHH:mm±hh:mm" means the whole moment.
                if (read.isPresent() && (longest.isEmpty()
                        || read.get().written().length() > longest.get().written().length())) {
                    longest = read;
                }
            }
            return longest.map(template -> new Implied(Kind.TEMPLATE, id, Optional.of(template)));
        };
    }

    private static Rule sample(String id) {
        return described -> {
            Matcher found = A_SAMPLE.matcher(described.description());
            while (found.find()) {
                Optional<DateTimeTemplate> read = DateTimeTemplate.fromSample(found.group(1));
                if (read.isPresent()) {
                    return Optional.of(new Implied(Kind.TEMPLATE, id, read));
                }
            }
            return Optional.empty();
        };
    }

    private static Rule contains(String id, String expression, Kind kind) {
        Pattern pattern = Pattern.compile(expression, Pattern.CASE_INSENSITIVE);
        return described -> pattern.matcher(described.description()).find()
                ? Optional.of(new Implied(kind, id, Optional.empty())) : Optional.empty();
    }

    private static Rule containsUnless(String id, String expression, String unless, Kind kind) {
        Pattern pattern = Pattern.compile(expression, Pattern.CASE_INSENSITIVE);
        Pattern not = Pattern.compile(unless, Pattern.CASE_INSENSITIVE);
        return described -> pattern.matcher(described.description()).find()
                && !not.matcher(described.description()).find()
                ? Optional.of(new Implied(kind, id, Optional.empty())) : Optional.empty();
    }

    private static Rule containsBoth(String id, String one, String other, Kind kind) {
        Pattern first = Pattern.compile(one, Pattern.CASE_INSENSITIVE);
        Pattern second = Pattern.compile(other, Pattern.CASE_INSENSITIVE);
        return described -> first.matcher(described.description()).find()
                && second.matcher(described.description()).find()
                ? Optional.of(new Implied(kind, id, Optional.empty())) : Optional.empty();
    }

    private static Rule startsWith(String id, String expression, Kind kind) {
        Pattern pattern = Pattern.compile(AT_THE_START + expression, Pattern.CASE_INSENSITIVE);
        return described -> pattern.matcher(described.description()).find()
                ? Optional.of(new Implied(kind, id, Optional.empty())) : Optional.empty();
    }

    // "A valid country code": a code of a country, a currency, a language or a locale, when a word
    // of the name is that kind or its short form, or the name is its initials, such as cc.
    // Otherwise the description only mentions such a code.
    private static Rule codeMatchingName(String id) {
        return described -> {
            String joined = String.join("", described.words());
            if (joined.isEmpty()) {
                return Optional.empty();
            }
            Matcher found = A_CODE_FOR.matcher(described.description());
            while (found.find()) {
                String kind = found.group(1).toLowerCase(Locale.ROOT);
                String initials = kind.charAt(0) + found.group(2).substring(0, 1)
                        .toLowerCase(Locale.ROOT);
                boolean matchesName = joined.equals(initials)
                        || described.words().stream().anyMatch(word ->
                                word.equals(kind) || SHORT_FOR.get(kind).contains(word));
                if (matchesName) {
                    return Optional.of(new Implied(switch (kind) {
                        case "country" -> Kind.COUNTRY;
                        case "currency" -> Kind.CURRENCY;
                        default -> Kind.LANGUAGE;
                    }, id, Optional.empty()));
                }
            }
            return Optional.empty();
        };
    }

    // A name of two words or more whose last is at: createdAt, arrives_at.
    private static Rule lastWordAt(String id, Kind kind) {
        return described -> described.words().size() > 1 && described.words().getLast().equals("at")
                ? Optional.of(new Implied(kind, id, Optional.empty())) : Optional.empty();
    }

    // A rule read only when the description does not match the expression.
    private static Rule unless(String expression, Rule rule) {
        Pattern not = Pattern.compile(expression, Pattern.CASE_INSENSITIVE);
        return described -> not.matcher(described.description()).find() ? Optional.empty()
                : rule.match(described);
    }

    // A name that is one of these and nothing more: login, but not lastLogin.
    private static Rule wholeName(String id, Kind kind, String... names) {
        Set<String> wanted = Set.of(names);
        return described -> described.words().size() == 1 && wanted.contains(described.words().getFirst())
                ? Optional.of(new Implied(kind, id, Optional.empty())) : Optional.empty();
    }

    // A name whose last one, two or three words, joined, are one of these: homePage ends in
    // homepage, billing_email in email.
    private static Rule endsIn(String id, Kind kind, String... endings) {
        Set<String> wanted = Set.of(endings);
        return described -> {
            List<String> words = described.words();
            for (int last = Math.min(3, words.size()); last >= 1; last--) {
                if (wanted.contains(String.join("", words.subList(words.size() - last,
                        words.size())))) {
                    return Optional.of(new Implied(kind, id, Optional.empty()));
                }
            }
            return Optional.empty();
        };
    }
}
