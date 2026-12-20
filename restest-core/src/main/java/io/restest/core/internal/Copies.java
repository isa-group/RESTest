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
package io.restest.core.internal;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Unmodifiable copies of a map and a set that keep the order of their source.
 *
 * <p>{@link Map#copyOf} and {@link Set#copyOf} iterate in an unspecified order, which the JDK
 * changes from one run of the JVM to the next. A seed must give the same requests, and the order of
 * the properties of a shape reaches them: values are generated, and members written, in that order.
 * {@link java.util.List#copyOf} keeps order and is used directly. This package is not exported.
 */
public final class Copies {

    private Copies() {
    }

    /**
     * An unmodifiable copy of {@code source} in its iteration order. A null source, key or value
     * throws a {@link NullPointerException} that names {@code what}.
     */
    public static <K, V> Map<K, V> orderedMap(Map<K, V> source, String what) {
        Objects.requireNonNull(source, what);
        LinkedHashMap<K, V> copy = new LinkedHashMap<>();
        source.forEach((key, value) -> {
            Objects.requireNonNull(key, () -> "a key of " + what);
            Objects.requireNonNull(value, () -> "the value of " + key + " in " + what);
            copy.put(key, value);
        });
        return Collections.unmodifiableMap(copy);
    }

    /**
     * An unmodifiable copy of {@code source} in its iteration order. A null source or element
     * throws a {@link NullPointerException} that names {@code what}.
     */
    public static <E> Set<E> orderedSet(Collection<E> source, String what) {
        Objects.requireNonNull(source, what);
        LinkedHashSet<E> copy = new LinkedHashSet<>();
        for (E element : source) {
            Objects.requireNonNull(element, () -> "an element of " + what);
            copy.add(element);
        }
        return Collections.unmodifiableSet(copy);
    }
}
