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

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * The bytes of a request or reply body, with the media type they were sent or received under. A
 * reply's body is as the engine delivered it, which may be decompressed. An engine behind
 * {@link io.restest.core.auth.CredentialedEngine} keeps a key handed over with {@code --auth}; in
 * an interaction {@code CredentialedEngine} passes on, text that stands for the key replaces it, so
 * the length may differ from what travelled. When the engine keeps only the first bytes of a large
 * body, {@code wireLength} says how many came, never how many a reply declared. The bytes are
 * copied in and out, and compared by content.
 *
 * @param content the bytes kept, which may be fewer than those delivered
 * @param wireLength how many bytes were delivered, when known; never fewer than {@code content}
 */
public record Payload(byte[] content, String mediaType, Optional<Long> wireLength) {

    /**
     * The media type given to a body that nothing names a type for: the one RFC 2046 gives
     * arbitrary binary data, rather than a guess.
     */
    public static final String UNKNOWN_MEDIA_TYPE = "application/octet-stream";

    public Payload {
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(mediaType, "mediaType");
        Objects.requireNonNull(wireLength, "wireLength");
        if (mediaType.isBlank()) {
            throw new IllegalArgumentException("a payload has a media type");
        }
        if (wireLength.isPresent() && wireLength.get() < content.length) {
            throw new IllegalArgumentException("wireLength (" + wireLength.get() + ") cannot be "
                    + "less than the retained content (" + content.length + " bytes)");
        }
        content = content.clone();
    }

    /** A payload of the given bytes and media type, not truncated. */
    public static Payload of(byte[] content, String mediaType) {
        return new Payload(content, mediaType, Optional.empty());
    }

    /** An empty payload of the given media type, for a body that was declared but sent empty. */
    public static Payload empty(String mediaType) {
        return new Payload(new byte[0], mediaType, Optional.empty());
    }

    /** A payload holding the given text, encoded as UTF-8. */
    public static Payload text(String text, String mediaType) {
        Objects.requireNonNull(text, "text");
        return new Payload(text.getBytes(StandardCharsets.UTF_8), mediaType, Optional.empty());
    }

    /**
     * A payload of the first bytes of a body of {@code wireLength} bytes, which is more than
     * {@code retained} holds.
     */
    public static Payload partial(byte[] retained, String mediaType, long wireLength) {
        if (wireLength <= retained.length) {
            throw new IllegalArgumentException("a partial payload's wireLength (" + wireLength
                    + ") must exceed the retained bytes (" + retained.length + "); use of(...) if "
                    + "nothing was actually dropped");
        }
        return new Payload(retained, mediaType, Optional.of(wireLength));
    }

    /**
     * Whether a reply of this media type is JSON: {@code application/json} or a type with the
     * {@code +json} suffix of RFC 6839, section 3.1, its parameters, spaces and case ignored.
     */
    public static boolean isJson(String mediaType) {
        String type = mediaType.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
        return type.equals("application/json") || type.endsWith("+json");
    }

    /** A copy of the bytes, so that changing it changes no payload. */
    @Override
    public byte[] content() {
        return content.clone();
    }

    /** How many bytes this payload keeps, which may be fewer than were delivered. */
    public int size() {
        return content.length;
    }

    /**
     * How many bytes were delivered: {@code wireLength} when known, {@link #size()} otherwise. A
     * declared {@code Content-Length} compares with this, not with {@code size()}.
     */
    public long deliveredLength() {
        return wireLength.orElse((long) content.length);
    }

    /** Whether this payload keeps fewer bytes than were delivered. */
    public boolean truncated() {
        return wireLength.map(length -> length > content.length).orElse(false);
    }

    /** Equal when the bytes, the media type and {@code wireLength} are. */
    @Override
    public boolean equals(Object other) {
        return other instanceof Payload payload
                && Arrays.equals(content, payload.content)
                && mediaType.equals(payload.mediaType)
                && wireLength.equals(payload.wireLength);
    }

    @Override
    public int hashCode() {
        return Objects.hash(Arrays.hashCode(content), mediaType, wireLength);
    }

    /** The size, the media type and whether the body was cut short, never the bytes. */
    @Override
    public String toString() {
        String size = truncated()
                ? content.length + " of " + wireLength.orElseThrow() + " bytes"
                : content.length + " bytes";
        return "Payload[" + size + (truncated() ? " (truncated)" : "") + ", " + mediaType + "]";
    }
}
