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

import io.restest.core.json.JsonValue;
import io.restest.core.model.ApiModel;
import io.restest.core.schema.AnySchema;
import io.restest.core.schema.ArraySchema;
import io.restest.core.schema.BooleanSchema;
import io.restest.core.schema.CanonicalSchema;
import io.restest.core.schema.ChoiceSchema;
import io.restest.core.schema.NothingSchema;
import io.restest.core.schema.NullSchema;
import io.restest.core.schema.NumberKind;
import io.restest.core.schema.NumberSchema;
import io.restest.core.schema.ObjectSchema;
import io.restest.core.schema.SchemaMetadata;
import io.restest.core.schema.SchemaReference;
import io.restest.core.schema.StringSchema;
import io.restest.core.schema.UnsupportedSchema;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Questions about a value and a shape that several classes of this package ask: whether the value
 * fits the shape, which shape a reference names, whether a property is read-only, and the value
 * with one piece replaced or removed.
 *
 * <p>Segments lead to a piece of a value: a property name, a {@code String}, is a segment into an
 * object, and a position, an {@code Integer}, one into a list.
 */
final class Shapes {

    private Shapes() {
    }

    /**
     * The shape a reference names, following at most {@code mostHops} references in a row.
     *
     * @return the first shape that is no reference, or the last reference reached when it names
     *     nothing or the hops run out
     */
    static CanonicalSchema resolved(ApiModel model, CanonicalSchema schema, int mostHops) {
        CanonicalSchema here = schema;
        for (int hops = 0; hops < mostHops && here instanceof SchemaReference reference; hops++) {
            CanonicalSchema named = model.resolve(reference).orElse(null);
            if (named == null) {
                return here;
            }
            here = named;
        }
        return here;
    }

    /**
     * Whether a value is of the kind the shape declares, and on its closed list of values where it
     * states one. Nothing else is checked: not lengths, limits or patterns, nor what an object or a
     * list holds.
     *
     * @param mostDepth the most choices and references followed one inside another; deeper answers
     *     false
     */
    static boolean couldSatisfy(ApiModel model, JsonValue value, CanonicalSchema wanted,
            int mostDepth) {
        return couldSatisfy(model, value, wanted, 0, mostDepth, true);
    }

    /**
     * Whether a value is of the kind the shape declares, as {@link #couldSatisfy} asks, whether or
     * not it is on a closed list: a word missing from a list of words is still a word.
     */
    static boolean ofTheKind(ApiModel model, JsonValue value, CanonicalSchema wanted,
            int mostDepth) {
        return couldSatisfy(model, value, wanted, 0, mostDepth, false);
    }

    private static boolean couldSatisfy(ApiModel model, JsonValue value, CanonicalSchema wanted,
            int depth, int mostDepth, boolean onTheList) {
        // Counted: choices and references may lead back to themselves, and the walk would not end.
        if (depth > mostDepth) {
            return false;
        }
        List<JsonValue> allowed = wanted.metadata().enumeration();
        if (onTheList && !allowed.isEmpty() && !allowed.contains(value)) {
            return false;
        }
        return switch (wanted) {
            case StringSchema ignored -> value instanceof JsonValue.JsonString;
            case NumberSchema number -> value instanceof JsonValue.JsonNumber written
                    && (number.kind() != NumberKind.INTEGER
                            || written.value().stripTrailingZeros().scale() <= 0);
            case BooleanSchema ignored -> value instanceof JsonValue.JsonBoolean;
            case ArraySchema ignored -> value instanceof JsonValue.JsonArray;
            case ObjectSchema ignored -> value instanceof JsonValue.JsonObject;
            case NullSchema ignored -> value instanceof JsonValue.JsonNull;
            case AnySchema ignored -> true;
            case ChoiceSchema choice -> choice.alternatives().stream()
                    .anyMatch(alternative -> couldSatisfy(model, value, alternative, depth + 1,
                            mostDepth, onTheList));
            case SchemaReference reference -> model.resolve(reference)
                    .map(named -> couldSatisfy(model, value, named, depth + 1, mostDepth,
                            onTheList))
                    .orElse(false);
            // Nothing satisfies a shape that accepts nothing, and a shape nobody could read is not
            // one to guess at.
            case NothingSchema ignored -> false;
            case UnsupportedSchema ignored -> false;
        };
    }

    /**
     * Whether the property is read-only where it is used, or in the shape its reference names after
     * at most {@code mostHops} references. In OpenAPI, {@code readOnly} marks a property sent only
     * in replies.
     */
    static boolean onlyEverReturned(ApiModel model, CanonicalSchema property, int mostHops) {
        return property.metadata().access() == SchemaMetadata.Access.READ_ONLY
                || resolved(model, property, mostHops).metadata().access()
                        == SchemaMetadata.Access.READ_ONLY;
    }

    /**
     * The value with the one at the end of these segments replaced.
     *
     * <p>A missing property is added. A segment that does not fit, such as a position in an object,
     * leaves the value as it is. A position outside its list throws
     * {@link IndexOutOfBoundsException}, and a segment past a missing property throws
     * {@link NullPointerException}.
     */
    static JsonValue replaced(JsonValue in, List<Object> segments, JsonValue with) {
        return replaced(in, segments, 0, with);
    }

    private static JsonValue replaced(JsonValue in, List<Object> segments, int at, JsonValue with) {
        if (at == segments.size()) {
            return with;
        }
        if (segments.get(at) instanceof String name && in instanceof JsonValue.JsonObject thing) {
            Map<String, JsonValue> members = new LinkedHashMap<>(thing.members());
            members.put(name, replaced(members.get(name), segments, at + 1, with));
            return new JsonValue.JsonObject(members);
        }
        if (segments.get(at) instanceof Integer index && in instanceof JsonValue.JsonArray list) {
            List<JsonValue> elements = new ArrayList<>(list.elements());
            elements.set(index, replaced(elements.get(index), segments, at + 1, with));
            return new JsonValue.JsonArray(elements);
        }
        return in;
    }

    /**
     * The value without the property at the end of these segments. It is as it was when a segment
     * finds nothing, or when the last segment is no property name; a negative position throws
     * {@link IndexOutOfBoundsException}.
     */
    static JsonValue removed(JsonValue in, List<Object> segments) {
        if (segments.isEmpty()) {
            return in;
        }
        return removed(in, segments, 0);
    }

    private static JsonValue removed(JsonValue in, List<Object> segments, int at) {
        boolean last = at == segments.size() - 1;
        if (segments.get(at) instanceof String name && in instanceof JsonValue.JsonObject thing) {
            if (!thing.members().containsKey(name)) {
                return in;
            }
            Map<String, JsonValue> members = new LinkedHashMap<>(thing.members());
            if (last) {
                members.remove(name);
            } else {
                members.put(name, removed(members.get(name), segments, at + 1));
            }
            return new JsonValue.JsonObject(members);
        }
        if (!last && segments.get(at) instanceof Integer index
                && in instanceof JsonValue.JsonArray list && index < list.elements().size()) {
            List<JsonValue> elements = new ArrayList<>(list.elements());
            elements.set(index, removed(elements.get(index), segments, at + 1));
            return new JsonValue.JsonArray(elements);
        }
        return in;
    }
}
