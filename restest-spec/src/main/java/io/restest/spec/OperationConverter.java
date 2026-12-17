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

import io.restest.core.json.JsonValue;
import io.restest.core.model.BodyContent;
import io.restest.core.model.HeaderModel;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.Parameter;
import io.restest.core.model.ParameterLocation;
import io.restest.core.model.ParameterStyle;
import io.restest.core.model.RequestBodyModel;
import io.restest.core.model.ResponseModel;
import io.restest.core.model.Server;
import io.restest.core.model.ServerVariable;
import io.restest.core.model.SpecificationIssue;
import io.restest.core.schema.CanonicalSchema;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.examples.Example;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.parameters.RequestBody;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Reads the paths of a document into {@link Operation}s. An operation that cannot be built is
 * skipped, and a {@link SpecificationIssue} says why.
 */
final class OperationConverter {

    private final Components components;
    private final Map<String, CanonicalSchema> schemas;
    private final List<Operation> operations = new ArrayList<>();
    private final Set<OperationId> takenIds = new HashSet<>();
    private final List<SpecificationIssue> issues = new ArrayList<>();

    private OperationConverter(Components components, Map<String, CanonicalSchema> schemas) {
        this.components = components;
        this.schemas = schemas;
    }

    // What a path declares for all its operations; parameters may be null.
    private record PathLevel(String path,
            List<io.swagger.v3.oas.models.parameters.Parameter> parameters, List<Server> servers) {
    }

    private record IssueSubject(OperationId id, String location) {
    }

    /**
     * Reads the operations under the paths of a document.
     *
     * @param schemas the named schemas of the document, already converted. A reference to a name
     *     missing here counts as a shape RESTest does not understand
     */
    static Result convert(OpenAPI api, Map<String, CanonicalSchema> schemas) {
        OperationConverter converter = new OperationConverter(api.getComponents(), schemas);
        if (api.getPaths() != null) {
            api.getPaths().forEach(converter::convertPathItem);
        }
        return new Result(converter.operations, converter.issues);
    }

    /**
     * Drops a server with a blank URL or none, or with a variable that has no default or a default
     * outside its enum. Each drop adds an issue to {@code issues}, at {@code location[position]}.
     */
    static List<Server> convertServers(List<io.swagger.v3.oas.models.servers.Server> servers,
            String location, List<SpecificationIssue> issues) {
        if (servers == null) {
            return List.of();
        }
        List<Server> converted = new ArrayList<>();
        for (int position = 0; position < servers.size(); position++) {
            io.swagger.v3.oas.models.servers.Server server = servers.get(position);
            String where = location + "[" + position + "]";
            if (server == null || server.getUrl() == null || server.getUrl().isBlank()) {
                issues.add(SpecificationIssue.document(where,
                        "this server entry names no address, so nothing can be sent to it"));
                continue;
            }
            Optional<String> withoutDefault = server.getVariables() == null ? Optional.empty()
                    : server.getVariables().entrySet().stream()
                            .filter(entry -> entry.getValue() == null
                                    || entry.getValue().getDefault() == null)
                            .map(Map.Entry::getKey)
                            .findFirst();
            if (withoutDefault.isPresent()) {
                // Without a default, ServerVariable throws NullPointerException, not caught below.
                issues.add(SpecificationIssue.document(where, "this server could not be used: its "
                        + "variable '" + withoutDefault.get() + "' has no default value, so the "
                        + "address cannot be written out"));
                continue;
            }
            try {
                Map<String, ServerVariable> variables = new LinkedHashMap<>();
                if (server.getVariables() != null) {
                    server.getVariables().forEach((name, variable) -> variables.put(name,
                            new ServerVariable(variable.getDefault(),
                                    variable.getEnum() == null
                                            ? List.of() : List.copyOf(variable.getEnum()),
                                    Optional.ofNullable(variable.getDescription()))));
                }
                converted.add(new Server(server.getUrl(), variables,
                        Optional.ofNullable(server.getDescription())));
            } catch (IllegalArgumentException e) {
                // Nothing wider: the issue would blame the document for a fault of RESTest.
                issues.add(SpecificationIssue.document(where,
                        "this server could not be used: " + message(e)));
            }
        }
        return converted;
    }

    private void convertPathItem(String path, PathItem pathItem) {
        if (pathItem == null) {
            return;
        }
        if (pathItem.get$ref() != null) {
            issues.add(SpecificationIssue.document("paths." + path,
                    "a path item that is itself a reference to another document is not supported yet"));
            return;
        }
        PathLevel level = new PathLevel(path, pathItem.getParameters(),
                convertServers(pathItem.getServers(), "paths." + path + ".servers", issues));
        pathItem.readOperationsMap().forEach((method, swaggerOperation) ->
                convertOperation(level, method, swaggerOperation));
    }

    private void convertOperation(PathLevel level, PathItem.HttpMethod method,
            io.swagger.v3.oas.models.Operation swaggerOperation) {
        String path = level.path();
        String location = "paths." + path + "." + method.name().toLowerCase(Locale.ROOT);
        Optional<HttpMethod> httpMethod = HttpMethod.named(method.name());
        if (httpMethod.isEmpty()) {
            issues.add(SpecificationIssue.skipped(location,
                    OperationId.of(method.name() + " " + path),
                    "an HTTP method RESTest does not recognise: '" + method.name() + "'"));
            return;
        }
        OperationId preferredId = operationIdOf(swaggerOperation, httpMethod.get(), path);
        OperationId id = claimName(preferredId, httpMethod.get(), path);
        IssueSubject subject = new IssueSubject(id, location);
        try {
            Operation operation = dropUnboundPathParameters(
                    buildOperation(httpMethod.get(), level, subject, swaggerOperation), subject);
            operations.add(operation);
            if (!id.equals(preferredId)) {
                issues.add(SpecificationIssue.renamed(location, id, "another operation is "
                        + "already called '" + preferredId + "'; renamed '" + id
                        + "' to stay unique"));
            }
            if (hasUnsupportedConstruct(operation)) {
                reportDegraded(subject, "this operation's data includes a shape RESTest does not "
                        + "fully understand yet");
            }
        } catch (IllegalArgumentException cannotBeRepresented) {
            issues.add(SpecificationIssue.skipped(location, id,
                    "the operation could not be represented: " + message(cannotBeRepresented)));
        } catch (RuntimeException wentWrongUnexpectedly) {
            // Uncaught, it would cost the document every operation.
            issues.add(SpecificationIssue.skipped(location, id,
                    "RESTest failed to read this operation, which is a fault of the tool "
                            + "rather than of the document: " + message(wentWrongUnexpectedly)));
        }
    }

    private void reportDegraded(IssueSubject subject, String message) {
        issues.add(SpecificationIssue.degraded(subject.location(), subject.id(), message));
    }

    private Operation buildOperation(HttpMethod method, PathLevel level, IssueSubject subject,
            io.swagger.v3.oas.models.Operation swaggerOperation) {
        List<Parameter> parameters = mergeParameters(level.parameters(),
                swaggerOperation.getParameters()).stream()
                .flatMap(resolved -> convertParameter(resolved, subject).stream())
                .toList();
        List<Server> operationServers = convertServers(swaggerOperation.getServers(),
                subject.location() + ".servers", issues);
        List<Server> servers = operationServers.isEmpty() ? level.servers() : operationServers;
        Optional<RequestBodyModel> requestBody =
                convertRequestBody(swaggerOperation.getRequestBody(), subject);
        List<ResponseModel> responses = convertResponses(swaggerOperation.getResponses(), subject);
        List<String> tags = swaggerOperation.getTags() == null
                ? List.of() : List.copyOf(swaggerOperation.getTags());
        Optional<String> summary = Optional.ofNullable(swaggerOperation.getSummary());
        Optional<String> description = Optional.ofNullable(swaggerOperation.getDescription());
        boolean deprecated = Boolean.TRUE.equals(swaggerOperation.getDeprecated());
        return new Operation(subject.id(), method, level.path(), servers, parameters, requestBody,
                responses, tags, summary, description, deprecated,
                SecurityConverter.requirement(swaggerOperation.getSecurity()));
    }

    // Runs once the operation is built, since building it refuses a parameter declared twice.
    private Operation dropUnboundPathParameters(Operation operation, IssueSubject subject) {
        operation.parameters().stream()
                .filter(parameter -> !operation.carries(parameter))
                .forEach(parameter -> issues.add(SpecificationIssue.leftOut(subject.location(),
                        subject.id(), "the path parameter '" + parameter.name() + "' has no '"
                                + Operation.placeOf(parameter.name()) + "' in the path '"
                                + operation.path() + "', so no request can carry it; it is left "
                                + "out")));
        return operation.withParameters(
                operation.parameters().stream().filter(operation::carries).toList());
    }

    // A parameter that the operation declares twice stays twice, for Operation to refuse.
    private List<io.swagger.v3.oas.models.parameters.Parameter> mergeParameters(
            List<io.swagger.v3.oas.models.parameters.Parameter> pathParameters,
            List<io.swagger.v3.oas.models.parameters.Parameter> operationParameters) {
        List<io.swagger.v3.oas.models.parameters.Parameter> ownResolved =
                (operationParameters == null ? List.<io.swagger.v3.oas.models.parameters.Parameter>of()
                        : operationParameters).stream()
                        .map(this::resolveParameter)
                        .toList();

        Set<String> overriddenByOperation = new HashSet<>();
        ownResolved.forEach(parameter -> {
            if (parameter != null) {
                overriddenByOperation.add(parameterKey(parameter));
            }
        });

        List<io.swagger.v3.oas.models.parameters.Parameter> merged = new ArrayList<>();
        if (pathParameters != null) {
            for (io.swagger.v3.oas.models.parameters.Parameter raw : pathParameters) {
                io.swagger.v3.oas.models.parameters.Parameter resolved = resolveParameter(raw);
                if (resolved != null && overriddenByOperation.contains(parameterKey(resolved))) {
                    continue;
                }
                merged.add(resolved);
            }
        }
        merged.addAll(ownResolved);
        return merged;
    }

    private static String parameterKey(io.swagger.v3.oas.models.parameters.Parameter parameter) {
        return parameter.getIn() + " " + parameter.getName();
    }

    private io.swagger.v3.oas.models.parameters.Parameter resolveParameter(
            io.swagger.v3.oas.models.parameters.Parameter parameter) {
        Map<String, io.swagger.v3.oas.models.parameters.Parameter> pool =
                components == null ? null : components.getParameters();
        return resolveChain(parameter, io.swagger.v3.oas.models.parameters.Parameter::get$ref,
                pool);
    }

    private Optional<Parameter> convertParameter(
            io.swagger.v3.oas.models.parameters.Parameter parameter, IssueSubject subject) {
        if (parameter == null) {
            reportDegraded(subject,
                    "a parameter reference does not resolve to anything the document declares");
            return Optional.empty();
        }
        if (parameter.getName() == null || parameter.getName().isBlank()) {
            reportDegraded(subject, "a parameter declares no name to send it under");
            return Optional.empty();
        }
        ParameterLocation parameterLocation = parameterLocation(parameter.getIn());
        boolean required = Boolean.TRUE.equals(parameter.getRequired());
        Optional<String> description = Optional.ofNullable(parameter.getDescription());
        List<JsonValue> examples = examplesOf(parameter);
        if (parameter.getContent() != null && !parameter.getContent().isEmpty()) {
            Map.Entry<String, io.swagger.v3.oas.models.media.MediaType> entry =
                    parameter.getContent().entrySet().iterator().next();
            CanonicalSchema schema = SchemaConverter.convert(entry.getValue().getSchema(),
                    components);
            return Optional.of(new Parameter(parameter.getName(), parameterLocation, required, schema,
                    ParameterStyle.defaultFor(parameterLocation), false, Optional.of(entry.getKey()),
                    description, examples));
        }
        CanonicalSchema schema = SchemaConverter.convert(parameter.getSchema(), components);
        ParameterStyle style = parameterStyle(parameter.getStyle(), parameterLocation);
        boolean explode = parameter.getExplode() != null
                ? parameter.getExplode() : style.explodesByDefault();
        return Optional.of(new Parameter(parameter.getName(), parameterLocation, required, schema,
                style, explode, Optional.empty(), description, examples));
    }

    private List<JsonValue> examplesOf(io.swagger.v3.oas.models.parameters.Parameter parameter) {
        return convertExamples(parameter.getExample(), parameter.getExamples());
    }

    // An example that is null, unreadable or only an externalValue is dropped with no issue.
    private List<JsonValue> convertExamples(Object single, Map<String, Example> named) {
        List<JsonValue> stated = new ArrayList<>();
        if (single != null) {
            SchemaConverter.toJsonValue(single).ifPresent(stated::add);
        }
        if (named != null) {
            Map<String, Example> pool = components == null ? null : components.getExamples();
            for (Example example : named.values()) {
                Example resolved = resolveChain(example, Example::get$ref, pool);
                if (resolved == null || resolved.getValue() == null) {
                    continue;
                }
                SchemaConverter.toJsonValue(resolved.getValue()).ifPresent(stated::add);
            }
        }
        return List.copyOf(new LinkedHashSet<>(stated));
    }

    // The default is for query. The body and formData parameters of a Swagger 2.0 path can arrive
    // here too, and then become query parameters.
    private static ParameterLocation parameterLocation(String in) {
        return switch (in) {
            case "path" -> ParameterLocation.PATH;
            case "header" -> ParameterLocation.HEADER;
            case "cookie" -> ParameterLocation.COOKIE;
            case null, default -> ParameterLocation.QUERY;
        };
    }

    private static ParameterStyle parameterStyle(
            io.swagger.v3.oas.models.parameters.Parameter.StyleEnum style,
            ParameterLocation location) {
        if (style == null) {
            return ParameterStyle.defaultFor(location);
        }
        return switch (style) {
            case MATRIX -> ParameterStyle.MATRIX;
            case LABEL -> ParameterStyle.LABEL;
            case FORM -> ParameterStyle.FORM;
            case SIMPLE -> ParameterStyle.SIMPLE;
            case SPACEDELIMITED -> ParameterStyle.SPACE_DELIMITED;
            case PIPEDELIMITED -> ParameterStyle.PIPE_DELIMITED;
            case DEEPOBJECT -> ParameterStyle.DEEP_OBJECT;
        };
    }

    private Optional<RequestBodyModel> convertRequestBody(RequestBody requestBody,
            IssueSubject subject) {
        if (requestBody == null) {
            return Optional.empty();
        }
        boolean wasReference = requestBody.get$ref() != null;
        RequestBody resolved = resolveRequestBody(requestBody);
        if (resolved == null) {
            if (wasReference) {
                reportDegraded(subject, "a request body reference does not resolve to anything the "
                        + "document declares");
            }
            return Optional.empty();
        }
        boolean required = Boolean.TRUE.equals(resolved.getRequired());
        return Optional.of(new RequestBodyModel(required,
                convertBodyContent(resolved.getContent()),
                Optional.ofNullable(resolved.getDescription())));
    }

    private RequestBody resolveRequestBody(RequestBody requestBody) {
        Map<String, RequestBody> pool = components == null ? null : components.getRequestBodies();
        return resolveChain(requestBody, RequestBody::get$ref, pool);
    }

    private List<ResponseModel> convertResponses(ApiResponses responses, IssueSubject subject) {
        if (responses == null) {
            return List.of();
        }
        List<ResponseModel> converted = new ArrayList<>();
        responses.forEach((status, response) -> {
            // ApiModel.readInPart recognises an unread response by this location.
            IssueSubject responseSubject = new IssueSubject(subject.id(),
                    subject.location() + ".responses." + status);
            boolean wasReference = response != null && response.get$ref() != null;
            ApiResponse resolved = resolveResponse(response);
            if (resolved == null) {
                if (wasReference) {
                    reportDegraded(responseSubject, "the response '" + status
                            + "' is a reference that does "
                            + "not resolve to anything the document declares");
                }
                return;
            }
            Map<String, CanonicalSchema> content = convertContent(resolved.getContent());
            // Issues go to the operation: at the response, readInPart would take it for unread.
            Map<String, HeaderModel> headers = convertHeaders(resolved.getHeaders(), subject);
            try {
                converted.add(new ResponseModel(status, content, headers,
                        Optional.ofNullable(resolved.getDescription())));
            } catch (IllegalArgumentException e) {
                reportDegraded(responseSubject, "the response '" + status
                        + "' could not be represented: " + message(e));
            }
        });
        return converted;
    }

    private ApiResponse resolveResponse(ApiResponse response) {
        Map<String, ApiResponse> pool = components == null ? null : components.getResponses();
        return resolveChain(response, ApiResponse::get$ref, pool);
    }

    private Map<String, HeaderModel> convertHeaders(Map<String, Header> headers,
            IssueSubject subject) {
        if (headers == null) {
            return Map.of();
        }
        Map<String, HeaderModel> converted = new LinkedHashMap<>();
        headers.forEach((name, header) -> {
            boolean wasReference = header != null && header.get$ref() != null;
            Header resolved = resolveHeader(header);
            if (resolved == null) {
                if (wasReference) {
                    reportDegraded(subject, "the header '" + name + "' is a reference that does "
                            + "not resolve to anything the document declares");
                }
                return;
            }
            converted.put(name, new HeaderModel(Boolean.TRUE.equals(resolved.getRequired()),
                    SchemaConverter.convert(resolved.getSchema(), components),
                    Optional.ofNullable(resolved.getDescription())));
        });
        return converted;
    }

    private Header resolveHeader(Header header) {
        Map<String, Header> pool = components == null ? null : components.getHeaders();
        return resolveChain(header, Header::get$ref, pool);
    }

    private static <T> T resolveChain(T value, Function<T, String> ref, Map<String, T> pool) {
        Set<String> visited = new HashSet<>();
        T current = value;
        while (current != null) {
            String reference = ref.apply(current);
            if (reference == null) {
                return current;
            }
            if (!visited.add(reference) || pool == null) {
                return null;
            }
            current = pool.get(refName(reference));
        }
        return null;
    }

    private Map<String, BodyContent> convertBodyContent(Content content) {
        if (content == null) {
            return Map.of();
        }
        Map<String, BodyContent> converted = new LinkedHashMap<>();
        content.forEach((mediaType, value) -> converted.put(mediaType, new BodyContent(
                SchemaConverter.convert(value.getSchema(), components),
                convertExamples(value.getExample(), value.getExamples()))));
        return converted;
    }

    private Map<String, CanonicalSchema> convertContent(Content content) {
        if (content == null) {
            return Map.of();
        }
        Map<String, CanonicalSchema> converted = new LinkedHashMap<>();
        content.forEach((mediaType, value) -> converted.put(mediaType,
                SchemaConverter.convert(value.getSchema(), components)));
        return converted;
    }

    // Drops the file: other.yaml#/components/parameters/Page reads as the Page of this document.
    private static String refName(String ref) {
        int lastSlash = ref.lastIndexOf('/');
        return lastSlash < 0 ? ref : ref.substring(lastSlash + 1);
    }

    private static OperationId operationIdOf(io.swagger.v3.oas.models.Operation swaggerOperation,
            HttpMethod method, String path) {
        String declared = swaggerOperation.getOperationId();
        return declared != null && !declared.isBlank()
                ? OperationId.of(declared) : OperationId.synthesised(method, path);
    }

    // Called before the operation is built, so that no other takes the name of one that is skipped.
    private OperationId claimName(OperationId preferredId, HttpMethod method, String path) {
        if (takenIds.add(preferredId)) {
            return preferredId;
        }
        OperationId synthesised = OperationId.synthesised(method, path);
        OperationId name = synthesised;
        int suffix = 2;
        while (!takenIds.add(name)) {
            name = OperationId.of(synthesised.value() + " (" + suffix + ")");
            suffix++;
        }
        return name;
    }

    private boolean hasUnsupportedConstruct(Operation operation) {
        for (Parameter parameter : operation.parameters()) {
            if (SchemaConverter.hasUnsupportedConstruct(parameter.schema(), schemas)) {
                return true;
            }
        }
        if (operation.requestBody().isPresent()
                && operation.requestBody().get().content().values().stream().map(BodyContent::schema)
                        .anyMatch(schema -> SchemaConverter.hasUnsupportedConstruct(schema, schemas))) {
            return true;
        }
        for (ResponseModel response : operation.responses()) {
            if (response.content().values().stream()
                    .anyMatch(schema -> SchemaConverter.hasUnsupportedConstruct(schema, schemas))) {
                return true;
            }
            for (HeaderModel header : response.headers().values()) {
                if (SchemaConverter.hasUnsupportedConstruct(header.schema(), schemas)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String message(Exception e) {
        return e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
    }

    /** The operations under the paths, and the issues found reading them. */
    record Result(List<Operation> operations, List<SpecificationIssue> issues) {
    }
}
