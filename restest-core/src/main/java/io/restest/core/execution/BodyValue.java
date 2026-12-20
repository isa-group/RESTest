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
package io.restest.core.execution;

import io.restest.core.json.JsonValue;
import java.util.Objects;
import java.util.Optional;

/**
 * The request body chosen for one {@link TestCase}. When the request is built, {@code value} is
 * written as JSON or as the fields of a web form, as {@code mediaType} says, unless {@code sentAs}
 * holds the text to send instead, as for a body broken on purpose. {@code origin} is where the body
 * as a whole came from: a field may have come from elsewhere, such as an identifier read from an
 * earlier reply.
 *
 * @param mediaType the media type the body is sent as, as chosen
 * @param value the content of the body; with {@code sentAs}, the content that text was made from
 * @param sentAs the exact text sent, when it is not {@code value} written out; empty text is a body
 *     of no bytes
 */
public record BodyValue(String mediaType, JsonValue value, ValueOrigin origin,
        Optional<String> sentAs) {

    public BodyValue {
        Objects.requireNonNull(mediaType, "mediaType");
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(sentAs, "sentAs");
        if (mediaType.isBlank()) {
            throw new IllegalArgumentException("a body value has a media type");
        }
    }

    /** A body sent as {@code value} written out, which is every body but one broken on purpose. */
    public BodyValue(String mediaType, JsonValue value, ValueOrigin origin) {
        this(mediaType, value, origin, Optional.empty());
    }

    /**
     * The same body, sent as {@code text} under {@code mediaType} rather than as its value written
     * out; empty text is a body of no bytes. It keeps the value and the origin the text was made
     * from.
     */
    public BodyValue withTextSent(String mediaType, String text) {
        return new BodyValue(mediaType, value, origin, Optional.of(Objects.requireNonNull(text,
                "text")));
    }
}
