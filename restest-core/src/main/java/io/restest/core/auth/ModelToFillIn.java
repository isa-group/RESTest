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
package io.restest.core.auth;

import io.restest.core.json.JsonValue;
import io.restest.core.model.ApiModel;
import io.restest.core.model.BodyContent;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.Parameter;
import io.restest.core.model.RequestBodyModel;
import io.restest.core.schema.AnySchema;
import io.restest.core.schema.ArraySchema;
import io.restest.core.schema.BooleanSchema;
import io.restest.core.schema.CanonicalSchema;
import io.restest.core.schema.ChoiceSchema;
import io.restest.core.schema.NothingSchema;
import io.restest.core.schema.NullSchema;
import io.restest.core.schema.NumberSchema;
import io.restest.core.schema.ObjectSchema;
import io.restest.core.schema.SchemaMetadata;
import io.restest.core.schema.SchemaReference;
import io.restest.core.schema.StringSchema;
import io.restest.core.schema.UnsupportedSchema;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The model as the generator sees it when a key fills some of its inputs: without those inputs, so
 * that nothing is invented for them and no change to a request picks them.
 *
 * <p>For a field of a form, the property goes from the shape of the form, from its required ones
 * and from every sample of a whole form the document states, and its least and most numbers of
 * properties go down by the fields taken out, since the key is added back to the form as the
 * request leaves. A named shape reached through a reference is copied without the field, under no
 * name.
 */
final class ModelToFillIn {

    /** The one kind of body a key can be a field of: a web form. */
    static final String FORM = "application/x-www-form-urlencoded";

    // How many references and choices are followed in a row before the rest is left as it is.
    private static final int REFERENCES_FOLLOWED = 32;

    private ModelToFillIn() {
    }

    /** The model with every input the trims name left out, and every other operation as it was. */
    static ApiModel without(ApiModel model, Map<OperationId, CredentialPlan.Trim> trims) {
        List<Operation> operations = new ArrayList<>(model.operations().size());
        boolean changed = false;
        for (Operation operation : model.operations()) {
            CredentialPlan.Trim trim = trims.get(operation.id());
            Operation trimmed = trim == null ? operation : without(operation, trim, model);
            changed |= trimmed != operation;
            operations.add(trimmed);
        }
        return changed ? model.withOperations(operations) : model;
    }

    private static Operation without(Operation operation, CredentialPlan.Trim trim,
            ApiModel model) {
        Operation trimmed = operation;
        if (!trim.parameters().isEmpty()) {
            List<Parameter> kept = operation.parameters().stream()
                    .filter(parameter -> !trim.parameters()
                            .contains(parameter.location() + " " + parameter.name()))
                    .toList();
            trimmed = trimmed.withParameters(kept);
        }
        if (!trim.formFields().isEmpty() && operation.requestBody().isPresent()) {
            RequestBodyModel body = operation.requestBody().get();
            Map<String, BodyContent> content = new LinkedHashMap<>(body.content());
            BodyContent form = content.get(FORM);
            if (form != null) {
                content.put(FORM, new BodyContent(
                        new Trimming(trim.formFields(), model).without(form.schema(), 0),
                        form.examples().stream()
                                .map(example -> without(example, trim.formFields()))
                                .toList()));
                trimmed = trimmed.withRequestBody(
                        new RequestBodyModel(body.required(), content, body.description()));
            }
        }
        return trimmed;
    }

    /**
     * The names of the fields a form this operation accepts may have, where it accepts one: the
     * properties of the shape of the form, through references and through every shape a choice
     * offers.
     */
    static Set<String> formFields(Operation operation, ApiModel model) {
        Optional<CanonicalSchema> shape = operation.requestBody()
                .map(RequestBodyModel::content)
                .map(content -> content.get(FORM))
                .map(BodyContent::schema);
        Set<String> fields = new LinkedHashSet<>();
        shape.ifPresent(schema -> collectFields(schema, model, fields, new HashSet<>(), 0));
        return fields;
    }

    private static void collectFields(CanonicalSchema schema, ApiModel model, Set<String> fields,
            Set<String> followed, int depth) {
        if (depth > REFERENCES_FOLLOWED) {
            return;
        }
        switch (schema) {
            case ObjectSchema object -> fields.addAll(object.properties().keySet());
            case SchemaReference reference -> {
                if (followed.add(reference.name())) {
                    model.resolve(reference).ifPresent(resolved ->
                            collectFields(resolved, model, fields, followed, depth + 1));
                }
            }
            case ChoiceSchema choice -> choice.alternatives().forEach(alternative ->
                    collectFields(alternative, model, fields, followed, depth + 1));
            // Any other shape is not a form with fields to name.
            case AnySchema ignored -> { }
            case ArraySchema ignored -> { }
            case BooleanSchema ignored -> { }
            case NothingSchema ignored -> { }
            case NullSchema ignored -> { }
            case NumberSchema ignored -> { }
            case StringSchema ignored -> { }
            case UnsupportedSchema ignored -> { }
        }
    }

    // Copies the shape of a form without the fields, each named shape once. One met again while it
    // is being copied, through a choice that leads back to itself, stays as it is, field and all:
    // the key added as the request leaves replaces that field.
    private static final class Trimming {

        private final Set<String> fields;
        private final ApiModel model;
        private final Map<String, CanonicalSchema> copied = new LinkedHashMap<>();
        private final Set<String> beingCopied = new HashSet<>();

        Trimming(Set<String> fields, ApiModel model) {
            this.fields = fields;
            this.model = model;
        }

        CanonicalSchema without(CanonicalSchema schema, int depth) {
            if (depth > REFERENCES_FOLLOWED) {
                return schema;
            }
            return switch (schema) {
                case ObjectSchema object -> ModelToFillIn.without(object, fields);
                case SchemaReference reference -> withoutTheFields(reference, depth);
                case ChoiceSchema choice -> new ChoiceSchema(
                        ModelToFillIn.without(choice.metadata(), fields),
                        choice.alternatives().stream()
                                .map(alternative -> without(alternative, depth + 1))
                                .toList());
                case AnySchema ignored -> schema;
                case ArraySchema ignored -> schema;
                case BooleanSchema ignored -> schema;
                case NothingSchema ignored -> schema;
                case NullSchema ignored -> schema;
                case NumberSchema ignored -> schema;
                case StringSchema ignored -> schema;
                case UnsupportedSchema ignored -> schema;
            };
        }

        private CanonicalSchema withoutTheFields(SchemaReference reference, int depth) {
            CanonicalSchema done = copied.get(reference.name());
            if (done != null) {
                return done;
            }
            if (!beingCopied.add(reference.name())) {
                return reference;
            }
            CanonicalSchema copy = model.resolve(reference)
                    .map(resolved -> without(resolved, depth + 1))
                    .orElse(reference);
            beingCopied.remove(reference.name());
            copied.put(reference.name(), copy);
            return copy;
        }
    }

    private static ObjectSchema without(ObjectSchema object, Set<String> fields) {
        Map<String, CanonicalSchema> properties = new LinkedHashMap<>(object.properties());
        int removed = 0;
        for (String field : fields) {
            if (properties.remove(field) != null) {
                removed++;
            }
        }
        Set<String> required = new LinkedHashSet<>(object.required());
        required.removeAll(fields);
        int fewer = removed;
        return new ObjectSchema(without(object.metadata(), fields), properties, required,
                object.additionalProperties(),
                object.minProperties().map(fewest -> Math.max(0, fewest - fewer)),
                object.maxProperties().map(most -> Math.max(0, most - fewer)));
    }

    private static SchemaMetadata without(SchemaMetadata metadata, Set<String> fields) {
        SchemaMetadata trimmed = metadata
                .withEnumeration(metadata.enumeration().stream()
                        .map(value -> without(value, fields)).toList())
                .withExamples(metadata.examples().stream()
                        .map(value -> without(value, fields)).toList());
        return metadata.defaultValue()
                .map(value -> trimmed.withDefault(without(value, fields)))
                .orElse(trimmed);
    }

    private static JsonValue without(JsonValue value, Set<String> fields) {
        if (!(value instanceof JsonValue.JsonObject object)
                || fields.stream().noneMatch(field -> object.members().containsKey(field))) {
            return value;
        }
        Map<String, JsonValue> members = new LinkedHashMap<>(object.members());
        fields.forEach(members::remove);
        return JsonValue.object(members);
    }
}
