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

import io.restest.core.internal.Copies;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * A JSON value: null, a boolean, a number, a string, an array or an object. It holds the values a
 * document states, such as a default, an enumeration or an example, and the values of the requests
 * RESTest sends.
 *
 * <p>No type of a JSON library appears in it: {@code restest-spec} converts what its parser gives
 * at its boundary. Every kind is immutable; an array and an object copy what they are given, and
 * refuse a null in it.
 */
public sealed interface JsonValue {

    JsonNull NULL = new JsonNull();

    JsonBoolean TRUE = new JsonBoolean(true);

    JsonBoolean FALSE = new JsonBoolean(false);

    /** The JSON {@code null}; any two instances are equal. */
    record JsonNull() implements JsonValue {
    }

    /** {@code true} or {@code false}. */
    record JsonBoolean(boolean value) implements JsonValue {
    }

    /**
     * A number, held as a {@link BigDecimal}: a {@code double} would round
     * {@code 9007199254740993}. It is stripped of trailing zeros, so that {@code 1}, {@code 1.0}
     * and {@code 1.00} are one {@code JsonNumber}.
     */
    record JsonNumber(BigDecimal value) implements JsonValue {
        public JsonNumber {
            Objects.requireNonNull(value, "value");
            value = value.stripTrailingZeros();
        }
    }

    /** A string. */
    record JsonString(String value) implements JsonValue {
        public JsonString {
            Objects.requireNonNull(value, "value");
        }
    }

    /** An array, in its declared order. */
    record JsonArray(List<JsonValue> elements) implements JsonValue {
        public JsonArray {
            Objects.requireNonNull(elements, "elements");
            elements = List.copyOf(elements);
        }
    }

    /**
     * An object, its members in the order given: a body is written in that order, and a seed must
     * give the same body.
     */
    record JsonObject(Map<String, JsonValue> members) implements JsonValue {
        public JsonObject {
            members = Copies.orderedMap(members, "members");
        }

        /** The member under {@code name}, if the object has one. */
        public Optional<JsonValue> member(String name) {
            return Optional.ofNullable(members.get(Objects.requireNonNull(name, "name")));
        }
    }

    static JsonBoolean of(boolean value) {
        return value ? TRUE : FALSE;
    }

    static JsonNumber of(long value) {
        return new JsonNumber(BigDecimal.valueOf(value));
    }

    static JsonNumber of(BigDecimal value) {
        return new JsonNumber(value);
    }

    static JsonString of(String value) {
        return new JsonString(value);
    }

    static JsonArray array(JsonValue... elements) {
        return new JsonArray(List.of(elements));
    }

    static JsonArray array(List<? extends JsonValue> elements) {
        return new JsonArray(List.copyOf(Objects.requireNonNull(elements, "elements")));
    }

    /** An object with the given members, in the order the map iterates. */
    static JsonObject object(Map<String, JsonValue> members) {
        return new JsonObject(members);
    }
}
