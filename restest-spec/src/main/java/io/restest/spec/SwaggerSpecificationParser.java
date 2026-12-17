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

import io.restest.core.model.ApiModel;
import io.restest.core.model.Operation;
import io.restest.core.model.SecurityRequirement;
import io.restest.core.model.SecurityScheme;
import io.restest.core.model.Server;
import io.restest.core.model.SpecificationIssue;
import io.restest.core.schema.CanonicalSchema;
import io.restest.core.schema.UnsupportedSchema;
import io.restest.core.settings.DocumentSettings;
import io.restest.core.spec.SpecificationParser;
import io.swagger.v3.core.util.Json;
import io.swagger.v3.core.util.Json31;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.SpecVersion;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.parser.OpenAPIV3Parser;
import io.swagger.v3.parser.core.extensions.SwaggerParserExtension;
import io.swagger.v3.parser.core.models.ParseOptions;
import io.swagger.v3.parser.core.models.SwaggerParseResult;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Reads an OpenAPI document, 2.0, 3.0 or 3.1, with {@code swagger-parser}.
 *
 * <p>An exception that {@code swagger-parser} throws while it reads the document reaches the caller
 * of {@link #parse}.
 */
public final class SwaggerSpecificationParser implements SpecificationParser {

    private final DocumentSettings settings;

    /** Reads with {@link DocumentSettings#defaults()}. */
    public SwaggerSpecificationParser() {
        this(DocumentSettings.defaults());
    }

    public SwaggerSpecificationParser(DocumentSettings settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    @Override
    public ApiModel parse(String location) {
        if (location == null || location.isBlank()) {
            return emptyModel(SpecificationIssue.document("location", "no location was given"));
        }

        Optional<String> content;
        try {
            content = read(location);
        } catch (DocumentTooLargeException tooLarge) {
            return emptyModel(SpecificationIssue.document("location",
                    "the description at '" + location + "' is larger than this run will read, "
                            + "which is document.mostBytesRead = " + settings.mostBytesRead()
                            + " bytes"));
        }
        if (content.isEmpty()) {
            return emptyModel(SpecificationIssue.document("location",
                    "nothing could be read from '" + location + "'"));
        }

        Optional<String> unsupported = VersionGate.unsupportedReason(content.get());
        if (unsupported.isPresent()) {
            return emptyModel(SpecificationIssue.document("info", unsupported.get()));
        }

        ParseOptions options = new ParseOptions();
        options.setResolve(false);
        SwaggerParseResult result = tryParserExtensions(content.get(), options);
        OpenAPI api = result.getOpenAPI();
        List<String> messages = result.getMessages();
        if (api == null) {
            String reason = messages == null || messages.isEmpty()
                    ? "the document could not be read" : String.join("; ", messages);
            return emptyModel(SpecificationIssue.document("info", reason));
        }

        try {
            return toApiModel(api, messages);
        } catch (RuntimeException e) {
            // No closer guard caught it, so it costs the document, but not the run.
            return emptyModel(SpecificationIssue.document("info",
                    "the document could not be fully converted: "
                            + (e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName())));
        }
    }

    private static ApiModel toApiModel(OpenAPI api, List<String> backendMessages) {
        Info info = api.getInfo();
        String title = info != null && info.getTitle() != null ? info.getTitle() : "";
        String version = info != null && info.getVersion() != null ? info.getVersion() : "";
        List<SpecificationIssue> documentIssues = new ArrayList<>();
        if (backendMessages != null) {
            backendMessages.forEach(message ->
                    documentIssues.add(SpecificationIssue.document("info", message)));
        }
        List<Server> servers =
                OperationConverter.convertServers(api.getServers(), "servers", documentIssues);

        Map<String, CanonicalSchema> schemas = new LinkedHashMap<>();
        if (api.getComponents() != null && api.getComponents().getSchemas() != null) {
            api.getComponents().getSchemas().forEach((name, schema) -> {
                CanonicalSchema converted;
                try {
                    converted = SchemaConverter.convert(schema, api.getComponents());
                } catch (IllegalArgumentException e) {
                    String reason = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                    converted = UnsupportedSchema.of("could not be represented: " + reason);
                    documentIssues.add(SpecificationIssue.document("components.schemas." + name,
                            "this schema could not be represented: " + reason));
                }
                schemas.put(name, converted);
            });
        }
        schemas.forEach((name, schema) -> {
            if (SchemaConverter.hasUnsupportedConstruct(schema, schemas)) {
                documentIssues.add(SpecificationIssue.document("components.schemas." + name,
                        "this schema includes a shape RESTest does not fully understand yet"));
            }
        });

        OperationConverter.Result operations = OperationConverter.convert(api, schemas);

        List<SpecificationIssue> issues = new ArrayList<>(documentIssues);
        issues.addAll(operations.issues());

        Map<String, SecurityScheme> securitySchemes =
                SecurityConverter.schemes(api.getComponents());
        Optional<SecurityRequirement> security = SecurityConverter.requirement(api.getSecurity());
        issues.addAll(undeclaredSchemeIssues(security, operations.operations(), securitySchemes));

        Optional<String> document = writeAsJson(api, issues);

        return new ApiModel(title, version, servers, operations.operations(), schemas, issues,
                document, securitySchemes, security);
    }

    private static List<SpecificationIssue> undeclaredSchemeIssues(
            Optional<SecurityRequirement> security, List<Operation> operations,
            Map<String, SecurityScheme> declared) {
        List<SpecificationIssue> issues = new ArrayList<>();
        security.ifPresent(root -> undeclaredSchemes(root, declared).forEach(name ->
                issues.add(SpecificationIssue.document("security", "the document asks for the "
                        + "security scheme '" + name + "', which it does not declare"))));
        for (Operation operation : operations) {
            String location = "paths." + operation.path() + "."
                    + operation.method().name().toLowerCase(java.util.Locale.ROOT) + ".security";
            operation.security().ifPresent(own -> undeclaredSchemes(own, declared).forEach(name ->
                    issues.add(SpecificationIssue.document(location, operation.id().value()
                            + " asks for the security scheme '" + name
                            + "', which the document does not declare"))));
        }
        return issues;
    }

    private static List<String> undeclaredSchemes(SecurityRequirement requirement,
            Map<String, SecurityScheme> declared) {
        return requirement.schemesNamed().stream()
                .filter(name -> !declared.containsKey(name))
                .toList();
    }

    private static Optional<String> writeAsJson(OpenAPI api, List<SpecificationIssue> issues) {
        String written;
        try {
            written = api.getSpecVersion() == SpecVersion.V31
                    ? Json31.pretty(api)
                    : Json.pretty(api);
        } catch (RuntimeException e) {
            written = null;
        }
        if (written == null || written.isBlank()) {
            issues.add(SpecificationIssue.document("info", "this document could not be written back "
                    + "out as JSON, so replies cannot be checked against the shapes it declares"));
            return Optional.empty();
        }
        return Optional.of(written);
    }

    private static ApiModel emptyModel(SpecificationIssue issue) {
        return new ApiModel("", "", List.of(), List.of(), Map.of(), List.of(issue),
                Optional.empty());
    }

    private Optional<String> read(String location) throws DocumentTooLargeException {
        try {
            Path path = Path.of(location);
            if (Files.isReadable(path) && !Files.isDirectory(path)) {
                try (InputStream stream = Files.newInputStream(path)) {
                    return Optional.of(decode(readBounded(stream)));
                }
            }
        } catch (DocumentTooLargeException tooLarge) {
            throw tooLarge;
        } catch (InvalidPathException | IOException ignored) {
            // Not readable as a file. It may still be on the classpath, or be a URL.
        }
        try (InputStream stream = SwaggerSpecificationParser.class.getClassLoader()
                .getResourceAsStream(location)) {
            if (stream != null) {
                return Optional.of(decode(readBounded(stream)));
            }
        } catch (DocumentTooLargeException tooLarge) {
            throw tooLarge;
        } catch (IOException ignored) {
            // Not readable from the classpath. It may still be a URL.
        }
        if (location.startsWith("http://") || location.startsWith("https://")) {
            try {
                URLConnection connection = URI.create(location).toURL().openConnection();
                int timeoutMillis = (int) Math.min(Integer.MAX_VALUE,
                        settings.fetchTimeout().toMillis());
                connection.setConnectTimeout(timeoutMillis);
                connection.setReadTimeout(timeoutMillis);
                try (InputStream stream = connection.getInputStream()) {
                    return Optional.of(decode(readBounded(stream)));
                }
            } catch (DocumentTooLargeException tooLarge) {
                throw tooLarge;
            } catch (IOException | IllegalArgumentException ignored) {
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    private byte[] readBounded(InputStream stream) throws IOException {
        // One byte past the limit tells a larger document from one that ends at the limit.
        byte[] read = stream.readNBytes(settings.mostBytesRead() + 1);
        if (read.length > settings.mostBytesRead()) {
            throw new DocumentTooLargeException();
        }
        return read;
    }

    private static final class DocumentTooLargeException extends IOException {

        @java.io.Serial
        private static final long serialVersionUID = 1L;
    }

    // Replaces bytes that are not UTF-8. A decoder that refused them would throw an IOException,
    // which read takes for a location with nothing at it.
    private static String decode(byte[] bytes) {
        return new String(bytes, StandardCharsets.UTF_8);
    }

    // Does what io.swagger.parser.OpenAPIParser does. That class is not used: several jars share
    // its package, which the Eclipse compiler refuses (ADR-0007).
    private static SwaggerParseResult tryParserExtensions(String content, ParseOptions options) {
        SwaggerParseResult result = null;
        for (SwaggerParserExtension parser : OpenAPIV3Parser.getExtensions()) {
            result = parser.readContents(content, null, options);
            if (result != null && result.getOpenAPI() != null) {
                return result;
            }
        }
        return result;
    }

}
