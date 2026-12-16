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
package io.restest.core.auth;

import io.restest.core.auth.KeyReading.Key;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Says why a key cannot be sent: the API might not get it as it was given, a redirection could take
 * it to another machine, or hiding it in what RESTest writes would miss it or hide other text.
 */
final class KeyObjections {

    // Headers a key cannot go in: they say where the request goes, what its body is, and how it and
    // its reply travel; and Cookie holds the cookies. The HTTP client writes some of them itself.
    private static final Set<String> WRITTEN_BY_THE_CLIENT = Set.of("host", "content-length",
            "content-type", "transfer-encoding", "connection", "keep-alive", "te", "trailer",
            "upgrade", "expect", "proxy-connection", "accept-encoding", "cookie");

    private KeyObjections() {
    }

    /**
     * The first objection to a key, or nothing when it can be sent. The text says where the key was
     * given and can name its place. It is not written from the key itself.
     *
     * @param keys the keys of the run, this one included: one held in the mask of any of them
     *     cannot be hidden
     */
    static Optional<String> against(Key key, List<Key> keys, boolean followRedirects) {
        // Each check runs only when the ones before it found nothing, so the first is the one said.
        return checkLength(key)
                .or(() -> checkCharacters(key))
                .or(() -> checkOuterSpaces(key))
                .or(() -> checkCookieValue(key))
                .or(() -> checkName(key))
                .or(() -> checkClientHeaders(key))
                .or(() -> checkRedirects(key, followRedirects))
                .or(() -> checkMasks(key, keys));
    }

    private static Optional<String> checkLength(Key key) {
        if (key.secret().value().length() < Secrets.SHORTEST_KEY) {
            return Optional.of(key.given().named() + " is shorter than " + Secrets.SHORTEST_KEY
                    + " characters: a key is hidden wherever it appears in what the run writes, "
                    + "and one this short would be hidden inside ordinary words and numbers too");
        }
        return Optional.empty();
    }

    private static Optional<String> checkCharacters(Key key) {
        for (char character : key.secret().value().toCharArray()) {
            if (character < 0x20 || character > 0x7E) {
                return Optional.of(key.given().named() + " holds a character that cannot be sent "
                        + "as it is: a line break, a tab or a character outside plain ASCII");
            }
        }
        return Optional.empty();
    }

    private static Optional<String> checkOuterSpaces(Key key) {
        String value = key.secret().value();
        if (value.charAt(0) == ' ' || value.charAt(value.length() - 1) == ' ') {
            return Optional.of(key.given().named() + " begins or ends with a space, which would "
                    + "not reach the API as it was given");
        }
        return Optional.empty();
    }

    private static Optional<String> checkCookieValue(Key key) {
        if (key.place().where() == Place.Where.COOKIE && !fitsACookie(key.secret().value())) {
            return Optional.of(key.given().named() + " goes in a cookie, and holds a character a "
                    + "cookie cannot carry: a space, a quotation mark, a comma, a semicolon or a "
                    + "backslash");
        }
        return Optional.empty();
    }

    private static Optional<String> checkName(Key key) {
        Place place = key.place();
        if (!goesInAHeader(place) || isAToken(place.name())) {
            return Optional.empty();
        }
        // The name is not repeated: it may be the key itself, typed where the name should be.
        String what = place.where() == Place.Where.HEADER ? "header" : "cookie";
        return Optional.of(key.given().named() + " goes in a " + what + " whose name is not one a "
                + what + " can have; " + (key.scheme().isPresent()
                        ? KeyReading.HOW_TO_SAY_WHERE : "write it as " + what + ":<name>=<key>"));
    }

    private static Optional<String> checkClientHeaders(Key key) {
        Place place = key.place();
        if (place.where() == Place.Where.HEADER
                && WRITTEN_BY_THE_CLIENT.contains(place.name().toLowerCase(Locale.ROOT))) {
            return Optional.of(key.given().named() + " goes in " + place.described() + ", which "
                    + "RESTest's HTTP client writes itself"
                    + (place.name().equalsIgnoreCase("cookie")
                            ? "; for a cookie, write " + AuthGiven.OPTION + " cookie:<name>=<key>"
                            : ""));
        }
        return Optional.empty();
    }

    private static Optional<String> checkRedirects(Key key, boolean followRedirects) {
        if (followRedirects && goesInAHeader(key.place())) {
            return Optional.of(key.given().named() + " goes in " + key.place().described()
                    + ", and engine.followRedirects is on: a redirection to another machine would "
                    + "carry the key there. Leave redirections off, or give the key in the query");
        }
        return Optional.empty();
    }

    private static Optional<String> checkMasks(Key key, List<Key> keys) {
        String value = key.secret().value();
        for (Key other : keys) {
            if (other.secret().mask().contains(value) || Secrets.MARKER.contains(value)
                    || value.contains(Secrets.MARKER)) {
                return Optional.of(key.given().named() + " is part of the text RESTest writes in "
                        + "the place of a key, so it could not be hidden");
            }
        }
        return Optional.empty();
    }

    // A cookie travels in the header Cookie.
    private static boolean goesInAHeader(Place place) {
        return place.where() == Place.Where.HEADER || place.where() == Place.Where.COOKIE;
    }

    // The characters RFC 6265 calls cookie-octet. The quotation marks it allows around a value are
    // refused.
    private static boolean fitsACookie(String value) {
        for (char character : value.toCharArray()) {
            boolean allowed = character == 0x21
                    || (character >= 0x23 && character <= 0x2B)
                    || (character >= 0x2D && character <= 0x3A)
                    || (character >= 0x3C && character <= 0x5B)
                    || (character >= 0x5D && character <= 0x7E);
            if (!allowed) {
                return false;
            }
        }
        return true;
    }

    // The characters RFC 9110 allows in the name of a header, and RFC 6265 in that of a cookie.
    private static boolean isAToken(String name) {
        for (char character : name.toCharArray()) {
            boolean allowed = (character >= 'a' && character <= 'z')
                    || (character >= 'A' && character <= 'Z')
                    || (character >= '0' && character <= '9')
                    || "!#$%&'*+-.^_`|~".indexOf(character) >= 0;
            if (!allowed) {
                return false;
            }
        }
        return !name.isEmpty();
    }
}
