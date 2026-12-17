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
package io.restest.spec;

import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;

/**
 * Refuses, before {@code swagger-parser} reads it, a document that SnakeYAML cannot load or that
 * does not declare OpenAPI 2.0, 3.0 or 3.1.
 *
 * <p>{@code swagger-parser} reads a document that declares {@code 3.2.0} as OpenAPI 2.0: its
 * components are lost, the result says {@code 3.0.1}, and no message says that {@code 3.2.0} is not
 * supported.
 */
final class VersionGate {

    private static final Pattern SUPPORTED = Pattern.compile("2\\.0|3\\.[01](\\.\\d+)?([-+].*)?");

    // Raised from SnakeYAML's defaults, 3,145,728 code points and 50 levels: swagger-parser reads
    // larger and deeper JSON.
    private static final int CODE_POINT_LIMIT = 100_000_000;
    private static final int NESTING_DEPTH_LIMIT = 1_000;

    private VersionGate() {
    }

    static Optional<String> unsupportedReason(String content) {
        Object document;
        try {
            LoaderOptions options = new LoaderOptions();
            options.setCodePointLimit(CODE_POINT_LIMIT);
            options.setNestingDepthLimit(NESTING_DEPTH_LIMIT);
            document = new Yaml(options).load(content);
        } catch (RuntimeException e) {
            return Optional.of("the document is not valid YAML or JSON: " + firstLine(e.getMessage()));
        }
        if (!(document instanceof Map<?, ?> map)) {
            return Optional.of("the document is not a YAML/JSON object");
        }
        Object declared = map.containsKey("openapi") ? map.get("openapi") : map.get("swagger");
        if (declared == null) {
            return Optional.of("the document declares neither 'openapi' nor 'swagger'");
        }
        String version = String.valueOf(declared).trim();
        if (!SUPPORTED.matcher(version).matches()) {
            return Optional.of("the document declares version '" + version + "', which is out of "
                    + "scope (2.0, 3.0.x and 3.1.x are supported)");
        }
        return Optional.empty();
    }

    private static String firstLine(String message) {
        if (message == null) {
            return "malformed";
        }
        int newline = message.indexOf('\n');
        return newline < 0 ? message : message.substring(0, newline);
    }
}
