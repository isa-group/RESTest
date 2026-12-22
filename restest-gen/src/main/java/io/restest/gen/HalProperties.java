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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Takes {@code _links} and {@code _embedded}, the two properties HAL reserves, out of a request
 * body.
 *
 * <p>{@link RandomTestCaseGenerator} does it to the bodies it builds, while the setting
 * {@code generation.omitHalProperties} is on, as it is by default.
 */
final class HalProperties {

    /** The two names HAL keeps for what a server writes into its replies. */
    static final Set<String> RESERVED = Set.of("_links", "_embedded");

    private HalProperties() {
    }

    /**
     * The value without any member {@code _links} or {@code _embedded}, at any depth of objects and
     * lists.
     *
     * @return the same value when it holds neither, or a copy without them
     */
    static JsonValue withoutTheServersOwn(JsonValue value) {
        return switch (value) {
            case JsonValue.JsonObject thing -> {
                Map<String, JsonValue> kept = new LinkedHashMap<>();
                boolean changed = false;
                for (Map.Entry<String, JsonValue> member : thing.members().entrySet()) {
                    if (RESERVED.contains(member.getKey())) {
                        changed = true;
                        continue;
                    }
                    JsonValue inside = withoutTheServersOwn(member.getValue());
                    changed |= inside != member.getValue();
                    kept.put(member.getKey(), inside);
                }
                yield changed ? new JsonValue.JsonObject(kept) : thing;
            }
            case JsonValue.JsonArray list -> {
                List<JsonValue> kept = new ArrayList<>();
                boolean changed = false;
                for (JsonValue element : list.elements()) {
                    JsonValue inside = withoutTheServersOwn(element);
                    changed |= inside != element;
                    kept.add(inside);
                }
                yield changed ? new JsonValue.JsonArray(kept) : list;
            }
            default -> value;
        };
    }
}
