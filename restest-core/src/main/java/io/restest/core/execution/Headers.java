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

import java.util.List;
import java.util.Objects;

/**
 * Finds the values of a header by its name, without regard to case, as RFC 9110 compares field
 * names, in the headers of a request or of a reply.
 */
final class Headers {

    private Headers() {
    }

    /** Every value under {@code name}, without regard to case, in the order of {@code headers}. */
    static List<String> valuesOf(List<Header> headers, String name) {
        Objects.requireNonNull(name, "name");
        return headers.stream()
                .filter(header -> header.name().equalsIgnoreCase(name))
                .map(Header::value)
                .toList();
    }
}
