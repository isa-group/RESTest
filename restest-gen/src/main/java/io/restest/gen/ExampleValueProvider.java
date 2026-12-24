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
import io.restest.core.model.ParameterLocation;
import io.restest.core.schema.NothingSchema;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.random.RandomGenerator;

/**
 * Offers a sample value the specification gives for a place, drawn at random: the samples of the
 * parameter, or those of its schema when none of the parameter can be used.
 *
 * <p>It offers nothing for a schema with a closed list of values, or one that accepts nothing, and
 * leaves out a sample no request could carry in its place, such as an empty one for the path. Other
 * samples are offered even where the rest of the schema would refuse them.
 */
public final class ExampleValueProvider implements ValueProvider {

    private final RandomGenerator random;

    public ExampleValueProvider(RandomGenerator random) {
        this.random = Objects.requireNonNull(random, "random");
    }

    @Override
    public Optional<GeneratedValue> offer(ValueRequest request) {
        Objects.requireNonNull(request, "request");
        if (request.schema().metadata().isEnumerated()
                || request.schema() instanceof NothingSchema) {
            return Optional.empty();
        }
        // Falls back on the schema when no sample of the parameter can be used, not only when it
        // has none.
        List<JsonValue> usable = usable(request.examples(), request.location());
        if (usable.isEmpty()) {
            usable = usable(request.schema().metadata().examples(), request.location());
        }
        if (usable.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(GeneratedValue.declared(usable.get(random.nextInt(usable.size())),
                ValueOrigin.Declared.Statement.EXAMPLE));
    }

    // For a value nested in one that goes in the path, this is stricter than needed: a property
    // whose value is empty still writes its name.
    private static List<JsonValue> usable(List<JsonValue> examples, ParameterLocation location) {
        return examples.stream()
                .filter(example -> RequestBuilder.canBeSentFrom(example, location))
                .toList();
    }

    @Override
    public String name() {
        return "example";
    }
}
