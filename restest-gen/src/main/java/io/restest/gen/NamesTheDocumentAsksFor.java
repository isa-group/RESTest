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

import io.restest.core.gen.ValueRequest;
import io.restest.core.model.ApiModel;
import io.restest.core.model.Operation;
import io.restest.core.model.Parameter;
import io.restest.core.schema.AnySchema;
import io.restest.core.schema.ArraySchema;
import io.restest.core.schema.BooleanSchema;
import io.restest.core.schema.CanonicalSchema;
import io.restest.core.schema.ChoiceSchema;
import io.restest.core.schema.NothingSchema;
import io.restest.core.schema.NullSchema;
import io.restest.core.schema.NumberSchema;
import io.restest.core.schema.ObjectSchema;
import io.restest.core.schema.SchemaReference;
import io.restest.core.schema.StringSchema;
import io.restest.core.schema.UnsupportedSchema;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * The names under which a request to this API asks for a value, and which of them a value heard in
 * a reply under a name is kept under.
 *
 * <p>The memory of observed values keeps a value only under the names {@link #keptUnder} gives. A
 * name is kept under only itself, and only when an operation asks for it. The names are read once
 * from the document: each parameter, {@code body} for a body, and each property inside either, down
 * to a fixed depth, a list going by the name of its property. A body on a {@code GET} or a
 * {@code HEAD} adds none, nor does a read-only property or what it holds.
 */
final class NamesTheDocumentAsksFor {

    // The walk stops past this depth, so that a deeply nested document cannot overflow the stack;
    // names below it are not collected. It also bounds the references onlyEverReturned follows. A
    // named shape is entered once, which ends a shape that holds itself.
    private static final int DEEPEST_WALK = 64;

    private final Set<String> names;

    private NamesTheDocumentAsksFor(Set<String> names) {
        this.names = Set.copyOf(names);
    }

    /** The names the operations of this document ask values for. */
    static NamesTheDocumentAsksFor in(ApiModel model) {
        Objects.requireNonNull(model, "model");
        Set<String> names = new HashSet<>();
        Set<String> shapesEntered = new HashSet<>();
        for (Operation operation : model.operations()) {
            for (Parameter parameter : operation.parameters()) {
                names.add(parameter.name());
                namesInside(parameter.schema(), model, names, shapesEntered, 0);
            }
            if (RequestBuilder.disallowsRequestBody(operation.method())) {
                continue;
            }
            operation.requestBody().ifPresent(body -> RequestBuilder.mediaTypeToSend(body)
                    .flatMap(body::schemaFor)
                    .ifPresent(schema -> {
                        names.add(ValueRequest.THE_BODY);
                        namesInside(schema, model, names, shapesEntered, 0);
                    }));
        }
        return new NamesTheDocumentAsksFor(names);
    }

    /**
     * The names the document asks for that a value heard in a reply under this name is kept under:
     * the name itself when some operation asks for it, and nothing otherwise.
     *
     * @param heard the name a value came with in a reply
     * @return the names to keep the value under, empty when no operation would ever ask for it
     */
    Set<String> keptUnder(String heard) {
        Objects.requireNonNull(heard, "heard");
        return names.contains(heard) ? Set.of(heard) : Set.of();
    }

    /** How many different names the document asks values for. */
    int size() {
        return names.size();
    }

    private static void namesInside(CanonicalSchema schema, ApiModel model, Set<String> names,
            Set<String> shapesEntered, int depth) {
        if (depth > DEEPEST_WALK) {
            return;
        }
        switch (schema) {
            case SchemaReference reference -> {
                if (shapesEntered.add(reference.name())) {
                    model.resolve(reference).ifPresent(named ->
                            namesInside(named, model, names, shapesEntered, depth + 1));
                }
            }
            case ObjectSchema object -> {
                object.properties().forEach((name, property) -> {
                    // RESTest invents no read-only property for a request, so no request asks a
                    // value for it or for what it holds.
                    if (Shapes.onlyEverReturned(model, property, DEEPEST_WALK)) {
                        return;
                    }
                    names.add(name);
                    namesInside(property, model, names, shapesEntered, depth + 1);
                });
                // A member of a map has no name the document gives, but what is inside one does.
                object.additionalProperties().ifPresent(member ->
                        namesInside(member, model, names, shapesEntered, depth + 1));
            }
            case ArraySchema list -> namesInside(list.items(), model, names, shapesEntered,
                    depth + 1);
            case ChoiceSchema choice -> choice.alternatives().forEach(one ->
                    namesInside(one, model, names, shapesEntered, depth + 1));
            // No other kind of shape holds named values.
            case AnySchema ignored -> { }
            case BooleanSchema ignored -> { }
            case NothingSchema ignored -> { }
            case NullSchema ignored -> { }
            case NumberSchema ignored -> { }
            case StringSchema ignored -> { }
            case UnsupportedSchema ignored -> { }
        }
    }
}
