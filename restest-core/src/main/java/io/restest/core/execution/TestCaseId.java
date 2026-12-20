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
 * The identifier of a {@link TestCase}: a value it carries, so that the test case built, the one
 * sent and the one a store reads back are known as the same. A type of its own, so that it cannot
 * be passed where another identifier is expected.
 */
public record TestCaseId(String value) {

    public TestCaseId {
        Objects.requireNonNull(value, "value");
        if (value.isBlank()) {
            throw new IllegalArgumentException("a test case identifier cannot be blank");
        }
    }

    /**
     * A new random identifier, a UUID, so that two runs at once, in one process or in two, do not
     * hand out the same one.
     */
    public static TestCaseId generate() {
        return new TestCaseId(UUID.randomUUID().toString());
    }

    /** A specific identifier, for a test case read back from storage or built in a test. */
    public static TestCaseId of(String value) {
        return new TestCaseId(value);
    }

    @Override
    public String toString() {
        return value;
    }
}
