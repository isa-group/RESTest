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

import io.restest.core.internal.Copies;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A server the document declares: its URL as written, templates included, such as
 * {@code https://{region}.example.com/v2}, and what the document says of each variable.
 */
public record Server(String url, Map<String, ServerVariable> variables,
        Optional<String> description) {

    public Server {
        Objects.requireNonNull(url, "url");
        Objects.requireNonNull(description, "description");
        variables = Copies.orderedMap(variables, "variables");
        if (url.isBlank()) {
            throw new IllegalArgumentException("a server has a URL");
        }
    }

    /** A server at the given base URL, with no variables. */
    public static Server at(String url) {
        return new Server(url, Map.of(), Optional.empty());
    }

    private static final Pattern TEMPLATE_VARIABLE = Pattern.compile("\\{([^{}/]+)}");

    /**
     * The URL with each variable the document declares replaced by its default. Any other variable
     * stays as written, braces included, and {@link #isResolved()} is then false.
     */
    public String resolvedUrl() {
        // One pass: replacing one variable after another would fill the braces that a default
        // brings in.
        Matcher variable = TEMPLATE_VARIABLE.matcher(url);
        StringBuilder resolved = new StringBuilder();
        while (variable.find()) {
            ServerVariable declared = variables.get(variable.group(1));
            variable.appendReplacement(resolved, Matcher.quoteReplacement(
                    declared == null ? variable.group() : declared.defaultValue()));
        }
        variable.appendTail(resolved);
        return resolved.toString();
    }

    /** Whether {@link #resolvedUrl()} holds no brace. */
    public boolean isResolved() {
        String resolved = resolvedUrl();
        return resolved.indexOf('{') < 0 && resolved.indexOf('}') < 0;
    }
}
