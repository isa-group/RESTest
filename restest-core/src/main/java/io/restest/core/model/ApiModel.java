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
import io.restest.core.schema.CanonicalSchema;
import io.restest.core.schema.SchemaReference;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * An API as read from its OpenAPI document: its operations, the shapes they share by name, and the
 * issues of what could not be used as written. Refuses two operations with one identifier.
 *
 * @param servers the servers the document declares for the whole API, in its order
 * @param operations the operations that could be read, path by path in the document's order
 * @param schemas the shapes the document declares by name, which a {@link SchemaReference} names
 * @param document the document written as one OpenAPI 3 JSON text, which replies are checked
 *     against; empty if it could not be written
 * @param security the document's top-level {@code security}, empty when it states none
 */
public record ApiModel(
        String title,
        String version,
        List<Server> servers,
        List<Operation> operations,
        Map<String, CanonicalSchema> schemas,
        List<SpecificationIssue> issues,
        Optional<String> document,
        Map<String, SecurityScheme> securitySchemes,
        Optional<SecurityRequirement> security) {

    // Both dots belong to it: the status key of paths./pets.get.responses.404 starts just after it.
    private static final String RESPONSES_SEGMENT = ".responses.";

    public ApiModel {
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(security, "security");
        servers = List.copyOf(servers);
        operations = List.copyOf(operations);
        schemas = Copies.orderedMap(schemas, "schemas");
        issues = List.copyOf(issues);
        securitySchemes = Copies.orderedMap(securitySchemes, "securitySchemes");
        rejectDuplicateIds(operations);
    }

    /** An API with no security schemes and no {@code security}. */
    public ApiModel(String title, String version, List<Server> servers, List<Operation> operations,
            Map<String, CanonicalSchema> schemas, List<SpecificationIssue> issues,
            Optional<String> document) {
        this(title, version, servers, operations, schemas, issues, document, Map.of(),
                Optional.empty());
    }

    /** An API of the given name and version with the given operations, read in full. */
    public static ApiModel of(String title, String version, List<Operation> operations) {
        return new ApiModel(title, version, List.of(), operations, Map.of(), List.of(),
                Optional.empty());
    }

    public ApiModel withSchemas(Map<String, CanonicalSchema> value) {
        return new ApiModel(title, version, servers, operations, value, issues, document,
                securitySchemes, security);
    }

    public ApiModel withIssues(List<SpecificationIssue> value) {
        return new ApiModel(title, version, servers, operations, schemas, value, document,
                securitySchemes, security);
    }

    public ApiModel withOperations(List<Operation> value) {
        return new ApiModel(title, version, servers, value, schemas, issues, document,
                securitySchemes, security);
    }

    public ApiModel withSecurity(Map<String, SecurityScheme> schemes,
            Optional<SecurityRequirement> requirement) {
        return new ApiModel(title, version, servers, operations, schemas, issues, document,
                schemes, requirement);
    }

    public ApiModel withDocument(String value) {
        return new ApiModel(title, version, servers, operations, schemas, issues,
                Optional.of(Objects.requireNonNull(value, "value")), securitySchemes, security);
    }

    public Optional<Operation> operation(OperationId id) {
        Objects.requireNonNull(id, "id");
        return operations.stream().filter(operation -> operation.id().equals(id)).findFirst();
    }

    /**
     * The issues of the operations that were skipped, in the order of {@link #issues()}. Those
     * operations are not among {@link #operations()}, but a plan or a dictionary that names one
     * names an operation of the API.
     */
    public List<SpecificationIssue> unreadableOperations() {
        return issues.stream()
                .filter(issue -> issue.skipsAnOperation() && issue.operation().isPresent())
                .toList();
    }

    /**
     * Whether the operation has a {@link SpecificationIssue.Effect#DEGRADED} issue located at one
     * of its replies, such as {@code paths./pets.get.responses.404}: where the parser reports a
     * reply that is a reference leading to no reply, or that it cannot represent. A location with a
     * dot after the last {@code .responses.} does not count, such as that of a reply under the key
     * {@code 2.0}. A check of undeclared status codes or content types cannot trust
     * {@link Operation#responses()} when this is true.
     */
    public boolean readInPart(OperationId operation) {
        Objects.requireNonNull(operation, "operation");
        return issues.stream().anyMatch(issue -> issue.effect() == SpecificationIssue.Effect.DEGRADED
                && issue.operation().filter(operation::equals).isPresent()
                && atAReply(issue.location()));
    }

    // A valid status key holds no dot: a dot after the last .responses. means the location is not
    // that of a reply a status code can match.
    private static boolean atAReply(String location) {
        int at = location.lastIndexOf(RESPONSES_SEGMENT);
        return at >= 0 && location.indexOf('.', at + RESPONSES_SEGMENT.length()) < 0;
    }

    public List<Operation> operations(HttpMethod method) {
        Objects.requireNonNull(method, "method");
        return operations.stream().filter(operation -> operation.method() == method).toList();
    }

    public Optional<CanonicalSchema> schema(String name) {
        Objects.requireNonNull(name, "name");
        return Optional.ofNullable(schemas.get(name));
    }

    /**
     * The shape a reference names, or nothing for a name the document does not declare. One step
     * only: the shape can be another reference, and a name can point at itself.
     */
    public Optional<CanonicalSchema> resolve(SchemaReference reference) {
        Objects.requireNonNull(reference, "reference");
        return schema(reference.name());
    }

    /** Whether reading the document gave no issue. */
    public boolean isComplete() {
        return issues.isEmpty();
    }

    /** {@link Operation#servers()} when they are not empty, the API's servers otherwise. */
    public List<Server> serversFor(Operation operation) {
        Objects.requireNonNull(operation, "operation");
        return operation.servers().isEmpty() ? servers : operation.servers();
    }

    /**
     * The operation's own {@code security} when it states one, the API's otherwise. Empty when
     * neither does; {@code security: []} gives {@link SecurityRequirement#none()} instead.
     */
    public Optional<SecurityRequirement> securityFor(Operation operation) {
        Objects.requireNonNull(operation, "operation");
        return operation.security().or(() -> security);
    }

    // A lookup by identifier, such as operation(OperationId), would find only the first of two. The
    // parser gives an operation whose name is taken one of RESTest's own instead (Effect.RENAMED).
    private static void rejectDuplicateIds(List<Operation> operations) {
        Map<OperationId, Operation> seen = new LinkedHashMap<>();
        for (Operation operation : operations) {
            Operation previous = seen.put(operation.id(), operation);
            if (previous != null) {
                throw new IllegalArgumentException("two operations share the identifier "
                        + operation.id() + ": " + previous.method() + " " + previous.path()
                        + " and " + operation.method() + " " + operation.path());
            }
        }
    }
}
