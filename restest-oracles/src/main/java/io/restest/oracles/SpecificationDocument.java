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
package io.restest.oracles;

import io.restest.core.json.JsonException;
import io.restest.core.json.JsonText;
import io.restest.core.json.JsonValue;
import io.restest.core.model.ApiModel;
import io.restest.core.model.Operation;
import io.restest.core.model.ResponseModel;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * The specification document an API model keeps, as text, and the JSON pointer (RFC 6901) to the
 * schema of one declared reply, written as a URI fragment:
 * {@code #/paths/~1pets/get/responses/200/content/application~1json/schema}.
 */
final class SpecificationDocument {

    /** The URI the document is registered under, so that its references resolve; never fetched. */
    static final String URI = "https://restest.invalid/specification";

    // With ASCII letters and digits, the characters segment() writes as they are. A + is escaped:
    // the checker decodes a segment that holds a % with URLDecoder, which reads a + as a space.
    private static final String WRITTEN_AS_IS = "-._~";

    // So that a cycle ends: a reply behind this many references or more is out of reach.
    private static final int MAX_REFERENCE_STEPS = 8;

    private final String text;
    private final JsonValue.JsonObject root;

    private SpecificationDocument(String text, JsonValue.JsonObject root) {
        this.text = text;
        this.root = root;
    }

    /** The document {@code api} keeps, or empty when it keeps none or it is not a JSON object. */
    static Optional<SpecificationDocument> of(ApiModel api) {
        Objects.requireNonNull(api, "api");
        return api.document().flatMap(text -> {
            try {
                return JsonText.read(text) instanceof JsonValue.JsonObject object
                        ? Optional.of(new SpecificationDocument(text, object))
                        : Optional.empty();
            } catch (JsonException notReadable) {
                return Optional.empty();
            }
        });
    }

    String text() {
        return text;
    }

    /** The {@code openapi} field of the document, such as {@code 3.0.3}. */
    Optional<String> openApiVersion() {
        return stringMember(root, "openapi");
    }

    /** Where the schema of a reply body is in the document, or why there is none to follow. */
    sealed interface Shape {

        /** The schema is at {@code trail}, a JSON pointer written as a URI fragment. */
        record At(String trail) implements Shape {
        }

        /** Why there is no schema to follow. */
        enum Missing implements Shape {
            /** The document declares the reply and its media type, and gives no schema. */
            NONE_GIVEN,
            /**
             * The document does not lead to the schema: a reference to another file or to
             * nothing, a chain of {@code MAX_REFERENCE_STEPS} references or more, a cycle included,
             * or a path, method, status or media type the model has and the document lacks.
             */
            OUT_OF_REACH
        }
    }

    /**
     * Where the schema of {@code contentType} under {@code response} of {@code operation} is. The
     * document's keys for the status and the media type are found whatever their case and
     * surrounding spaces, and the media type's whatever its parameters.
     */
    Shape pointerToSchema(Operation operation, ResponseModel response, String contentType) {
        String method = operation.method().name().toLowerCase(Locale.ROOT);
        Optional<JsonValue.JsonObject> responses = objectMember(root, "paths")
                .flatMap(paths -> objectMember(paths, operation.path()))
                .flatMap(path -> objectMember(path, method))
                .flatMap(operationObject -> objectMember(operationObject, "responses"));
        if (responses.isEmpty()) {
            return Shape.Missing.OUT_OF_REACH;
        }
        Optional<String> statusKey = keyMatching(responses.get(),
                candidate -> candidate.trim().equalsIgnoreCase(response.status()));
        if (statusKey.isEmpty()) {
            return Shape.Missing.OUT_OF_REACH;
        }
        Optional<JsonValue.JsonObject> declared = objectMember(responses.get(), statusKey.get());
        if (declared.isEmpty()) {
            return Shape.Missing.OUT_OF_REACH;
        }
        String trail = "#/paths/" + segment(operation.path()) + "/" + segment(method)
                + "/responses/" + segment(statusKey.get());
        Optional<Node> reply = followReferences(declared.get(), trail);
        if (reply.isEmpty()) {
            return Shape.Missing.OUT_OF_REACH;
        }
        Optional<JsonValue.JsonObject> content = objectMember(reply.get().value(), "content");
        if (content.isEmpty()) {
            return Shape.Missing.OUT_OF_REACH;
        }
        Optional<String> contentKey = keyMatching(content.get(),
                candidate -> withoutParameters(candidate).equalsIgnoreCase(contentType));
        if (contentKey.isEmpty()) {
            return Shape.Missing.OUT_OF_REACH;
        }
        boolean hasSchema = objectMember(content.get(), contentKey.get())
                .flatMap(declaredContent -> declaredContent.member("schema"))
                .isPresent();
        if (!hasSchema) {
            return Shape.Missing.NONE_GIVEN;
        }
        return new Shape.At(reply.get().trail() + "/content/" + segment(contentKey.get())
                + "/schema");
    }

    private record Node(String trail, JsonValue.JsonObject value) {
    }

    // Only references within the document: another file would have to be read.
    private Optional<Node> followReferences(JsonValue.JsonObject declared, String trail) {
        Node here = new Node(trail, declared);
        for (int hop = 0; hop < MAX_REFERENCE_STEPS; hop++) {
            Optional<String> reference = stringMember(here.value(), "$ref");
            if (reference.isEmpty()) {
                return Optional.of(here);
            }
            if (!reference.get().startsWith("#/")) {
                return Optional.empty();
            }
            Optional<Node> target = resolve(reference.get());
            if (target.isEmpty()) {
                return Optional.empty();
            }
            here = target.get();
        }
        return Optional.empty();
    }

    // A document may write a name as it is or percent-encoded, and a name may hold a %, so each
    // is tried as written, then with its %XX escapes undone. The trail returned is written afresh
    // with segment().
    private Optional<Node> resolve(String pointer) {
        Node here = new Node("#", root);
        for (String written : pointer.substring(2).split("/", -1)) {
            Optional<Node> next = child(here, undoPointerEscapes(written));
            if (next.isEmpty()) {
                Optional<String> decoded = withoutPercentEscapes(written);
                if (decoded.isPresent()) {
                    next = child(here, undoPointerEscapes(decoded.get()));
                }
            }
            if (next.isEmpty()) {
                return Optional.empty();
            }
            here = next.get();
        }
        return Optional.of(here);
    }

    private Optional<Node> child(Node parent, String name) {
        return objectMember(parent.value(), name)
                .map(value -> new Node(parent.trail() + "/" + segment(name), value));
    }

    // RFC 6901, section 4: ~1 is undone before ~0.
    private static String undoPointerEscapes(String written) {
        return written.replace("~1", "/").replace("~0", "~");
    }

    /**
     * {@code written} with its {@code %XX} escapes decoded as UTF-8, or empty when it has none, or
     * one that is incomplete or not hexadecimal. A {@code +} stays a plus.
     */
    static Optional<String> withoutPercentEscapes(String written) {
        if (written.indexOf('%') < 0) {
            return Optional.empty();
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(written.length());
        int at = 0;
        while (at < written.length()) {
            char c = written.charAt(at);
            if (c != '%') {
                bytes.writeBytes(String.valueOf(c).getBytes(StandardCharsets.UTF_8));
                at++;
                continue;
            }
            if (at + 2 >= written.length()) {
                return Optional.empty();
            }
            int high = Character.digit(written.charAt(at + 1), 16);
            int low = Character.digit(written.charAt(at + 2), 16);
            if (high < 0 || low < 0) {
                return Optional.empty();
            }
            bytes.write(high * 16 + low);
            at += 3;
        }
        return Optional.of(bytes.toString(StandardCharsets.UTF_8));
    }

    private static Optional<String> stringMember(JsonValue.JsonObject parent, String name) {
        return parent.member(name)
                .filter(JsonValue.JsonString.class::isInstance)
                .map(value -> ((JsonValue.JsonString) value).value());
    }

    private static Optional<JsonValue.JsonObject> objectMember(JsonValue.JsonObject parent,
            String name) {
        return parent.member(name)
                .filter(JsonValue.JsonObject.class::isInstance)
                .map(JsonValue.JsonObject.class::cast);
    }

    private static Optional<String> keyMatching(JsonValue.JsonObject parent,
            Predicate<String> matches) {
        return parent.members().keySet().stream().filter(matches).findFirst();
    }

    private static String withoutParameters(String mediaType) {
        int parameters = mediaType.indexOf(';');
        return (parameters < 0 ? mediaType : mediaType.substring(0, parameters)).trim();
    }

    // A segment of a JSON pointer (RFC 6901), percent-encoded for a URI fragment (RFC 3986).
    private static String segment(String name) {
        String pointer = name.replace("~", "~0").replace("/", "~1");
        StringBuilder escaped = new StringBuilder(pointer.length());
        for (byte b : pointer.getBytes(StandardCharsets.UTF_8)) {
            char c = (char) (b & 0xFF);
            if (Character.isLetterOrDigit(c) && c < 128 || WRITTEN_AS_IS.indexOf(c) >= 0) {
                escaped.append(c);
            } else {
                escaped.append('%').append(String.format("%02X", b & 0xFF));
            }
        }
        return escaped.toString();
    }
}
