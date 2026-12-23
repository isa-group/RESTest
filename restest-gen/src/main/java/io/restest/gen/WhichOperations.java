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
package io.restest.gen;

import io.restest.core.model.ApiModel;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Which of the API's operations a run may send.
 *
 * <p>A filter keeps the operations whose method is among its methods and whose name is among its
 * names, an empty set keeping every one. A name is the identifier the document declares, or the
 * method and path, such as {@code GET /pets/{petId}}. It only takes away from the operations the
 * run can test.
 */
public final class WhichOperations {

    /**
     * The methods RFC 9110, section 9.2.1, defines as safe: their semantics are essentially
     * read-only.
     */
    public static final Set<HttpMethod> SAFE =
            Set.of(HttpMethod.GET, HttpMethod.HEAD, HttpMethod.OPTIONS, HttpMethod.TRACE);

    private static final WhichOperations EVERYTHING = new WhichOperations(Set.of(), Set.of());

    private final Set<HttpMethod> methods;
    private final Set<String> only;

    private WhichOperations(Set<HttpMethod> methods, Collection<String> only) {
        this.methods = Set.copyOf(methods);
        // Kept in the order they were written, because a message naming the ones this API does not
        // have should list them the way their author wrote them down.
        this.only = Collections.unmodifiableSet(new LinkedHashSet<>(only));
    }

    /** No narrowing at all: every operation the run could test, it may test. */
    public static WhichOperations everything() {
        return EVERYTHING;
    }

    /**
     * A filter by method, by name, or by both.
     *
     * @param methods the methods to keep, or empty for every method
     * @param only the names to keep, or empty for every operation, in the order messages list them
     */
    public static WhichOperations of(Set<HttpMethod> methods,
            Collection<String> only) {
        Objects.requireNonNull(methods, "methods");
        Objects.requireNonNull(only, "only");
        if (methods.isEmpty() && only.isEmpty()) {
            return EVERYTHING;
        }
        return new WhichOperations(methods, only);
    }

    /** Whether the run may send this operation: its method and its name are both kept. */
    public boolean matches(Operation operation) {
        Objects.requireNonNull(operation, "operation");
        if (!methods.isEmpty() && !methods.contains(operation.method())) {
            return false;
        }
        return only.isEmpty() || only.contains(operation.id().value())
                || only.contains(methodAndPath(operation));
    }

    /** Whether it names a method or an operation. */
    public boolean narrowsAnything() {
        return !methods.isEmpty() || !only.isEmpty();
    }

    /**
     * The names kept that no operation of this API answers to, in the order written. An operation
     * the document has but could not be read for answers to its identifier.
     */
    public List<String> namesNothingMatches(ApiModel model) {
        Objects.requireNonNull(model, "model");
        Set<String> answersTo = new LinkedHashSet<>();
        for (Operation operation : model.operations()) {
            answersTo.add(operation.id().value());
            answersTo.add(methodAndPath(operation));
        }
        // Only the identifier of an operation that could not be read is known, so a plan naming it
        // by method and path is still told it is missing.
        model.unreadableOperations().forEach(issue ->
                answersTo.add(issue.operation().orElseThrow().value()));
        List<String> stale = new ArrayList<>();
        only.stream().filter(name -> !answersTo.contains(name)).forEach(stale::add);
        return List.copyOf(stale);
    }

    private static String methodAndPath(Operation operation) {
        return operation.method() + " " + operation.path();
    }

    /**
     * Equal when the methods and the names kept are equal, in any order, so that two plans read
     * from one text are equal.
     */
    @Override
    public boolean equals(Object other) {
        return other instanceof WhichOperations same
                && methods.equals(same.methods) && only.equals(same.only);
    }

    @Override
    public int hashCode() {
        return Objects.hash(methods, only);
    }

    /** What this keeps, for a message that has to name it. */
    @Override
    public String toString() {
        if (!narrowsAnything()) {
            return "every operation";
        }
        return (methods.isEmpty() ? "" : "methods " + methods)
                + (methods.isEmpty() || only.isEmpty() ? "" : ", ")
                + (only.isEmpty() ? "" : "only " + only);
    }

    /** The methods this keeps, empty when it keeps every method. */
    public Set<HttpMethod> methods() {
        return methods;
    }

    /** The operations this keeps, empty when it keeps every operation. */
    public Set<String> only() {
        return only;
    }
}
