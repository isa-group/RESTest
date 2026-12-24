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

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * One operation of an API: its method and path, what a request to it carries, and the replies the
 * document declares. Refuses a path that does not start with {@code /}, a parameter declared twice,
 * and a variable of the path that no path parameter fills.
 *
 * @param path the template as the document writes it, braces included: {@code /pets/{petId}}
 * @param servers the servers the operation, or else its path, declares; empty when neither does. No
 *     request is sent to them: a run sends every request to one address
 * @param security the operation's own {@code security}, empty when it states none;
 *     {@link ApiModel#securityFor(Operation)} then gives the API's
 */
public record Operation(
        OperationId id,
        HttpMethod method,
        String path,
        List<Server> servers,
        List<Parameter> parameters,
        Optional<RequestBodyModel> requestBody,
        List<ResponseModel> responses,
        List<String> tags,
        Optional<String> summary,
        Optional<String> description,
        boolean deprecated,
        Optional<SecurityRequirement> security) {

    public Operation {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(requestBody, "requestBody");
        Objects.requireNonNull(summary, "summary");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(security, "security");
        if (!path.startsWith("/")) {
            throw new IllegalArgumentException("a path starts with '/': " + path);
        }
        servers = List.copyOf(servers);
        parameters = List.copyOf(parameters);
        responses = List.copyOf(responses);
        tags = List.copyOf(tags);
        rejectDuplicateParameters(parameters);
        rejectUnfillableTemplate(path, parameters);
    }

    private static final Pattern TEMPLATE_VARIABLE =
            Pattern.compile("\\{([^{}/]+)}");

    // OpenAPI identifies a parameter by its name and its location. Refused rather than kept:
    // parameter(String, ParameterLocation) would find only the first of two.
    private static void rejectDuplicateParameters(List<Parameter> parameters) {
        Set<String> seen = new HashSet<>();
        for (Parameter parameter : parameters) {
            if (!seen.add(parameter.location() + " " + parameter.name())) {
                throw new IllegalArgumentException("the parameter '" + parameter.name()
                        + "' is declared twice in '" + parameter.location().written() + "'");
            }
        }
    }

    // A variable that no path parameter fills would reach the API unfilled. A path parameter with
    // no variable is not refused: carries(Parameter) is false for it, and the parser leaves it out.
    private static void rejectUnfillableTemplate(String path, List<Parameter> parameters) {
        Set<String> declared = parameters.stream()
                .filter(parameter -> parameter.location() == ParameterLocation.PATH)
                .map(Parameter::name)
                .collect(Collectors.toSet());
        Matcher variables = TEMPLATE_VARIABLE.matcher(path);
        while (variables.find()) {
            String variable = variables.group(1);
            if (!declared.contains(variable)) {
                throw new IllegalArgumentException("the path template '" + path + "' has no "
                        + "parameter to fill '" + variable + "', so no request could be assembled");
            }
        }
    }

    /**
     * An operation with a {@link OperationId#synthesised} identifier and nothing else. A path with
     * a variable needs {@link #of(HttpMethod, String, List)}, since the constructor refuses a
     * variable that no parameter fills.
     */
    public static Operation of(HttpMethod method, String path) {
        return of(method, path, List.of());
    }

    /** An operation with a synthesised identifier, taking the given parameters. */
    public static Operation of(HttpMethod method, String path, List<Parameter> parameters) {
        return new Operation(OperationId.synthesised(method, path), method, path, List.of(),
                parameters, Optional.empty(), List.of(), List.of(), Optional.empty(),
                Optional.empty(), false, Optional.empty());
    }

    public Operation withParameters(List<Parameter> value) {
        return new Operation(id, method, path, servers, value, requestBody, responses, tags,
                summary, description, deprecated, security);
    }

    public Operation withRequestBody(RequestBodyModel value) {
        return new Operation(id, method, path, servers, parameters,
                Optional.of(Objects.requireNonNull(value, "value")), responses, tags, summary,
                description, deprecated, security);
    }

    public Operation withResponses(List<ResponseModel> value) {
        return new Operation(id, method, path, servers, parameters, requestBody, value, tags,
                summary, description, deprecated, security);
    }

    public Operation withServers(List<Server> value) {
        return new Operation(id, method, path, value, parameters, requestBody, responses, tags,
                summary, description, deprecated, security);
    }

    public Operation withId(OperationId value) {
        return new Operation(Objects.requireNonNull(value, "value"), method, path, servers,
                parameters, requestBody, responses, tags, summary, description, deprecated,
                security);
    }

    public Operation withSecurity(SecurityRequirement value) {
        return new Operation(id, method, path, servers, parameters, requestBody, responses, tags,
                summary, description, deprecated,
                Optional.of(Objects.requireNonNull(value, "value")));
    }

    /**
     * The reply declared for a status code, the most specific first: {@code 404}, then {@code 4XX},
     * then {@code default}. Empty when none covers it.
     */
    public Optional<ResponseModel> responseFor(int statusCode) {
        return firstDeclaring(String.valueOf(statusCode))
                .or(() -> firstDeclaring(ResponseModel.rangeOf(statusCode)))
                .or(() -> firstDeclaring(ResponseModel.DEFAULT));
    }

    /** The placeholder of a path parameter in the template: {@code {petId}} for {@code petId}. */
    public static String placeholderOf(String name) {
        return "{" + Objects.requireNonNull(name, "name") + "}";
    }

    /**
     * Whether a request to this operation can carry the parameter: every parameter can, except one
     * of the path whose placeholder the path does not hold, whose value would go nowhere.
     */
    public boolean carries(Parameter parameter) {
        return parameter.location() != ParameterLocation.PATH
                || path.contains(placeholderOf(parameter.name()));
    }

    /** The parameters in the given location, in the order of {@link #parameters()}. */
    public List<Parameter> parameters(ParameterLocation location) {
        Objects.requireNonNull(location, "location");
        return parameters.stream().filter(parameter -> parameter.location() == location).toList();
    }

    /** The named parameter in the given location, if the operation takes one. */
    public Optional<Parameter> parameter(String name, ParameterLocation location) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(location, "location");
        return parameters.stream()
                .filter(parameter -> parameter.location() == location
                        && parameter.name().equals(name))
                .findFirst();
    }

    public boolean requiresBody() {
        return requestBody.map(RequestBodyModel::required).orElse(false);
    }

    private Optional<ResponseModel> firstDeclaring(String status) {
        return responses.stream().filter(response -> response.status().equals(status)).findFirst();
    }
}
