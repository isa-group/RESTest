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

import io.restest.core.schema.CanonicalSchema;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The request body of an operation: what it accepts in each media type, keyed by the media type
 * normalised as {@link #contentFor(String)} compares them. Refuses a required body that declares no
 * media type, and two different contents under one media type.
 */
public record RequestBodyModel(
        boolean required,
        Map<String, BodyContent> content,
        Optional<String> description) {

    public RequestBodyModel {
        Objects.requireNonNull(description, "description");
        content = MediaTypes.normaliseKeys(content, "content");
        // Refused: with no media type there is nothing to send the body as, nor a shape to fill.
        if (required && content.isEmpty()) {
            throw new IllegalArgumentException(
                    "a required request body declares no media type, so no request could be sent");
        }
    }

    /** A body of the given shape, sent as {@code application/json}. */
    public static RequestBodyModel json(CanonicalSchema schema, boolean required) {
        return new RequestBodyModel(required, Map.of("application/json", BodyContent.of(schema)),
                Optional.empty());
    }

    /** A body offering these shapes, with no examples beside them. */
    public static RequestBodyModel ofShapes(boolean required,
            Map<String, CanonicalSchema> shapes) {
        Map<String, BodyContent> content = new LinkedHashMap<>();
        Objects.requireNonNull(shapes, "shapes")
                .forEach((mediaType, schema) -> content.put(mediaType, BodyContent.of(schema)));
        return new RequestBodyModel(required, content, Optional.empty());
    }

    /**
     * The content for a media type: the exact one first, then {@code type/*}, then
     * <code>*&#47;*</code>, whatever the case and parameters of either.
     */
    public Optional<BodyContent> contentFor(String mediaType) {
        return MediaTypes.lookup(content, mediaType);
    }

    /**
     * The shape accepted for the given media type, found the same way {@link #contentFor} finds it.
     */
    public Optional<CanonicalSchema> schemaFor(String mediaType) {
        return contentFor(mediaType).map(BodyContent::schema);
    }

    /** The media types the body is declared for, normalised, in the document's order. */
    public Set<String> mediaTypes() {
        return content.keySet();
    }
}
