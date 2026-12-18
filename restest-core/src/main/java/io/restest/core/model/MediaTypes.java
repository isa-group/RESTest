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

import io.restest.core.internal.Copies;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Media types compared without case, parameters or the white space around them, as the model keys a
 * shape by type and subtype alone: {@code APPLICATION/JSON; charset=utf-8} is
 * {@code application/json}. A lookup tries the exact type, then {@code type/*}, then
 * <code>*&#47;*</code>, where a Swagger 2.0 document with no {@code produces} has its replies.
 */
final class MediaTypes {

    private MediaTypes() {
    }

    /** The type and subtype, lower-cased and trimmed, without parameters. */
    static String normalise(String mediaType) {
        Objects.requireNonNull(mediaType, "mediaType");
        int semicolon = mediaType.indexOf(';');
        String bare = semicolon < 0 ? mediaType : mediaType.substring(0, semicolon);
        return bare.trim().toLowerCase(Locale.ROOT);
    }

    /** The value under the key that {@link #lookupKey} finds. */
    static <T> Optional<T> lookup(Map<String, T> declared, String mediaType) {
        return lookupKey(declared, mediaType).map(declared::get);
    }

    /** The declared key that covers the given media type, the most specific first. */
    static <T> Optional<String> lookupKey(Map<String, T> declared, String mediaType) {
        String wanted = normalise(mediaType);
        if (declared.containsKey(wanted)) {
            return Optional.of(wanted);
        }
        int slash = wanted.indexOf('/');
        if (slash > 0) {
            String subtypeRange = wanted.substring(0, slash) + "/*";
            if (declared.containsKey(subtypeRange)) {
                return Optional.of(subtypeRange);
            }
        }
        return declared.containsKey("*/*") ? Optional.of("*/*") : Optional.empty();
    }

    /**
     * Normalises the keys. Two that become one are kept once when their values are equal, and
     * refused when not.
     */
    static <T> Map<String, T> normaliseKeys(Map<String, T> content, String what) {
        Objects.requireNonNull(content, what);
        Map<String, T> normalised = new LinkedHashMap<>();
        content.forEach((mediaType, value) -> {
            String key = normalise(mediaType);
            T previous = normalised.put(key, value);
            if (previous != null && !previous.equals(value)) {
                throw new IllegalArgumentException(
                        "two different shapes are declared for media type " + key);
            }
        });
        return Copies.orderedMap(normalised, what);
    }
}
