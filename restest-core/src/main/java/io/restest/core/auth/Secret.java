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
package io.restest.core.auth;

import java.util.Objects;

/**
 * An API key and the mask written in its place in everything a run writes. Only this package reads
 * the key; printed, it shows the mask.
 */
final class Secret {

    private final String value;
    private final String mask;

    Secret(String value, String mask) {
        this.value = Objects.requireNonNull(value, "value");
        this.mask = Objects.requireNonNull(mask, "mask");
        if (value.isEmpty()) {
            throw new IllegalArgumentException("a secret has a value");
        }
        if (mask.isEmpty()) {
            throw new IllegalArgumentException("a secret has a text written in its place");
        }
    }

    String value() {
        return value;
    }

    String mask() {
        return mask;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Secret secret && value.equals(secret.value)
                && mask.equals(secret.mask);
    }

    @Override
    public int hashCode() {
        return Objects.hash(value, mask);
    }

    /** The mask, never the key. */
    @Override
    public String toString() {
        return mask;
    }
}
