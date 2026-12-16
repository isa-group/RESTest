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
 * Reads the paths of one {@code swagger-parser} document into {@link Operation}s. A
 * {@link SpecificationIssue} says each of these:
 *
 * <ul>
 *   <li>One element is left out: a parameter, body, response or header that refers to nothing, a
 *       parameter with no name or no place in its path, or a response the model refuses.
 *   <li>The operation is skipped when it cannot be built: for example, when nothing fills a place
 *       in its path, or a schema converted with it contradicts itself. An element left out can be
 *       the cause.
 *   <li>A second operation under one {@code operationId} is renamed.
 * </ul>
 */
final class OperationConverter {

    private final Components components;
    private final Map<String, CanonicalSchema> schemas;
    private final List<Operation> operations = new ArrayList<>();
    private final Set<OperationId> taken = new HashSet<>();
    private final List<SpecificationIssue> issues = new ArrayList<>();

    private OperationConverter(Components components, Map<String, CanonicalSchema> schemas) {
        this.components = components;
        this.schemas = schemas;
    }

    // What a path declares for all its operations. Its parameters may be null, or references.
    private record PathLevel(String path,
            List<io.swagger.v3.oas.models.parameters.Parameter> parameters, List<Server> servers) {
    }

    // What an issue is said of: an operation, and where in the document.
    private record IssueSubject(OperationId id, String location) {
    }

    /**
     * Every operation and issue this document's paths yield.
     *
     * @param schemas the document's named schemas, already converted - used only to tell whether an
     *     operation's data includes something {@link SchemaConverter} could not fully read, without
     *     resolving each reference a second time
     */
    static Result convert(OpenAPI api, Map<String, CanonicalSchema> schemas) {
        OperationConverter converter = new OperationConverter(api.getComponents(), schemas);
        if (api.getPaths() != null) {
            api.getPaths().forEach(converter::convertPathItem);
        }
        return new Result(converter.operations, converter.issues);
    }

    /**
     * The API-level, path-level or operation-level servers a document declares, converted in order.
     * A server declaring no URL at all describes nothing a request could be sent to, and a server
     * variable that is itself malformed (no default value, or a default outside its own enumerated
     * values) is one {@link io.restest.core.model.ServerVariable} refuses to construct; either drops
     * only that one server entry, never the rest of the list or whatever operation was reading it.
     *
     * <p>Each drop is written down. Skipping quietly here is worse than it looks: when the entry
     * dropped was the document's only one, the run ends by saying there is nowhere to send requests
     * and asking for an address on the command line, which reads as though the document had never
     * declared one. It did, and RESTest is the reason it went unused - so it says which entry, and
     * what was wrong with it.
     *
     * @param location where in the document this list of servers is, for the report
     * @param issues   where a dropped entry is recorded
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
                // Checked here rather than left to the variable's own constructor, which refuses a
                // missing default with a different exception from the one caught below; escaping,
                // it cost the whole document rather than this one entry.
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
                // A server this malformed describes nothing a request could be sent to either;
                // dropped the same way one naming no address at all is, and reported the same way.
                // Narrow on purpose: the one call inside this block refuses a bad variable by
                // throwing exactly this, and a wider catch here would turn a defect of ours into a
                // sentence blaming the document for it.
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
        OperationId declared = declaredOrSynthesised(swaggerOperation, httpMethod.get(), path);
        OperationId id = claimName(declared, httpMethod.get(), path);
        IssueSubject subject = new IssueSubject(id, location);
        try {
            Operation operation = dropUnboundPathParameters(
                    buildOperation(httpMethod.get(), level, subject, swaggerOperation), subject);
            operations.add(operation);
            if (!id.equals(declared)) {
                issues.add(SpecificationIssue.renamed(location, id, "another operation is "
                        + "already called '" + declared + "'; renamed '" + id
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
            // The model refuses a shape with IllegalArgumentException, so any other exception is
            // reported as a fault of RESTest. Uncaught, it would cost the document every operation.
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

    // Kept, such a parameter would be given values and broken on purpose, and the API blamed for
    // accepting a request that never changed. Dropped after the operation is built, so that it
    // still counts in what makes an operation impossible to represent.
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

    // A parameter of the operation wins over one of the path with the same name and location. Two
    // of the operation itself both stay: that is a mistake, which Operation refuses. References
    // are resolved first, to compare what each parameter is rather than how it is written.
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

    // A sample that cannot be read is no issue of the document: it costs a suggestion, and the
    // parameter is still read. One given only as an address is not fetched.
    private List<JsonValue> examplesOf(io.swagger.v3.oas.models.parameters.Parameter parameter) {
        return samplesWritten(parameter.getExample(), parameter.getExamples());
    }

    // A sample written as null is ignored, as if there were none.
    private List<JsonValue> samplesWritten(Object single, Map<String, Example> named) {
        List<JsonValue> stated = new ArrayList<>();
        if (single != null) {
            SchemaConverter.toJsonValue(single).ifPresent(stated::add);
        }
        if (named != null) {
            Map<String, Example> pool = components == null ? null : components.getExamples();
            for (Example sample : named.values()) {
                Example resolved = resolveChain(sample, Example::get$ref, pool);
                if (resolved == null || resolved.getValue() == null) {
                    continue;
                }
                SchemaConverter.toJsonValue(resolved.getValue()).ifPresent(stated::add);
            }
        }
        return List.copyOf(new LinkedHashSet<>(stated));
    }

    // The default reads as the query the body and formData parameters that a Swagger 2.0 path
    // declares for all its operations. swagger-parser turns into a request body only those of an
    // operation, and drops a parameter with any other place, or none.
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
            // A reply that cannot be read is said of the reply itself, not of the operation: that
            // is how the model tells it from anything else set aside, which leaves every reply the
            // operation declares where the checks of a status code and a content type can see it.
            IssueSubject reply = new IssueSubject(subject.id(),
                    subject.location() + ".responses." + status);
            boolean wasReference = response != null && response.get$ref() != null;
            ApiResponse resolved = resolveResponse(response);
            if (resolved == null) {
                if (wasReference) {
                    reportDegraded(reply, "the response '" + status + "' is a reference that does "
                            + "not resolve to anything the document declares");
                }
                return;
            }
            Map<String, CanonicalSchema> content = convertContent(resolved.getContent());
            // A header that cannot be read leaves the reply's status code and content types where
            // the checks can see them, so it is not said of the reply as a whole.
            Map<String, HeaderModel> headers = convertHeaders(resolved.getHeaders(), subject);
            try {
                converted.add(new ResponseModel(status, content, headers,
                        Optional.ofNullable(resolved.getDescription())));
            } catch (IllegalArgumentException e) {
                // A response the model refuses, such as one with an unusable status, costs only
                // itself: the operation is still read.
                reportDegraded(reply, "the response '" + status + "' could not be represented: "
                        + message(e));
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

    // Null for null, for a name the document does not declare, and for a chain that comes back on
    // itself.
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
                samplesWritten(value.getExample(), value.getExamples()))));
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

    // "Pet" for "#/components/parameters/Pet".
    private static String refName(String ref) {
        int lastSlash = ref.lastIndexOf('/');
        return lastSlash < 0 ? ref : ref.substring(lastSlash + 1);
    }

    private static OperationId declaredOrSynthesised(io.swagger.v3.oas.models.Operation swaggerOperation,
            HttpMethod method, String path) {
        String declared = swaggerOperation.getOperationId();
        return declared != null && !declared.isBlank()
                ? OperationId.of(declared) : OperationId.synthesised(method, path);
    }

    // The first operation keeps its name even when it cannot be read, so that what is said of it is
    // never said of another. A number is needed only when another operation declares that very
    // method and path as its name.
    private OperationId claimName(OperationId declared, HttpMethod method, String path) {
        if (taken.add(declared)) {
            return declared;
        }
        OperationId synthesised = OperationId.synthesised(method, path);
        OperationId name = synthesised;
        int suffix = 2;
        while (!taken.add(name)) {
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

    /** Everything reading a document's paths produces: the operations, and what could not be read. */
    record Result(List<Operation> operations, List<SpecificationIssue> issues) {
    }
}
