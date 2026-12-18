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
import io.restest.core.schema.CanonicalSchema;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * A reply an operation declares under one status key: a code such as {@code 404}, a range such as
 * {@code 4XX}, or {@code default}. {@link Operation#responseFor(int)} chooses among the replies of
 * an operation. Refuses any other key, two different shapes under one media type, and two headers
 * whose names differ only in case.
 *
 * @param status the key, in capitals for a range and in lower case for {@code default}, whatever
 *     the document wrote
 * @param content the shape of the body by media type, normalised
 * @param headers by the names the document writes
 */
public record ResponseModel(
        String status,
        Map<String, CanonicalSchema> content,
        Map<String, HeaderModel> headers,
        Optional<String> description) {

    private static final Pattern VALID_STATUS_KEY =
            Pattern.compile("[1-5][0-9]{2}|[1-5]XX|default");

    /** The key for everything the document has not named. */
    public static final String DEFAULT = "default";

    public ResponseModel {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(description, "description");
        status = normaliseStatus(status);
        content = MediaTypes.normaliseKeys(content, "content");
        headers = checkedHeaders(headers);
    }

    /** A response under the given status key with a JSON body of the given shape. */
    public static ResponseModel json(String status, CanonicalSchema schema) {
        return new ResponseModel(status, Map.of("application/json", schema), Map.of(),
                Optional.empty());
    }

    /** A response under the given status key that declares no body. */
    public static ResponseModel empty(String status) {
        return new ResponseModel(status, Map.of(), Map.of(), Optional.empty());
    }

    /**
     * The shape of the body for a media type: the exact one first, then {@code type/*}, then
     * <code>*&#47;*</code>, whatever the case and parameters of either.
     */
    public Optional<CanonicalSchema> schemaFor(String mediaType) {
        return MediaTypes.lookup(content, mediaType);
    }

    /** The key of {@link #content()} that {@link #schemaFor} uses for a media type. */
    public Optional<String> declaredContentTypeFor(String mediaType) {
        return MediaTypes.lookupKey(content, mediaType);
    }

    /**
     * The declared header of that name, whatever its case: HTTP compares header names without case.
     */
    public Optional<HeaderModel> header(String name) {
        Objects.requireNonNull(name, "name");
        return headers.entrySet().stream()
                .filter(declared -> declared.getKey().equalsIgnoreCase(name))
                .map(Map.Entry::getValue)
                .findFirst();
    }

    /** The range key a status code falls in: {@code 404} is in {@code 4XX}. */
    static String rangeOf(int statusCode) {
        return (statusCode / 100) + "XX";
    }

    private static String normaliseStatus(String status) {
        String trimmed = status.trim();
        String candidate = DEFAULT.equalsIgnoreCase(trimmed)
                ? DEFAULT
                : trimmed.toUpperCase(Locale.ROOT);
        if (!VALID_STATUS_KEY.matcher(candidate).matches()) {
            throw new IllegalArgumentException("a response is declared for a status code (200), a "
                    + "range (2XX) or 'default', not for '" + status + "'");
        }
        return candidate;
    }

    // Names keep the case the document writes. Two that differ only in case are one header in HTTP,
    // and header(String) would answer with whichever came first.
    private static Map<String, HeaderModel> checkedHeaders(Map<String, HeaderModel> headers) {
        Objects.requireNonNull(headers, "headers");
        Map<String, String> seen = new LinkedHashMap<>();
        headers.keySet().forEach(name -> {
            String previous = seen.put(name.toLowerCase(Locale.ROOT), name);
            if (previous != null) {
                throw new IllegalArgumentException("the response declares '" + previous + "' and '"
                        + name + "', which are one header: HTTP header names are case-insensitive");
            }
        });
        return Copies.orderedMap(headers, "headers");
    }
}
