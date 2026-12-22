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
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Asks its sources in order and offers the first value any of them offers; it declines when none
 * does. A source that throws a {@code RuntimeException} counts as one that declines.
 */
public final class ValueProviderChain implements ValueProvider {

    private final List<ValueProvider> providers;

    private ValueProviderChain(List<ValueProvider> providers) {
        this.providers = List.copyOf(providers);
    }

    /** A chain that asks these sources in this order. */
    public static ValueProviderChain of(ValueProvider... providers) {
        return new ValueProviderChain(List.of(providers));
    }

    /** A chain that asks these sources in this order. */
    public static ValueProviderChain of(List<ValueProvider> providers) {
        return new ValueProviderChain(Objects.requireNonNull(providers, "providers"));
    }

    @Override
    public Optional<GeneratedValue> offer(ValueRequest request) {
        Objects.requireNonNull(request, "request");
        for (ValueProvider provider : providers) {
            Optional<GeneratedValue> offered = ask(provider, request);
            if (offered.isPresent()) {
                return offered;
            }
        }
        return Optional.empty();
    }

    // One broken source must not end the run: the next one is asked.
    private static Optional<GeneratedValue> ask(ValueProvider provider, ValueRequest request) {
        try {
            return provider.offer(request);
        } catch (RuntimeException broken) {
            return Optional.empty();
        }
    }

    /** The sources this chain asks, in the order it asks them. */
    public List<ValueProvider> providers() {
        return providers;
    }

    @Override
    public String name() {
        return providers.stream().map(ValueProvider::name).reduce((a, b) -> a + " then " + b)
                .orElse("nothing");
    }
}
