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
package io.restest.core.model;

import java.util.Objects;

/**
 * The identifier of an operation, unique within an {@link ApiModel}: the document's
 * {@code operationId}, or one {@link #synthesised} from the method and the path when it gives none.
 * When an operation would take a name another one already has, the parser gives it a name of
 * RESTest's own. One document gives the same identifiers in every run.
 */
public record OperationId(String value) {

    public OperationId {
        Objects.requireNonNull(value, "value");
        if (value.isBlank()) {
            throw new IllegalArgumentException("an operation identifier cannot be blank");
        }
    }

    public static OperationId of(String value) {
        return new OperationId(value);
    }

    /** The identifier made of the method and the path: {@code GET /pets/{petId}}. */
    public static OperationId synthesised(HttpMethod method, String path) {
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(path, "path");
        return new OperationId(method.name() + " " + path);
    }

    @Override
    public String toString() {
        return value;
    }
}
