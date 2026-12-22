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

import io.restest.core.gen.ValueRequest;
import io.restest.core.json.JsonValue;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * A dictionary a person gives for one API: lists of values under an operation and a place of its
 * request.
 *
 * <p>A place is a parameter by name, the whole body as {@code body}, or a piece of either by the
 * way down to it, such as {@code body.owner.email}. {@link DictionaryDocument} reads one from a
 * file.
 */
public final class ValueDictionary implements Dictionary {

    private final String name;
    private final Map<String, Map<String, List<JsonValue>>> perOperation;

    ValueDictionary(String name, Map<String, Map<String, List<JsonValue>>> perOperation) {
        this.name = Objects.requireNonNull(name, "name");
        // Ordered maps, not Map.copyOf, whose order is unspecified: messages about a file list its
        // operations in the order the file wrote them.
        Map<String, Map<String, List<JsonValue>>> byOperation = new LinkedHashMap<>();
        perOperation.forEach((operation, parameters) ->
                byOperation.put(operation, java.util.Collections.unmodifiableMap(
                        new LinkedHashMap<>(parameters))));
        this.perOperation = java.util.Collections.unmodifiableMap(byOperation);
    }

    @Override
    public List<JsonValue> valuesFor(ValueRequest request) {
        Objects.requireNonNull(request, "request");
        // By the whole way down: body.owner.email and email are different entries.
        return perOperation
                .getOrDefault(request.operation().value(), Map.of())
                .getOrDefault(request.path(), List.of());
    }

    @Override
    public String name() {
        return name;
    }

    /**
     * The entries for each operation it names, the operations in the order the file first names
     * them.
     */
    public Map<String, Map<String, List<JsonValue>>> entriesByOperation() {
        return perOperation;
    }

    /**
     * The same dictionary with the operations of {@code renaming} under their new names. Where an
     * operation's old and new names both give a value for one place, the one under the new name is
     * kept.
     *
     * @return this dictionary when {@code renaming} is empty
     */
    ValueDictionary withOperationsRenamed(Map<String, String> renaming) {
        if (renaming.isEmpty()) {
            return this;
        }
        Map<String, Map<String, List<JsonValue>>> renamed = new LinkedHashMap<>();
        // Operations first, in the order of the file, which messages about it follow.
        perOperation.keySet().forEach(operation -> renamed.computeIfAbsent(
                renaming.getOrDefault(operation, operation), ignored -> new LinkedHashMap<>()));
        // Two passes, so that the value under the identifier, the name the run prints, wins
        // whichever spelling the file wrote first.
        perOperation.forEach((operation, entries) -> {
            if (!renaming.containsKey(operation)) {
                renamed.get(operation).putAll(entries);
            }
        });
        perOperation.forEach((operation, entries) -> {
            if (renaming.containsKey(operation)) {
                entries.forEach(renamed.get(renaming.get(operation))::putIfAbsent);
            }
        });
        return new ValueDictionary(name, renamed);
    }

    /**
     * Whether no place of any operation has a value, as in a file with every entry commented out.
     */
    public boolean holdsNoValues() {
        return perOperation.values().stream()
                .allMatch(places -> places.values().stream().allMatch(List::isEmpty));
    }

    @Override
    public String toString() {
        return "dictionary '" + name + "' keyed by operation and place";
    }
}
