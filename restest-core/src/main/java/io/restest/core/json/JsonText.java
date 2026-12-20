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
package io.restest.core.json;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.StreamReadConstraints;
import java.io.IOException;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Writes a {@link JsonValue} as JSON text, and reads JSON text back, with jackson-core.
 *
 * <p>{@link #read} sets no limit on the length of a string or a number, so that a body the store
 * keeps whole reads back, and neither does {@link #checkOneValue}; {@link #readFromAnApi} reads a
 * reply under limits of depth and of length. A number keeps its exact value, and is written in
 * plain notation: {@code 200}, not {@code 2E+2}.
 */
public final class JsonText {

    // Lifts the limits of Jackson on the length of a string and of a number, by default 20,000,000
    // and 1,000 characters: the store keeps bodies and values whole.
    private static final JsonFactory FACTORY = JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder()
                    .maxStringLength(Integer.MAX_VALUE)
                    .maxNumberLength(Integer.MAX_VALUE)
                    .maxNestingDepth(10_000)
                    .build())
            .build();

    // Far below the depth, some thousands of levels, at which the recursive reading overflows the
    // stack of a thread.
    private static final int AS_DEEP_AS_A_REPLY_MAY_BE = 100;

    /**
     * The most characters of a number in a reply {@link #readFromAnApi} reads. Public, to hold a
     * number that an API writes as a string to the same limit.
     */
    public static final int LONGEST_NUMBER_IN_A_REPLY = 1_000;

    private static final int LONGEST_TEXT_IN_A_REPLY = 1_024 * 1_024;

    private static final JsonFactory FROM_AN_API = JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder()
                    .maxStringLength(LONGEST_TEXT_IN_A_REPLY)
                    .maxNumberLength(LONGEST_NUMBER_IN_A_REPLY)
                    .maxNestingDepth(AS_DEEP_AS_A_REPLY_MAY_BE)
                    .build())
            .build();

    private JsonText() {
    }

    /** The value as compact JSON text, on one line. */
    public static String write(JsonValue value) {
        Objects.requireNonNull(value, "value");
        StringWriter text = new StringWriter();
        try (JsonGenerator out = FACTORY.createGenerator(text)) {
            out.enable(JsonGenerator.Feature.WRITE_BIGDECIMAL_AS_PLAIN);
            writeValue(out, value);
        } catch (IOException e) {
            throw new JsonException("This value could not be written as JSON", e);
        }
        return text.toString();
    }

    /**
     * The one JSON value the text holds, with no limit on the length of a string or a number. Text
     * after the value is refused, such as an error page written after a reply: one value followed
     * by more is not JSON. A value nested some thousands of levels deep overflows the stack before
     * the limit of 10,000 levels refuses it.
     *
     * @throws JsonException if the text is not one JSON value, or carries anything after it
     */
    public static JsonValue read(String text) {
        Objects.requireNonNull(text, "text");
        return read(text, FACTORY);
    }

    private static JsonValue read(String text, JsonFactory factory) {
        try (JsonParser in = factory.createParser(text)) {
            if (in.nextToken() == null) {
                throw new JsonException("Empty text where a JSON value was expected");
            }
            JsonValue value = readValue(in);
            if (in.nextToken() != null) {
                throw new JsonException("A JSON value ended and the text carried on, at character "
                        + in.currentLocation().getCharOffset());
            }
            return value;
        } catch (IOException e) {
            throw new JsonException(
                    "Stored JSON could not be read back: " + e.getMessage(), e);
        }
    }

    /**
     * As {@link #read}, for a reply of the API under test: a value nested more than 100 levels
     * deep, a number of more than {@link #LONGEST_NUMBER_IN_A_REPLY} characters and a string of
     * more than 1,048,576 are refused.
     *
     * @throws JsonException if the text is not one JSON value, carries anything after it, or passes
     *     a limit
     */
    public static JsonValue readFromAnApi(String text) {
        Objects.requireNonNull(text, "text");
        return read(text, FROM_AN_API);
    }

    /**
     * Checks, without building it, that the text holds one JSON value and nothing after it.
     *
     * @throws JsonException if it does not
     */
    public static void checkOneValue(String text) {
        Objects.requireNonNull(text, "text");
        try (JsonParser in = FACTORY.createParser(text)) {
            if (in.nextToken() == null) {
                throw new JsonException("Empty text where a JSON value was expected");
            }
            // Walks to the end of this value without keeping any of it: past a whole object or
            // array, and nowhere at all for a plain number or word.
            in.skipChildren();
            if (in.nextToken() != null) {
                throw new JsonException("A JSON value ended and the text carried on, at character "
                        + in.currentLocation().getCharOffset());
            }
        } catch (IOException e) {
            throw new JsonException(
                    "Stored JSON could not be read back: " + e.getMessage(), e);
        }
    }

    private static void writeValue(JsonGenerator out, JsonValue value) throws IOException {
        switch (value) {
            case JsonValue.JsonNull ignored -> out.writeNull();
            case JsonValue.JsonBoolean bool -> out.writeBoolean(bool.value());
            case JsonValue.JsonNumber number -> out.writeNumber(number.value());
            case JsonValue.JsonString string -> out.writeString(string.value());
            case JsonValue.JsonArray array -> {
                out.writeStartArray();
                for (JsonValue element : array.elements()) {
                    writeValue(out, element);
                }
                out.writeEndArray();
            }
            case JsonValue.JsonObject object -> {
                out.writeStartObject();
                for (Map.Entry<String, JsonValue> member : object.members().entrySet()) {
                    out.writeFieldName(member.getKey());
                    writeValue(out, member.getValue());
                }
                out.writeEndObject();
            }
        }
    }

    private static JsonValue readValue(JsonParser in) throws IOException {
        JsonToken token = in.currentToken();
        return switch (token) {
            case VALUE_NULL -> JsonValue.NULL;
            case VALUE_TRUE -> JsonValue.TRUE;
            case VALUE_FALSE -> JsonValue.FALSE;
            case VALUE_NUMBER_INT, VALUE_NUMBER_FLOAT ->
                    JsonValue.of(new BigDecimal(in.getText()));
            case VALUE_STRING -> JsonValue.of(in.getText());
            case START_ARRAY -> readArray(in);
            case START_OBJECT -> readObject(in);
            case null, default -> throw new JsonException(
                    "A JSON value cannot start with " + token);
        };
    }

    private static JsonValue readArray(JsonParser in) throws IOException {
        List<JsonValue> elements = new ArrayList<>();
        while (in.nextToken() != JsonToken.END_ARRAY) {
            elements.add(readValue(in));
        }
        return JsonValue.array(elements);
    }

    private static JsonValue readObject(JsonParser in) throws IOException {
        Map<String, JsonValue> members = new LinkedHashMap<>();
        while (in.nextToken() != JsonToken.END_OBJECT) {
            String name = in.currentName();
            in.nextToken();
            members.put(name, readValue(in));
        }
        return JsonValue.object(members);
    }
}
