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
package io.restest.core.gen;

import java.util.Optional;

/**
 * A source of values: asked about one part of a request, such as a parameter, the body or a piece
 * of either, it offers a value or declines. A source that knows nothing of that part declines, and
 * that is no failure. It is asked while a request is being built, so a slow answer delays that
 * request.
 */
@FunctionalInterface
public interface ValueProvider {

    /** A value and where it came from, or empty to decline. */
    Optional<GeneratedValue> offer(ValueRequest request);

    /**
     * The name of this source, which a report can print beside a value it gives; the simple name of
     * its class unless overridden.
     */
    default String name() {
        return getClass().getSimpleName();
    }
}
