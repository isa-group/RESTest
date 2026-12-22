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

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;

/**
 * The latest values under each of at most {@code mostKeys} keys, at most {@code mostUnderOneKey}
 * under each.
 *
 * <p>A value equal by {@code comparedBy} to one already under its key replaces it as the latest.
 * A new key beyond {@code mostKeys} evicts the key kept least recently, rather than being refused.
 * The list under a key is replaced whole, so a reader on another thread gets one complete list.
 *
 * @param <V> what is kept
 */
final class RecentByKey<V> {

    private final int mostKeys;
    private final int mostUnderOneKey;
    private final Function<? super V, ?> comparedBy;
    private final ConcurrentMap<String, List<V>> byKey = new ConcurrentHashMap<>();
    // The order the keys were last kept in, which only the thread that writes touches. Asking for
    // a key does not count: asking happens on the thread that builds requests, which never writes.
    private final Set<String> oldestFirst = new LinkedHashSet<>();

    /** Keeps nothing when {@code mostKeys} is zero or less. */
    RecentByKey(int mostKeys, int mostUnderOneKey, Function<? super V, ?> comparedBy) {
        this.mostKeys = mostKeys;
        this.mostUnderOneKey = mostUnderOneKey;
        this.comparedBy = Objects.requireNonNull(comparedBy, "comparedBy");
    }

    /**
     * Keeps a value under a key, as the latest. Must be called from one thread only: the cap on
     * keys is read and then acted on without a lock.
     */
    void keep(String key, V value) {
        if (!makeRoomFor(key)) {
            return;
        }
        byKey.compute(key, (ignored, kept) -> {
            List<V> latest = new ArrayList<>(kept == null ? List.of() : kept);
            latest.removeIf(seen -> comparedBy.apply(seen).equals(comparedBy.apply(value)));
            latest.add(value);
            while (latest.size() > mostUnderOneKey) {
                latest.remove(0);
            }
            return List.copyOf(latest);
        });
    }

    /** The values under this key, the latest last. */
    List<V> under(String key) {
        return byKey.getOrDefault(key, List.of());
    }

    /** How many keys are held. */
    int size() {
        return byKey.size();
    }

    // False only when no key may be kept at all.
    private boolean makeRoomFor(String key) {
        if (mostKeys <= 0) {
            return false;
        }
        // As many times as it takes, so that a key the order holds and the memory does not - which
        // an error halfway through keeping one would leave behind - cannot let the memory grow past
        // its limit for the rest of the run.
        Iterator<String> eldest = oldestFirst.iterator();
        while (!byKey.containsKey(key) && byKey.size() >= mostKeys && eldest.hasNext()) {
            byKey.remove(eldest.next());
            eldest.remove();
        }
        oldestFirst.remove(key);
        oldestFirst.add(key);
        return true;
    }
}
