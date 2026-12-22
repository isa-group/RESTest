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

import io.restest.core.gen.GeneratedValue;
import io.restest.core.gen.ValueProvider;
import io.restest.core.gen.ValueRequest;
import io.restest.core.json.JsonValue;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.random.RandomGenerator;

/**
 * Offers a value a dictionary holds for a place, drawn at random, and declines when it holds none.
 * A value no request could carry in that place is left out, such as one with a line break for a
 * header.
 */
public final class DictionaryValueProvider implements ValueProvider {

    private final Dictionary dictionary;
    private final RandomGenerator random;

    public DictionaryValueProvider(Dictionary dictionary, RandomGenerator random) {
        this.dictionary = Objects.requireNonNull(dictionary, "dictionary");
        this.random = Objects.requireNonNull(random, "random");
    }

    @Override
    public Optional<GeneratedValue> offer(ValueRequest request) {
        Objects.requireNonNull(request, "request");
        List<JsonValue> usable = dictionary.valuesFor(request).stream()
                .filter(value -> RequestBuilder.canBeSentFrom(value, request.location()))
                .toList();
        if (usable.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(GeneratedValue.generatedBy(
                usable.get(random.nextInt(usable.size())), name()));
    }

    /** What this dictionary is called, which is what a report prints beside the value. */
    @Override
    public String name() {
        return dictionary.name();
    }
}
