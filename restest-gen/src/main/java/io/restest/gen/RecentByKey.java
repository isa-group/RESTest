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
 * The latest values kept under each of a bounded number of keys.
 *
 * <p>A value kept again under its key, judged by what the function given to the constructor takes
 * out of it, is kept once, as the latest; past the most under one key, the oldest goes. When as
 * many keys are kept as may be, a new one makes room by letting go of the key kept longest ago
 * rather than being turned away: an API's first replies are no better guide to what will be asked
 * for than its last ones.
 *
 * <p>The list under a key is replaced whole rather than added to, so a reader gets one complete
 * list and never waits for the thread that writes.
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

    /**
     * A memory that keeps nothing when {@code mostKeys} is zero or less.
     *
     * @param mostKeys how many keys are kept at most
     * @param mostUnderOneKey how many values are kept under one key at most
     * @param comparedBy what of a value decides whether it is already kept under its key
     */
    RecentByKey(int mostKeys, int mostUnderOneKey, Function<? super V, ?> comparedBy) {
        this.mostKeys = mostKeys;
        this.mostUnderOneKey = mostUnderOneKey;
        this.comparedBy = Objects.requireNonNull(comparedBy, "comparedBy");
    }

    /**
     * Keeps a value under a key, as the latest. Called from one thread only, which is what lets
     * the cap on keys be read and then acted on without a lock.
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
