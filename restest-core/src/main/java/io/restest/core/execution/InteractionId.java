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
package io.restest.core.execution;

import java.util.Objects;
import java.util.UUID;

/**
 * The identifier of an {@link Interaction}, under which a store keeps it and by which later records
 * name it, such as a {@link ValueOrigin.Derived}.
 */
public record InteractionId(String value) {

    public InteractionId {
        Objects.requireNonNull(value, "value");
        if (value.isBlank()) {
            throw new IllegalArgumentException("an interaction identifier cannot be blank");
        }
    }

    /** A new random identifier, a UUID, so that two runs at once do not hand out the same one. */
    public static InteractionId generate() {
        return new InteractionId(UUID.randomUUID().toString());
    }

    /** A specific identifier, for an interaction read back from storage or built in a test. */
    public static InteractionId of(String value) {
        return new InteractionId(value);
    }

    @Override
    public String toString() {
        return value;
    }
}
