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
package io.restest.core.spec;

import io.restest.core.model.ApiModel;

/**
 * Reads an OpenAPI document into an {@link ApiModel}. A document that cannot be read gives a model
 * with no operations and an issue that says why, and an operation that cannot be read is left out
 * with an issue. Some failures escape as a {@link RuntimeException}, such as one thrown by the
 * library that reads the document.
 */
public interface SpecificationParser {

    /**
     * Reads the document at {@code location}: a file, a resource on the class path, or an
     * {@code http} or {@code https} address.
     */
    ApiModel parse(String location);
}
