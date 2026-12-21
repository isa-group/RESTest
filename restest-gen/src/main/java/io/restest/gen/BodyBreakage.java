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
package io.restest.gen;

import io.restest.core.json.JsonException;
import io.restest.core.json.JsonText;
import io.restest.core.json.JsonValue;
import io.restest.core.model.ApiModel;
import io.restest.core.model.Operation;
import io.restest.core.model.ParameterLocation;
import io.restest.core.model.RequestBodyModel;
import io.restest.core.schema.CanonicalSchema;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The ways a change to an accepted request may break its JSON body as a whole: a body of another
 * kind than the one declared, text that is not JSON, and a media type the operation does not
 * take. Each list keeps its order, which the change draws from.
 */
final class BodyBreakage {

    private static final String PLAINLY_NOT_JSON = "this is not JSON";

    private static final String TRAILING_WORD = "bla";

    // Text, a structured kind the API may try to read, and the fields of a form: three ways for an
    // API to be told it has been handed something it did not ask for.
    private static final List<String> OTHER_MEDIA_TYPES = List.of("text/plain", "application/xml",
            "application/x-www-form-urlencoded");

    private BodyBreakage() {
    }

    /**
     * Bodies of other kinds than the one declared, which the declared shape does not accept: the
     * accepted body inside a list, where it is not one - the mix-up between one thing and several -
     * or the first of its items, where it is; and a word, a number or {@code true}. Never
     * {@code null}, which an API reads as no body at all.
     *
     * @param value the body accepted
     * @param declared its shape as declared, which may be a name for one declared elsewhere
     * @param model the API, which says what such a name points at
     * @param hops how many names for shapes are followed at most
     */
    static List<JsonValue> rootsItIsNot(JsonValue value, CanonicalSchema declared, ApiModel model,
            int hops) {
        List<JsonValue> candidates = new ArrayList<>();
        if (value instanceof JsonValue.JsonArray list) {
            candidates.add(list.elements().isEmpty()
                    ? JsonValue.object(Map.of()) : list.elements().get(0));
        } else {
            candidates.add(JsonValue.array(List.of(value)));
        }
        candidates.addAll(List.of(JsonValue.of(WrongValues.NEITHER_A_NUMBER_NOR_A_YES_OR_NO),
                JsonValue.of(1), JsonValue.TRUE));
        List<JsonValue> others = new ArrayList<>();
        for (JsonValue candidate : candidates) {
            if (!sameKind(candidate, value) && !others.contains(candidate)
                    && !Shapes.couldSatisfy(model, candidate, declared, hops)) {
                others.add(candidate);
            }
        }
        return others;
    }

    private static boolean sameKind(JsonValue one, JsonValue other) {
        return one.getClass() == other.getClass();
    }

    /**
     * The ways of sending the accepted body as text that is not JSON: cut off halfway, which is how
     * a body arrives when whatever sent it stopped early; plain words; the body with a word after
     * it; with a line break written raw inside its first piece of text, where JSON wants it
     * escaped; with the colon after its first property's name left out; and with a comma after its
     * last item. Each is a different mistake a reader of JSON stops at. A way whose result still
     * reads as JSON - half of {@code 12} is {@code 1} - is not one, and nor is one the body has
     * nothing for: a number has no text to break a line in.
     */
    static List<NotJson> notJson(JsonValue value) {
        List<NotJson> ways = new ArrayList<>();
        String whole = JsonText.write(value);
        int length = whole.codePointCount(0, whole.length());
        if (length >= 2) {
            String half = whole.substring(0, whole.offsetByCodePoints(0, length / 2));
            if (!isJson(half)) {
                ways.add(new NotJson(half, "sent the body cut off after " + characters(
                        length / 2) + " of its " + length + ", which is not JSON"));
            }
        }
        ways.add(new NotJson(PLAINLY_NOT_JSON, "sent the words '" + PLAINLY_NOT_JSON
                + "' as the body, which is not JSON"));
        notJsonEither(ways, whole + TRAILING_WORD, "sent the body followed by the word '"
                + TRAILING_WORD + "', which is not JSON");
        // Written out without spaces, the first quotation mark in the text opens its first word.
        int quote = whole.indexOf('"');
        if (quote >= 0) {
            notJsonEither(ways, whole.substring(0, quote + 1) + "\n" + whole.substring(quote + 1),
                    "sent the body with a line break written raw inside its first piece of text, "
                            + "which is not JSON");
        }
        if (value instanceof JsonValue.JsonObject object && !object.members().isEmpty()) {
            notJsonEither(ways, withoutTheFirstColon(object), "sent the body with the colon after "
                    + "its first property's name left out, which is not JSON");
        }
        boolean hasItems = value instanceof JsonValue.JsonObject object
                        && !object.members().isEmpty()
                || value instanceof JsonValue.JsonArray list && !list.elements().isEmpty();
        if (hasItems) {
            notJsonEither(ways, whole.substring(0, whole.length() - 1) + ","
                            + whole.substring(whole.length() - 1),
                    "sent the body with a comma after its last item, which is not JSON");
        }
        return ways;
    }

    private static void notJsonEither(List<NotJson> ways, String text, String description) {
        if (!isJson(text)) {
            ways.add(new NotJson(text, description));
        }
    }

    private static String withoutTheFirstColon(JsonValue.JsonObject object) {
        StringBuilder written = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, JsonValue> member : object.members().entrySet()) {
            if (!first) {
                written.append(',');
            }
            written.append(JsonText.write(JsonValue.of(member.getKey())))
                    .append(first ? " " : ":")
                    .append(JsonText.write(member.getValue()));
            first = false;
        }
        return written.append('}').toString();
    }

    private static boolean isJson(String text) {
        try {
            JsonText.checkOneValue(text);
            return true;
        } catch (JsonException notJson) {
            return false;
        }
    }

    // The same wording as Mutations.characters, which this class cannot call.
    private static String characters(int howMany) {
        return howMany + (howMany == 1 ? " character" : " characters");
    }

    /**
     * The media types this body could be sent under that the operation does not take: not one it
     * offers, and not one a range it offers covers. None at all where the document declares a
     * {@code Content-Type} of its own: the request would then carry two answers to what its body
     * is, the one chosen for that header and the one changed, and which of them reaches the API
     * would be the client's to decide rather than the change's.
     */
    static List<String> otherMediaTypes(Operation operation) {
        boolean declaresItsOwn = operation.parameters(ParameterLocation.HEADER).stream()
                .anyMatch(header -> header.name().equalsIgnoreCase("Content-Type"));
        if (declaresItsOwn || operation.requestBody().isEmpty()) {
            return List.of();
        }
        RequestBodyModel body = operation.requestBody().orElseThrow();
        return OTHER_MEDIA_TYPES.stream()
                .filter(candidate -> body.contentFor(candidate).isEmpty())
                .toList();
    }

    /**
     * One way of sending a body as text that is not JSON.
     *
     * @param text what is sent instead of the body written out
     * @param description the change in words
     */
    record NotJson(String text, String description) {
    }
}
