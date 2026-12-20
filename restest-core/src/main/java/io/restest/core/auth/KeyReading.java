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

import io.restest.core.model.ApiModel;
import io.restest.core.model.SecurityScheme;
import java.io.Serial;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.Set;

/**
 * Reads the text of each key given against the document: the scheme it is for, the place it goes,
 * the key itself and the mask written in its place.
 *
 * <p>The text names a place ({@code header:X-API-Key=<key>}) or a scheme ({@code api_key=<key>}),
 * or is the key alone, for a document that declares one API key.
 */
final class KeyReading {

    static final String HOW_TO_SAY_WHERE = "say where it goes instead: "
            + AuthGiven.OPTION + " header:<name>=<key>, query:<name>=<key> or cookie:<name>=<key>";

    private static final Map<String, Place.Where> PLACES_A_PERSON_CAN_NAME = Map.of(
            "header:", Place.Where.HEADER,
            "query:", Place.Where.QUERY,
            "cookie:", Place.Where.COOKIE);

    private KeyReading() {
    }

    /**
     * One key as read.
     *
     * @param scheme the scheme it is for; empty for a key given with its place
     * @param place where it goes: the place given, or the one the scheme declares
     */
    record Key(AuthGiven given, Optional<String> scheme, Place place, Secret secret) {
    }

    /** Says why a key cannot be used. The message is not written from the text typed. */
    static final class Refused extends Exception {

        @Serial
        private static final long serialVersionUID = 1L;

        Refused(String why) {
            super(why, null, false, false);
        }
    }

    static Key read(AuthGiven given, ApiModel model) throws Refused {
        String text = given.text();
        String named = given.named();
        if (text.isEmpty()) {
            throw new Refused(named + " is empty, and a key is needed after " + AuthGiven.OPTION);
        }
        for (Map.Entry<String, Place.Where> prefix : PLACES_A_PERSON_CAN_NAME.entrySet()) {
            if (text.regionMatches(true, 0, prefix.getKey(), 0, prefix.getKey().length())) {
                return atAPlace(given, prefix.getKey(), prefix.getValue(),
                        text.substring(prefix.getKey().length()));
            }
        }
        Optional<String> scheme = matchSchemePrefix(text, model.securitySchemes().keySet());
        if (scheme.isPresent()) {
            String value = text.substring(scheme.get().length() + 1);
            if (value.isEmpty()) {
                throw new Refused(named + " names the scheme '" + scheme.get()
                        + "' and gives no key after the '='");
            }
            return forAScheme(given, scheme.get(), model.securitySchemes().get(scheme.get()),
                    value);
        }
        SequencedMap<String, SecurityScheme.ApiKey> keySchemes = keySchemes(model);
        // A key on its own may end in =, as one written in Base64 can. An = with more after it ends
        // the name of a scheme, here one the document does not declare: sending the whole text
        // could send a mistyped name with the key.
        boolean namesAScheme = hasValueAfterEquals(text);
        if (keySchemes.size() == 1 && !namesAScheme) {
            Map.Entry<String, SecurityScheme.ApiKey> only = keySchemes.firstEntry();
            return new Key(given, Optional.of(only.getKey()), Place.of(only.getValue()),
                    new Secret(text, Secrets.MARKER));
        }
        String what = namesAScheme
                ? named + " reads as <name>=<key>, and the document declares no scheme of that name"
                : named + " is a key on its own";
        if (keySchemes.isEmpty()) {
            throw new Refused(what + (namesAScheme ? ", nor any API key at all"
                    : ", and the document declares no API key for it to answer")
                    + "; " + HOW_TO_SAY_WHERE + aTokenAlreadyHeld(model));
        }
        String first = keySchemes.firstEntry().getKey();
        if (keySchemes.size() == 1) {
            throw new Refused(what + ": its one API key is " + first + ". Name it: "
                    + AuthGiven.OPTION + " " + first + "=<key>, which also sends a key "
                    + "holding an '=' of its own as it is");
        }
        throw new Refused(what + (namesAScheme ? ": it declares " : ", and the document declares ")
                + keySchemes.size() + " API keys: " + String.join(", ", keySchemes.keySet())
                + ". Name the one it is for: " + AuthGiven.OPTION + " " + first + "=<key>");
    }

    private static boolean hasValueAfterEquals(String text) {
        int equals = text.indexOf('=');
        return equals >= 0 && text.chars().skip(equals).anyMatch(character -> character != '=');
    }

    private static Key atAPlace(AuthGiven given, String prefix, Place.Where where, String rest)
            throws Refused {
        String named = given.named();
        int equals = rest.indexOf('=');
        if (equals < 0) {
            throw new Refused(named + " says which part of the request a key goes in, and not "
                    + "the name it goes under and the key: write it as " + prefix
                    + "<name>=<key>");
        }
        String name = rest.substring(0, equals);
        String value = rest.substring(equals + 1);
        if (name.isEmpty()) {
            throw new Refused(named + " does not say under which name the key goes");
        }
        if (value.isEmpty()) {
            throw new Refused(named + " gives no key after the '='");
        }
        if (value.chars().allMatch(character -> character == '=')) {
            // A key written in Base64 can end in =, and typed without the name it goes under, it
            // then reads as a name followed by nothing but =. The name is not repeated: it may be
            // the key.
            throw new Refused(named + " gives nothing but '=' after the name it goes under, which "
                    + "is how a key written in Base64 ends: write the name first, as " + prefix
                    + "<name>=<key>");
        }
        Place place = new Place(where, name);
        String mask = Secrets.MARKER + "." + where.name().toLowerCase(Locale.ROOT) + "."
                + label(name);
        return new Key(given, Optional.empty(), place, new Secret(value, mask));
    }

    private static Key forAScheme(AuthGiven given, String name, SecurityScheme scheme,
            String value) throws Refused {
        String named = given.named();
        return switch (scheme) {
            case SecurityScheme.ApiKey key -> new Key(given, Optional.of(name), Place.of(key),
                    new Secret(value, Secrets.MARKER + "." + label(name)));
            case SecurityScheme.Http http -> throw new Refused(named + " is for '" + name
                    + "', which is an HTTP " + http.scheme() + " scheme; RESTest 2.0 sends only "
                    + "API keys, so it cannot send this one" + CredentialPlan.heldAlready(http)
                            .map(how -> "; one you already hold goes with every request as " + how)
                            .orElse(""));
            case SecurityScheme.Other other -> throw new Refused(named + " is for '" + name
                    + "', which is a scheme of type " + other.type() + "; RESTest 2.0 sends only "
                    + "API keys, so it cannot send this one");
            case SecurityScheme.Unreadable unreadable -> throw new Refused(named + " is for '"
                    + name + "', which the document declares in a way RESTest cannot use: "
                    + unreadable.why() + "; " + HOW_TO_SAY_WHERE);
        };
    }

    // For a document that declares no API key: what was typed may be the token of an HTTP scheme it
    // does declare.
    private static String aTokenAlreadyHeld(ApiModel model) {
        for (Map.Entry<String, SecurityScheme> scheme : model.securitySchemes().entrySet()) {
            if (scheme.getValue() instanceof SecurityScheme.Http http) {
                Optional<String> how = CredentialPlan.heldAlready(http);
                if (how.isPresent()) {
                    return ". The document's " + scheme.getKey() + " is an HTTP " + http.scheme()
                            + " scheme, and one already held goes with every request as "
                            + how.get();
                }
            }
        }
        return "";
    }

    // A name can hold an =, so a text can begin with two names exactly: the longest wins. One in
    // other capitals counts only when none matches exactly and it is the only one.
    private static Optional<String> matchSchemePrefix(String text, Collection<String> schemes) {
        Optional<String> exactly = schemes.stream()
                .filter(name -> text.startsWith(name + "="))
                .max((one, other) -> Integer.compare(one.length(), other.length()));
        if (exactly.isPresent()) {
            return exactly;
        }
        List<String> otherwise = schemes.stream()
                .filter(name -> text.length() > name.length()
                        && text.regionMatches(true, 0, name + "=", 0, name.length() + 1))
                .toList();
        return otherwise.size() == 1 ? Optional.of(otherwise.get(0)) : Optional.empty();
    }

    /**
     * The API keys the document declares, by the name of their scheme, in its order. {@link #read}
     * and {@link KeyAssignment} ask for them.
     */
    static SequencedMap<String, SecurityScheme.ApiKey> keySchemes(ApiModel model) {
        SequencedMap<String, SecurityScheme.ApiKey> keySchemes = new LinkedHashMap<>();
        model.securitySchemes().forEach((name, scheme) -> {
            if (scheme instanceof SecurityScheme.ApiKey key) {
                keySchemes.put(name, key);
            }
        });
        return keySchemes;
    }

    // A mask can stand inside an address, so it keeps only characters that need no escape there.
    private static String label(String name) {
        StringBuilder written = new StringBuilder(name.length());
        for (char character : name.toCharArray()) {
            boolean safe = (character >= 'a' && character <= 'z')
                    || (character >= 'A' && character <= 'Z')
                    || (character >= '0' && character <= '9')
                    || character == '-' || character == '.' || character == '_'
                    || character == '~';
            written.append(safe ? character : '_');
        }
        return written.toString();
    }

    /**
     * The same keys in the same order, each with a mask of its own. Two names can give one mask, as
     * {@code API Key} and {@code API_Key} do; a number then tells the later ones apart.
     */
    static List<Key> withUniqueMasks(List<Key> keys) {
        Set<String> written = new HashSet<>();
        keys.forEach(key -> written.add(key.secret().mask()));
        Set<String> taken = new HashSet<>();
        List<Key> own = new ArrayList<>(keys.size());
        for (Key key : keys) {
            String mask = key.secret().mask();
            if (taken.add(mask)) {
                own.add(key);
                continue;
            }
            int number = 2;
            while (written.contains(mask + "." + number) || !taken.add(mask + "." + number)) {
                number++;
            }
            own.add(new Key(key.given(), key.scheme(), key.place(),
                    new Secret(key.secret().value(), mask + "." + number)));
        }
        return own;
    }
}
