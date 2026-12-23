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

import java.util.Locale;

/**
 * Where a value goes in a request. A parameter is identified by its name and its location,
 * {@link #PATH}, {@link #QUERY}, {@link #HEADER} or {@link #COOKIE}: {@code id} in the query and
 * {@code id} in the path are two parameters. {@link #BODY} is for a value in the body of an
 * operation, {@link Operation#requestBody()}, such as one a source of values is asked for; neither
 * a {@link Parameter} nor a {@link io.restest.core.execution.ParameterValue} takes it.
 */
public enum ParameterLocation {
    /** Inside the path itself, replacing a {@code {name}} template. */
    PATH,
    QUERY,
    HEADER,
    /** Inside the {@code Cookie} header. */
    COOKIE,
    /** The request body, which can hold any value. */
    BODY;

    /** The location as {@code in:} writes it, such as {@code query}. */
    public String written() {
        return name().toLowerCase(Locale.ROOT);
    }
}
