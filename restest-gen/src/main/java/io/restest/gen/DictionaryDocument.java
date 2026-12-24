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
import io.restest.core.json.JsonValue;
import io.restest.core.json.YamlText;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Reads a dictionary from the text of a YAML or JSON file, such as
 * {@code {version: 1, name: ids, keyedBy: operationAndParameter, values: {getPet: {id: [7]}}}}.
 *
 * <p>{@link #read} reads a dictionary a person gives, whose values are listed by operation and
 * place; {@link #readOwn} reads the fuzzing list RESTest carries, listed by kind of value. A text
 * that is not such a dictionary of this version is refused whole, with a message that says why, as
 * for an unknown member or a key written twice. An operation written with nothing under it holds no
 * entries, and a {@code description} with nothing after it is no description.
 */
final class DictionaryDocument {

    /** The version of the format this build reads. */
    static final long VERSION = 1;

    private static final List<String> MEMBERS =
            List.of("version", "name", "description", "keyedBy", "values");

    private static final String BY_OPERATION_AND_PARAMETER = "operationAndParameter";

    private static final String BY_KIND_OF_VALUE = "type";

    private DictionaryDocument() {
    }

    /**
     * The dictionary in the text of a file a person gives, listed by operation and place.
     *
     * @param describedAs where the text came from, which each refusal names
     * @throws JsonException if the text is not such a dictionary of this version, or is named like
     *     the fuzzing list
     */
    static ValueDictionary read(String text, String describedAs) {
        JsonValue.JsonObject document = document(text, describedAs);
        String name = text(document, "name", describedAs);
        String keyedBy = text(document, "keyedBy", describedAs);
        // Both said at once, so that a file wrong in both ways is fixed in one go.
        List<String> wrong = new ArrayList<>();
        if (!BY_OPERATION_AND_PARAMETER.equals(keyedBy)) {
            wrong.add("says its values are keyed by '" + keyedBy + "'; a dictionary puts each "
                    + "list under its operation and the place in its request (keyedBy: "
                    + BY_OPERATION_AND_PARAMETER + ")");
        }
        if (FuzzingList.NAME.equals(name)) {
            // A plan names a dictionary by its name, so a file with this name would be taken for
            // the fuzzing list RESTest carries.
            wrong.add("is called '" + name + "', which is the name of RESTest's own list of values "
                    + "to push with; give yours another name");
        }
        if (!wrong.isEmpty()) {
            throw new JsonException(describedAs + " " + String.join(", and ", wrong));
        }
        Map<String, Map<String, List<JsonValue>>> perOperation = new LinkedHashMap<>();
        values(document, describedAs).members().forEach((operation, paths) -> {
            Map<String, List<JsonValue>> named = new LinkedHashMap<>();
            asObject(orNothingWritten(paths),
                    "what is written under '" + operation + "'", describedAs)
                    .members()
                    .forEach((path, held) -> named.put(path, listOf(held,
                            "'" + path + "' in '" + operation + "'", describedAs)));
            perOperation.put(operation, named);
        });
        return new ValueDictionary(name, perOperation);
    }

    /**
     * The fuzzing list RESTest carries, listed by kind of value.
     *
     * @param describedAs what the text is, which each refusal names
     * @throws JsonException if the text is not a list by kind of this version
     */
    static ValuesByKind readOwn(String text, String describedAs) {
        JsonValue.JsonObject document = document(text, describedAs);
        String name = text(document, "name", describedAs);
        String keyedBy = text(document, "keyedBy", describedAs);
        if (!BY_KIND_OF_VALUE.equals(keyedBy)) {
            throw new JsonException(describedAs + " says its values are keyed by '" + keyedBy
                    + "', and RESTest's own list is keyed by " + BY_KIND_OF_VALUE);
        }
        Map<String, List<JsonValue>> values = new LinkedHashMap<>();
        values(document, describedAs).members().forEach((key, held) ->
                values.put(key, listOf(held, "'" + key + "'", describedAs)));
        return new ValuesByKind(name, values);
    }

    private static JsonValue.JsonObject document(String text, String describedAs) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(describedAs, "describedAs");
        JsonValue.JsonObject document = asObject(YamlText.read(text, describedAs), "a dictionary",
                describedAs);
        // The version first: a file of another version may hold members this one does not know, and
        // they are no misspelling.
        long version = wholeNumber(document, "version", describedAs);
        if (version != VERSION) {
            throw new JsonException(describedAs + " is a dictionary written in version " + version
                    + " of the format, and this version of RESTest reads version " + VERSION);
        }
        rejectAnythingUnrecognised(document, describedAs);
        // Checked and not kept: a description is for whoever reads the file. Null is no
        // description.
        document.member("description")
                .filter(written -> !(written instanceof JsonValue.JsonNull))
                .ifPresent(written -> asText(written, "description", describedAs));
        return document;
    }

    private static JsonValue.JsonObject values(JsonValue.JsonObject document, String describedAs) {
        return asObject(
                orNothingWritten(document.member("values").orElseThrow(() -> new JsonException(
                        describedAs + " is a dictionary with no 'values' in it"))),
                "the values of a dictionary", describedAs);
    }

    // Strict, since accepting unknown members later breaks no file and refusing them later would.
    private static void rejectAnythingUnrecognised(JsonValue.JsonObject document,
            String describedAs) {
        List<String> unrecognised = document.members().keySet().stream()
                .filter(member -> !MEMBERS.contains(member))
                .toList();
        if (!unrecognised.isEmpty()) {
            throw new JsonException(describedAs + " has " + unrecognised.size()
                    + " thing(s) in it this version does not recognise ("
                    + String.join(", ", unrecognised) + "), which is usually a misspelling. What "
                    + "belongs there is " + String.join(", ", MEMBERS));
        }
    }

    // YAML reads a key with nothing after it as null; where a set of entries belongs, that means
    // none.
    private static JsonValue orNothingWritten(JsonValue value) {
        return value instanceof JsonValue.JsonNull ? JsonValue.object(Map.of()) : value;
    }

    private static List<JsonValue> listOf(JsonValue value, String where, String describedAs) {
        if (value instanceof JsonValue.JsonArray array) {
            return array.elements();
        }
        if (value instanceof JsonValue.JsonNull) {
            // Refused rather than read as no values: here null may also be a value to send.
            throw new JsonException(describedAs + " has nothing under " + where + ", where a list "
                    + "of values belongs: write [] for no values, or [null] to send null");
        }
        throw new JsonException(describedAs + " holds something other than a list of values under "
                + where);
    }

    private static JsonValue.JsonObject asObject(JsonValue value, String what, String describedAs) {
        if (value instanceof JsonValue.JsonObject object) {
            return object;
        }
        throw new JsonException(describedAs + ": " + what + " is not an object");
    }

    private static String text(JsonValue.JsonObject document, String member, String describedAs) {
        return asText(document.member(member).orElseThrow(() -> new JsonException(
                describedAs + " is a dictionary with no '" + member + "' in it")), member,
                describedAs);
    }

    private static String asText(JsonValue value, String member, String describedAs) {
        if (value instanceof JsonValue.JsonString string) {
            return string.value();
        }
        throw new JsonException(describedAs + "'s '" + member + "' is not text");
    }

    private static long wholeNumber(JsonValue.JsonObject document, String member,
            String describedAs) {
        JsonValue value = document.member(member).orElseThrow(() -> new JsonException(
                describedAs + " is a dictionary with no '" + member + "' in it"));
        if (value instanceof JsonValue.JsonNumber number) {
            try {
                // Exact: a version of 1.9 is refused, not read as 1.
                return number.value().longValueExact();
            } catch (ArithmeticException notWhole) {
                throw new JsonException(describedAs + "'s '" + member + "' is " + number.value()
                        + ", and a version is a whole number");
            }
        }
        throw new JsonException(describedAs + "'s '" + member + "' is not a number");
    }
}
