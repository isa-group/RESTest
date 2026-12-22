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

import io.restest.core.execution.ValueOrigin;
import io.restest.core.gen.GeneratedValue;
import io.restest.core.gen.ValueProvider;
import io.restest.core.gen.ValueRequest;
import io.restest.core.json.JsonValue;
import io.restest.core.schema.SchemaMetadata;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.random.RandomGenerator;

/**
 * Offers a value the specification states for a place: one of its closed list of accepted values,
 * drawn at random, or its default. A value no request could carry in that place is left out, and
 * the source declines where neither is stated. Samples come from {@link ExampleValueProvider}.
 */
public final class DeclaredValueProvider implements ValueProvider {

    private final RandomGenerator random;
    private final boolean readsTheList;
    private final boolean readsTheDefault;

    /** A source that offers the closed list first, then the default. */
    public DeclaredValueProvider(RandomGenerator random) {
        this(random, true, true);
    }

    private DeclaredValueProvider(RandomGenerator random, boolean readsTheList,
            boolean readsTheDefault) {
        this.random = Objects.requireNonNull(random, "random");
        this.readsTheList = readsTheList;
        this.readsTheDefault = readsTheDefault;
    }

    /**
     * A source that offers only the closed list of accepted values: the source {@code enum} of a
     * plan. {@link RandomValueProvider} uses one that reads both for the values inside what it
     * builds.
     */
    public static DeclaredValueProvider onlyTheAcceptedList(RandomGenerator random) {
        return new DeclaredValueProvider(random, true, false);
    }

    /**
     * A source that offers only the default: the source {@code default} of a plan.
     *
     * @param random unused, since a default is one value; taken so that every source is built the
     *     same way
     */
    public static DeclaredValueProvider onlyTheStatedDefault(RandomGenerator random) {
        return new DeclaredValueProvider(random, false, true);
    }


    @Override
    public Optional<GeneratedValue> offer(ValueRequest request) {
        Objects.requireNonNull(request, "request");
        SchemaMetadata metadata = request.schema().metadata();
        if (readsTheList) {
            List<JsonValue> allowed = sendable(metadata.enumeration(), request);
            if (!allowed.isEmpty()) {
                return Optional.of(GeneratedValue.declared(
                        allowed.get(random.nextInt(allowed.size())),
                        ValueOrigin.Declared.Statement.ENUMERATION));
            }
        }
        if (!readsTheDefault) {
            return Optional.empty();
        }
        return metadata.defaultValue()
                .filter(value -> RequestBuilder.canBeSentFrom(value, request.location()))
                .map(value -> GeneratedValue.declared(value,
                        ValueOrigin.Declared.Statement.DEFAULT));
    }

    // A list may hold a value no request can carry in this place, such as an empty word for the
    // path; the others stay usable.
    private static List<JsonValue> sendable(List<JsonValue> values, ValueRequest request) {
        return values.stream()
                .filter(value -> RequestBuilder.canBeSentFrom(value, request.location()))
                .toList();
    }

    /**
     * The name of the source in a plan, {@code enum} or {@code default}, for one that reads only
     * one statement, and {@code declared} for one that reads both.
     */
    @Override
    public String name() {
        if (readsTheList && readsTheDefault) {
            return "declared";
        }
        return readsTheList
                ? Campaign.Builtin.ENUM.inAPlan()
                : Campaign.Builtin.DEFAULT.inAPlan();
    }
}
