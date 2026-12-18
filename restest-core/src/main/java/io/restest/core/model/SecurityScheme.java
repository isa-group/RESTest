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
package io.restest.core.model;

import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * A security scheme a document declares, by which a caller proves who it is;
 * {@link SecurityRequirement} says which a request needs. RESTest sends a value for an
 * {@link ApiKey} only, given by the person who runs it; the other kinds are kept so that a run can
 * say what it does not send.
 */
public sealed interface SecurityScheme {

    /**
     * A scheme of type {@code apiKey}: a key sent under {@code name} in a header, the query or a
     * cookie. Refuses any other location, and a blank name.
     */
    record ApiKey(ParameterLocation location, String name) implements SecurityScheme {

        public ApiKey {
            Objects.requireNonNull(location, "location");
            Objects.requireNonNull(name, "name");
            if (location != ParameterLocation.HEADER && location != ParameterLocation.QUERY
                    && location != ParameterLocation.COOKIE) {
                throw new IllegalArgumentException("a key travels in a header, the query or a "
                        + "cookie, not in the " + location.written());
            }
            if (name.isBlank()) {
                throw new IllegalArgumentException("a key travels under a name");
            }
        }
    }

    /**
     * A scheme of type {@code http}: a credential in the {@code Authorization} header, such as a
     * bearer token.
     *
     * @param scheme trimmed and in lower case, such as {@code bearer} or {@code basic}
     */
    record Http(String scheme, Optional<String> bearerFormat) implements SecurityScheme {

        public Http {
            Objects.requireNonNull(scheme, "scheme");
            Objects.requireNonNull(bearerFormat, "bearerFormat");
            if (scheme.isBlank()) {
                throw new IllegalArgumentException("an HTTP scheme has a name, such as bearer");
            }
            scheme = scheme.trim().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * A scheme kept by its type alone, such as {@code oauth2}, {@code openIdConnect} or
     * {@code mutualTLS}.
     */
    record Other(String type) implements SecurityScheme {

        public Other {
            Objects.requireNonNull(type, "type");
            if (type.isBlank()) {
                throw new IllegalArgumentException("a scheme has a type");
            }
        }
    }

    /**
     * A scheme declared in a way RESTest cannot use, such as a key with no name.
     *
     * @param why what is wrong with it, fit to print
     */
    record Unreadable(String why) implements SecurityScheme {

        public Unreadable {
            Objects.requireNonNull(why, "why");
            if (why.isBlank()) {
                throw new IllegalArgumentException("an unreadable scheme says why it is");
            }
        }
    }

    /**
     * A phrase naming the kind of scheme, such as {@code an API key in the header X-API-Key} or
     * {@code an HTTP bearer credential}.
     */
    default String described() {
        return switch (this) {
            case ApiKey key -> "an API key in the " + key.location().written() + " " + key.name();
            case Http http -> "an HTTP " + http.scheme() + " credential";
            case Other other -> "a scheme of type " + other.type();
            case Unreadable unreadable -> "a scheme that cannot be used: " + unreadable.why();
        };
    }
}
