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
import io.restest.core.json.JsonValue;
import io.restest.core.model.ApiModel;
import io.restest.core.model.BodyContent;
import io.restest.core.model.Operation;
import io.restest.core.model.Parameter;
import io.restest.core.model.ParameterLocation;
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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The places of one operation's request that a dictionary entry can name, found in the document.
 *
 * <p>A place is a parameter by name, the whole body as {@code body}, or a piece of either by the
 * way down to it, such as {@code body.owner.email} or {@code tags[]}. A reason is given for a place
 * whose closed list of values holds one that can be sent there, for a read-only property, for a
 * piece of a body the document gives a sendable sample of, and for a body or a piece of one on a
 * {@code GET} or a {@code HEAD}. Below a shape it does not follow, such as one that allows anything
 * or one that contains itself, every name counts as present. The schemas of a parameter name
 * declared twice give its places no reason.
 */
final class WhereAValueCanGo {

    // The deepest level whose shape is followed, a parameter or the body being level 0 and a choice
    // counting as a level.
    private static final int AS_DEEP_AS_ITEMS_GO = 6;

    static final String THE_DOCUMENT_SETTLES_IT =
            "a place whose whole list of values the document declares";

    static final String ONLY_EVER_RETURNED =
            "a property the document says the API only ever sends back";

    static final String A_BODY_SHOWN_IN_FULL =
            "a piece of a body the document itself writes out in full, which is sent as written";

    static final String A_BODY_NEVER_SENT =
            "a body, or a piece of one, on a GET or a HEAD, which RESTest never sends";

    private final Set<String> places;
    private final Set<String> openPathPrefixes;
    private final Map<String, String> thatNothingWouldUse;
    private final boolean noBodyIsSent;

    private WhereAValueCanGo(Set<String> places, Set<String> openPathPrefixes,
            Map<String, String> thatNothingWouldUse, boolean noBodyIsSent) {
        this.places = places;
        this.openPathPrefixes = openPathPrefixes;
        this.thatNothingWouldUse = thatNothingWouldUse;
        this.noBodyIsSent = noBodyIsSent;
    }

    /**
     * The places of this operation's request, and the reasons {@link #unusedTargetReason} gives.
     *
     * @param model the API, which resolves the shapes the document names by reference
     */
    static WhereAValueCanGo in(Operation operation, ApiModel model) {
        Set<String> places = new LinkedHashSet<>();
        Set<String> open = new LinkedHashSet<>();
        Map<String, String> unused = new LinkedHashMap<>();

        Map<String, List<Parameter>> byName = new LinkedHashMap<>();
        for (Parameter parameter : operation.parameters()) {
            byName.computeIfAbsent(parameter.name(), ignored -> new ArrayList<>()).add(parameter);
        }
        byName.forEach((name, declared) -> {
            places.add(name);
            // An entry for a name feeds every parameter of that name, and what settles one need not
            // settle the other, so the reasons found for a name declared twice are dropped.
            Map<String, String> judgement = declared.size() == 1 ? unused : new LinkedHashMap<>();
            Walker walker = new Walker(model, places, open, judgement);
            declared.forEach(parameter -> walker.walk(name, parameter.schema(),
                    parameter.location(), Optional.empty(), true, 0, new LinkedHashSet<>()));
        });

        body(operation, model).ifPresent(schema -> {
            places.add(ValueRequest.THE_BODY);
            new Walker(model, places, open, unused).walk(ValueRequest.THE_BODY, schema,
                    ParameterLocation.BODY, Optional.empty(), true, 0, new LinkedHashSet<>());
        });
        if (hasSendableBodyExample(operation, model)) {
            places.stream().filter(WhereAValueCanGo::isInsideTheBody)
                    .forEach(place -> unused.putIfAbsent(place, A_BODY_SHOWN_IN_FULL));
        }
        return new WhereAValueCanGo(places, open, unused,
                RequestBuilder.disallowsRequestBody(operation.method()));
    }

    /**
     * Whether the request has this place.
     *
     * <p>A place below one whose shape is not followed counts as present. Below means after a whole
     * step: {@code body.citizenship} is not below {@code body.city}.
     */
    boolean has(String place) {
        return places.contains(place)
                || openPathPrefixes.stream().anyMatch(prefix -> isUnder(place, prefix));
    }

    /** Whether this place is a piece of the request body rather than the body itself. */
    static boolean isInsideTheBody(String place) {
        return isUnder(place, ValueRequest.THE_BODY);
    }

    private static boolean isUnder(String place, String prefix) {
        return place.startsWith(prefix + ValueRequest.PATH_SEPARATOR)
                || place.startsWith(prefix + ValueRequest.EVERY_ELEMENT);
    }

    Optional<String> unusedTargetReason(String place) {
        // Decided by the name, not by the places found, so that it covers the places below a shape
        // that is not followed.
        if (noBodyIsSent && (place.equals(ValueRequest.THE_BODY) || isInsideTheBody(place))) {
            return Optional.of(A_BODY_NEVER_SENT);
        }
        return Optional.ofNullable(thatNothingWouldUse.get(place));
    }

    /**
     * Whether no body can be sent with this operation's method, as
     * {@link RequestBuilder#disallowsRequestBody} decides.
     */
    boolean noBodyIsSent() {
        return noBodyIsSent;
    }

    // ExampleValueProvider reads the same two places for a sample of the body.
    private static boolean hasSendableBodyExample(Operation operation, ApiModel model) {
        Optional<BodyContent> content = operation.requestBody()
                .flatMap(declared -> RequestBuilder.mediaTypeToSend(declared)
                        .flatMap(declared::contentFor));
        if (content.isEmpty()) {
            return false;
        }
        List<JsonValue> samples = content.get().examples().isEmpty()
                ? resolved(content.get().schema(), model).metadata().examples()
                : content.get().examples();
        return samples.stream()
                .anyMatch(sample -> RequestBuilder.canBeSentFrom(sample, ParameterLocation.BODY));
    }

    private static Optional<CanonicalSchema> body(Operation operation, ApiModel model) {
        Optional<RequestBodyModel> declared = operation.requestBody();
        if (declared.isEmpty()) {
            return Optional.empty();
        }
        return RequestBuilder.mediaTypeToSend(declared.get())
                .flatMap(declared.get()::schemaFor)
                .map(schema -> resolved(schema, model));
    }

    // walk fills places, openPathPrefixes and reasons; a parameter name declared twice gets a
    // reasons map of its own, which is dropped.
    private record Walker(ApiModel model, Set<String> places, Set<String> openPathPrefixes,
            Map<String, String> reasons) {

        void walk(String path, CanonicalSchema declared, ParameterLocation where,
                Optional<String> inherited, boolean checkLocalEnum, int depth,
                Set<String> shapesAlreadyEntered) {
            if (depth > AS_DEEP_AS_ITEMS_GO) {
                openPathPrefixes.add(path);
                return;
            }
            if (declared instanceof SchemaReference reference
                    && !shapesAlreadyEntered.add(reference.name())) {
                // A shape that contains itself: its names are already written down above, so the
                // walk stops here.
                openPathPrefixes.add(path);
                return;
            }
            CanonicalSchema schema = resolved(declared, model);
            // A reason found here is passed down the walk.
            Optional<String> carried = inherited.or(() -> checkLocalEnum
                    ? settledByTheDocument(schema, where) : Optional.empty());
            carried.ifPresent(why -> reasons.putIfAbsent(path, why));
            switch (schema) {
                case ObjectSchema object -> object.properties().forEach((name, property) -> {
                    // The other properties an object allows are not places: none has a name the
                    // document gives.
                    String below = path + ValueRequest.PATH_SEPARATOR + name;
                    places.add(below);
                    Optional<String> why =
                            property.metadata().access() == SchemaMetadata.Access.READ_ONLY
                                    ? Optional.of(ONLY_EVER_RETURNED) : carried;
                    walk(below, property, where, why, true, depth + 1,
                            new LinkedHashSet<>(shapesAlreadyEntered));
                });
                case ArraySchema list -> {
                    String element = path + ValueRequest.EVERY_ELEMENT;
                    places.add(element);
                    walk(element, list.items(), where, carried, true, depth + 1,
                            shapesAlreadyEntered);
                }
                case ChoiceSchema choice -> choice.alternatives().forEach(one ->
                        walk(path, one, where, carried, false, depth + 1,
                                new LinkedHashSet<>(shapesAlreadyEntered)));
                case AnySchema ignored -> openPathPrefixes.add(path);
                case UnsupportedSchema ignored -> openPathPrefixes.add(path);
                case SchemaReference ignored -> openPathPrefixes.add(path);
                // No places below a string, a number, a boolean, null or a schema that allows
                // nothing.
                case BooleanSchema ignored -> { }
                case NothingSchema ignored -> { }
                case NullSchema ignored -> { }
                case NumberSchema ignored -> { }
                case StringSchema ignored -> { }
            }
        }
    }

    // Only when a listed value can be sent there: otherwise DeclaredValueProvider offers none, and
    // other sources, dictionaries among them, are asked.
    private static Optional<String> settledByTheDocument(CanonicalSchema schema,
            ParameterLocation where) {
        List<JsonValue> allowed = schema.metadata().enumeration();
        if (allowed.isEmpty()
                || allowed.stream().noneMatch(value -> RequestBuilder.canBeSentFrom(value, where))) {
            return Optional.empty();
        }
        return Optional.of(THE_DOCUMENT_SETTLES_IT);
    }

    private static CanonicalSchema resolved(CanonicalSchema schema, ApiModel model) {
        CanonicalSchema seen = schema;
        for (int hops = 0; hops < 8 && seen instanceof SchemaReference reference; hops++) {
            CanonicalSchema next = model.resolve(reference).orElse(seen);
            if (next == seen) {
                return seen;
            }
            seen = next;
        }
        return seen;
    }
}
