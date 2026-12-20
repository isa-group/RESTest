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

import io.restest.core.model.ParameterLocation;
import io.restest.core.model.SecurityScheme;
import java.util.Locale;
import java.util.Objects;

/**
 * Where in a request a key travels, and the name it goes under there. Two places are the same when
 * a request could not tell them apart: a header is named without regard to capitals, as RFC 9110
 * says, and every other place exactly.
 */
public record Place(Where where, String name) {

    /** The parts of a request a key can travel in. */
    public enum Where {
        HEADER("header", "header"),
        QUERY("query parameter", "query"),
        /** A cookie, in the one {@code Cookie} header of the request. */
        COOKIE("cookie", "cookie"),
        /** A field of a body written as a web form. */
        FORM_FIELD("form field", "formField");

        private final String words;
        private final String reportWord;

        Where(String words, String reportWord) {
            this.words = words;
            this.reportWord = reportWord;
        }

        /** The words a sentence names this part of a request in: "query parameter". */
        public String words() {
            return words;
        }

        /** The word {@code report.json} writes for it, such as {@code query}. */
        public String reportWord() {
            return reportWord;
        }

        /** Where a parameter in a header, the query or a cookie travels. Any other throws. */
        static Where of(ParameterLocation location) {
            return switch (location) {
                case HEADER -> HEADER;
                case QUERY -> QUERY;
                case COOKIE -> COOKIE;
                default -> throw new IllegalStateException("a key never fills the "
                        + location.written());
            };
        }
    }

    public Place {
        Objects.requireNonNull(where, "where");
        Objects.requireNonNull(name, "name");
        if (name.isEmpty()) {
            throw new IllegalArgumentException("a place in a request has a name");
        }
    }

    /** Where the document says the key of this scheme goes. */
    static Place of(SecurityScheme.ApiKey scheme) {
        return new Place(Where.of(scheme.location()), scheme.name());
    }

    /** Whether a request could not tell this place from the other one. */
    public boolean sameAs(Place other) {
        return where == other.where && (where == Where.HEADER
                ? name.equalsIgnoreCase(other.name) : name.equals(other.name));
    }

    /** The place in words: "the header api_key", "the query parameter apiKey". */
    public String described() {
        return "the " + where.words() + " " + name;
    }

    /**
     * The place as a text for the key of a map, a header named in lower case. It agrees with
     * {@link #sameAs} on names in ASCII; on others it may not: {@link #sameAs} takes the long s,
     * U+017F, for s, and this does not.
     */
    String identity() {
        return where + " " + (where == Where.HEADER ? name.toLowerCase(Locale.ROOT) : name);
    }
}
