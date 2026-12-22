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

import io.restest.core.auth.Secrets;
import io.restest.core.event.RunEvent;
import io.restest.core.event.RunListener;
import io.restest.core.execution.BodyValue;
import io.restest.core.execution.HttpResponseRecord;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.InteractionId;
import io.restest.core.execution.ParameterValue;
import io.restest.core.execution.Payload;
import io.restest.core.execution.StatusCodes;
import io.restest.core.execution.TestCase;
import io.restest.core.gen.ValueRequest;
import io.restest.core.json.JsonException;
import io.restest.core.json.JsonText;
import io.restest.core.json.JsonValue;
import io.restest.core.model.ApiModel;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.OperationId;
import io.restest.core.schema.ArraySchema;
import io.restest.core.schema.CanonicalSchema;
import io.restest.core.schema.SchemaReference;
import io.restest.core.settings.MemorySettings;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Records values from the successful JSON replies of a run, for {@link ObservedValueProvider}.
 *
 * <p>A value goes under its own name when some request asks for that name, as
 * {@link NamesTheDocumentAsksFor} finds. The objects a reply returns also go whole under the name
 * the document gives their schema and, while {@link MemorySettings#identifiersByResource()} is on,
 * their strings and numbers go under the kind of thing the path names. While
 * {@link MemorySettings#rememberAcceptedRequests()} is on, the values of a successful request go
 * under their names too, unless it deletes or is built to push at the API. Nothing is learned from
 * a mutation or a step of a series. A key keeps its {@code mostValuesUnderOneName} latest values.
 * What a run draws from this depends on the API's replies, not on the seed alone.
 */
public final class ObservedValues implements RunListener {

    /** The word a plan uses to ask for this source. */
    public static final String NAME = "observed";

    private final ApiModel model;
    private final MemorySettings settings;
    private final Function<String, Set<String>> answeredBy;
    private final Remembered underTheirOwnNames;
    private final Remembered underTheNameOfTheirShape;
    private final Resources underTheKindOfThingTheyAre;

    /** With {@link MemorySettings#defaults()}. */
    public ObservedValues(ApiModel model) {
        this(model, MemorySettings.defaults());
    }

    public ObservedValues(ApiModel model, MemorySettings settings) {
        this(model, settings, NamesTheDocumentAsksFor.in(model)::answeredBy);
    }

    /**
     * @param answeredBy the names under which a name heard in a reply or a request is kept; empty
     *     for none
     */
    ObservedValues(ApiModel model, MemorySettings settings,
            Function<String, Set<String>> answeredBy) {
        this.model = Objects.requireNonNull(model, "model");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.answeredBy = Objects.requireNonNull(answeredBy, "answeredBy");
        this.underTheirOwnNames = new Remembered(Remembered.Under.NAME, settings);
        this.underTheNameOfTheirShape = new Remembered(Remembered.Under.SHAPE, settings);
        this.underTheKindOfThingTheyAre = new Resources(settings);
    }

    MemorySettings settings() {
        return settings;
    }

    Remembered underTheirOwnNames() {
        return underTheirOwnNames;
    }

    Remembered underTheNameOfTheirShape() {
        return underTheNameOfTheirShape;
    }

    /** Empty for the whole run while {@link MemorySettings#identifiersByResource()} is off. */
    Resources underTheKindOfThingTheyAre() {
        return underTheKindOfThingTheyAre;
    }

    @Override
    public void on(RunEvent event) {
        Objects.requireNonNull(event, "event");
        if (!(event instanceof RunEvent.InteractionCompleted completed)) {
            return;
        }
        Interaction interaction = completed.interaction();
        // Not from a mutation: a value the API wrongly accepted would be sent again in requests
        // meant to work.
        if (interaction.testCase().mutation().isPresent()) {
            return;
        }
        // Nor from a step of a series: a later step may delete its thing, which only the series
        // knows.
        if (interaction.testCase().sequence().isPresent()) {
            return;
        }
        HttpResponseRecord response = interaction.response().orElse(null);
        if (response == null || !StatusCodes.isSuccess(response.statusCode())) {
            return;
        }
        if (settings.rememberAcceptedRequests()
                && AcceptedRequests.worthLearningFrom(model, interaction)) {
            rememberWhatWasSent(interaction.testCase(), interaction.id());
        }
        readable(response).ifPresent(reply -> {
            OperationId operation = interaction.testCase().operation();
            remember(reply, responseItemShapeName(operation, response), interaction.id(), 0);
            if (settings.identifiersByResource()) {
                returnedResourceKind(operation).ifPresent(kind ->
                        rememberTheThingsIn(reply, kind, interaction.id(), 0, false));
            }
        });
    }

    // A request may carry what no reply shows, such as the password a later login needs.
    private void rememberWhatWasSent(TestCase sent, InteractionId from) {
        Learned learned = new Learned(HeardIn.ACCEPTED_REQUEST, Optional.of(sent.operation()), from);
        for (ParameterValue parameter : sent.parameterValues()) {
            JsonValue value = parameter.value();
            if (value instanceof JsonValue.JsonNull || !smallEnoughToSend(value)
                    || hidden(value)) {
                continue;
            }
            for (String name : answeredBy.apply(parameter.name())) {
                underTheirOwnNames.remember(name, value, parameter.name(), learned);
            }
            // A parameter that is an object or a list has named pieces too, as a body does.
            rememberThePiecesOf(value, learned, 0);
        }
        sent.body().map(BodyValue::value).filter(body -> !hidden(body)).ifPresent(body ->
                rememberThePiecesOf(body, learned, 0));
    }

    // A value holding Secrets.MARKER stood for a hidden key: sending it on would put the mark into
    // other requests.
    private static boolean hidden(JsonValue value) {
        return JsonText.write(value).contains(Secrets.MARKER);
    }

    private void rememberThePiecesOf(JsonValue value, Learned learned, int depth) {
        if (depth > settings.asDeepAsAReplyIsRead()) {
            return;
        }
        switch (value) {
            case JsonValue.JsonObject thing -> rememberNamedPieces(thing, learned, 0);
            case JsonValue.JsonArray list -> list.elements().forEach(element ->
                    rememberThePiecesOf(element, learned, depth + 1));
            default -> { }
        }
    }

    // Not for a DELETE, whose reply is about a thing that no longer exists. An identifier kept
    // before the deletion ages out as any other value.
    private Optional<String> returnedResourceKind(OperationId operation) {
        return model.operation(operation)
                .filter(known -> known.method() != HttpMethod.DELETE)
                .flatMap(known -> ResourceNames.kindOfThingAt(known.path()));
    }

    // An object is recorded by its strings and numbers. Unless a property name marks it as a
    // thing, its objects and lists are read too, as a wrapper's. The strings and numbers of a list
    // name things while namesByResource is on, unless an enclosing object had any of its own.
    private void rememberTheThingsIn(JsonValue reply, String kind, InteractionId from, int depth,
            boolean insideAThing) {
        if (depth > settings.asDeepAsAReplyIsRead()) {
            return;
        }
        switch (reply) {
            case JsonValue.JsonArray list -> list.elements().forEach(element -> {
                if (isStringOrNumber(element)) {
                    if (settings.namesByResource() && !insideAThing) {
                        rememberTheNamedThing(element, kind, from);
                    }
                } else {
                    rememberTheThingsIn(element, kind, from, depth + 1, insideAThing);
                }
            });
            case JsonValue.JsonObject thing -> {
                Map<String, JsonValue> single = new LinkedHashMap<>();
                thing.members().forEach((name, value) -> {
                    if ((value instanceof JsonValue.JsonString
                            || value instanceof JsonValue.JsonNumber)
                            && smallEnoughToSend(value)) {
                        single.put(name, value);
                    }
                });
                if (!single.isEmpty()) {
                    underTheKindOfThingTheyAre.remember(kind,
                            new JsonValue.JsonObject(single), from);
                }
                // Judged by the names the thing came with rather than by what was kept of it: a
                // thing whose identifier is empty or too long to keep is still a thing, not a
                // wrapper, and what is inside it is still some other kind.
                if (thing.members().keySet().stream().noneMatch(this::marksAThing)) {
                    for (JsonValue inside : thing.members().values()) {
                        if (inside instanceof JsonValue.JsonObject
                                || inside instanceof JsonValue.JsonArray) {
                            rememberTheThingsIn(inside, kind, from, depth + 1,
                                    insideAThing || !single.isEmpty());
                        }
                    }
                }
            }
            default -> { }
        }
    }

    // Besides an identifier, a property called name marks a thing while things are known by their
    // names too (namesByResource): a product configuration with a name and no identifier is a
    // configuration, and the features listed inside it are not.
    private boolean marksAThing(String property) {
        return ResourceNames.looksLikeAnIdentifier(property)
                || settings.namesByResource()
                        && property.equalsIgnoreCase(ResourceNames.A_THINGS_NAME);
    }

    // Some APIs list their things by name alone: GET /products answering ["car", "bike"]. A thing
    // whose only property is name is offered where a product's name is asked for, as a product
    // written out in full would be, and never where an identifier is: name is not written like one.
    private void rememberTheNamedThing(JsonValue word, String kind, InteractionId from) {
        if (smallEnoughToSend(word)) {
            underTheKindOfThingTheyAre.remember(kind,
                    new JsonValue.JsonObject(Map.of(ResourceNames.A_THINGS_NAME, word)), from);
        }
    }

    private static boolean isStringOrNumber(JsonValue value) {
        return value instanceof JsonValue.JsonString || value instanceof JsonValue.JsonNumber;
    }

    private Optional<JsonValue> readable(HttpResponseRecord response) {
        return readable(response, settings.longestReplyRead());
    }

    /**
     * The body of a reply as JSON, or nothing when it is absent, empty, truncated, larger than
     * {@code longestReplyRead} bytes, not of a JSON media type, or not read by
     * {@link JsonText#readFromAnApi}.
     */
    static Optional<JsonValue> readable(HttpResponseRecord response, int longestReplyRead) {
        Payload body = response.body().orElse(null);
        if (body == null || body.truncated() || body.size() == 0
                || body.size() > longestReplyRead || !isJson(body.mediaType())) {
            return Optional.empty();
        }
        try {
            return Optional.of(
                    JsonText.readFromAnApi(new String(body.content(), StandardCharsets.UTF_8)));
        } catch (JsonException notReallyJson) {
            // ResponseSchemaOracle reports it; there is nothing here to record.
            return Optional.empty();
        }
    }

    // application/json, or a type with the +json suffix of RFC 6839, section 3.1.
    private static boolean isJson(String mediaType) {
        String announced = mediaType.toLowerCase(Locale.ROOT);
        int parameters = announced.indexOf(';');
        String type = (parameters < 0 ? announced : announced.substring(0, parameters)).trim();
        return type.equals("application/json") || type.endsWith("+json");
    }

    // The schema name of one returned object: for a reply that is a list of Owner, Owner.
    private Optional<String> responseItemShapeName(OperationId operation,
            HttpResponseRecord response) {
        Payload body = response.body().orElseThrow();
        return model.operation(operation)
                .flatMap(known -> known.responseFor(response.statusCode()))
                .flatMap(declared -> declared.schemaFor(body.mediaType()))
                .flatMap(schema -> nameOfOneThing(schema, 0));
    }

    private Optional<String> nameOfOneThing(CanonicalSchema schema, int hops) {
        if (hops > settings.asDeepAsAReplyIsRead()) {
            return Optional.empty();
        }
        if (schema instanceof ArraySchema list) {
            return nameOfOneThing(list.items(), hops + 1);
        }
        if (schema instanceof SchemaReference reference) {
            // A name that turns out to point at a list names the list, and what is worth keeping
            // is still the thing inside it.
            CanonicalSchema named = model.resolve(reference).orElse(null);
            return named instanceof ArraySchema list
                    ? nameOfOneThing(list.items(), hops + 1)
                    : Optional.of(reference.name());
        }
        return Optional.empty();
    }

    // Down to the depth limit only: a reply may nest deep enough to overflow the stack, and an Error
    // ends the delivery of events for the rest of the run.
    private void remember(JsonValue reply, Optional<String> shape, InteractionId from, int depth) {
        if (depth > settings.asDeepAsAReplyIsRead()) {
            return;
        }
        if (reply instanceof JsonValue.JsonArray list) {
            list.elements().forEach(element -> remember(element, shape, from, depth + 1));
            return;
        }
        if (reply instanceof JsonValue.JsonObject thing) {
            shape.ifPresent(named ->
                    underTheNameOfTheirShape.remember(named, thing, from));
            rememberNamedPieces(thing, new Learned(HeardIn.REPLY, Optional.empty(), from), 0);
        }
    }

    // A piece is kept whole, and its own pieces under their names: an address, and the town in it.
    // A null is not kept, and a piece no request asks for is still looked inside.
    private void rememberNamedPieces(JsonValue.JsonObject thing, Learned learned, int depth) {
        if (depth > settings.asDeepAsAReplyIsRead()) {
            return;
        }
        for (Map.Entry<String, JsonValue> piece : thing.members().entrySet()) {
            JsonValue value = piece.getValue();
            if (value instanceof JsonValue.JsonNull) {
                continue;
            }
            Set<String> askedAs = answeredBy.apply(piece.getKey());
            // Kept only when it could be sent, but looked inside either way: a reply's wrapper that
            // also carries a photo too large to send still carries the token next to it, and each
            // piece inside is measured on its own when it is kept.
            if (smallEnoughToSend(value)) {
                for (String name : askedAs) {
                    underTheirOwnNames.remember(name, value, piece.getKey(), learned);
                }
            }
            switch (value) {
                case JsonValue.JsonObject inside -> rememberNamedPieces(inside, learned, depth + 1);
                case JsonValue.JsonArray list -> {
                    for (JsonValue element : list.elements()) {
                        if (element instanceof JsonValue.JsonNull) {
                            continue;
                        }
                        // Under the name of the list it is in, which is the only name an element
                        // has - and is the name whatever fills one piece of a list asks under.
                        if (smallEnoughToSend(element)) {
                            for (String name : askedAs) {
                                underTheirOwnNames.remember(name, element, piece.getKey(), learned);
                            }
                        }
                        if (element instanceof JsonValue.JsonObject inside) {
                            rememberNamedPieces(inside, learned, depth + 1);
                        }
                    }
                }
                default -> { }
            }
        }
    }

    /** {@link #smallEnoughToSend(JsonValue, int)} with the settings' {@code longestValueKept}. */
    boolean smallEnoughToSend(JsonValue value) {
        return smallEnoughToSend(value, settings.longestValueKept());
    }

    /**
     * Whether every string in a value has a {@link String#length()} of at most
     * {@code longestValueKept}, and every number a precision plus absolute scale of at most that,
     * which is about how long {@link RequestBuilder} writes it in plain digits: {@code 1e-10000},
     * eight characters in JSON, counts 10,001. Objects and lists are judged by what they hold, at
     * any depth; null and booleans pass.
     */
    static boolean smallEnoughToSend(JsonValue value, int longestValueKept) {
        return switch (value) {
            case JsonValue.JsonString text -> text.value().length() <= longestValueKept;
            case JsonValue.JsonNumber number ->
                    number.value().precision() + Math.abs((long) number.value().scale())
                            <= longestValueKept;
            case JsonValue.JsonObject thing -> thing.members().values().stream()
                    .allMatch(inside -> smallEnoughToSend(inside, longestValueKept));
            case JsonValue.JsonArray list -> list.elements().stream()
                    .allMatch(inside -> smallEnoughToSend(inside, longestValueKept));
            // Nothing and true or false, neither of which has a size.
            case JsonValue.JsonNull ignored -> true;
            case JsonValue.JsonBoolean ignored -> true;
        };
    }

    /** Where a value was learned: in a reply, or in a request the API accepted. */
    enum HeardIn { REPLY, ACCEPTED_REQUEST }

    /**
     * Where the values of one exchange were learned; {@code sentTo} names the operation of an
     * accepted request.
     */
    record Learned(HeardIn heardIn, Optional<OperationId> sentTo, InteractionId from) {

        Learned {
            Objects.requireNonNull(heardIn, "heardIn");
            Objects.requireNonNull(sentTo, "sentTo");
            Objects.requireNonNull(from, "from");
        }
    }

    /**
     * One recorded value, the name it was heard under, and where it was learned. {@code sentTo}
     * names the operation an accepted request went to, which the value is not offered back to.
     */
    record Observation(JsonValue value, String heardAs, HeardIn heardIn,
            Optional<OperationId> sentTo, InteractionId from) {

        Observation {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(heardAs, "heardAs");
            Objects.requireNonNull(heardIn, "heardIn");
            Objects.requireNonNull(sentTo, "sentTo");
            Objects.requireNonNull(from, "from");
        }
    }

    /**
     * Values kept under their names, or under the names of their schemas, as a {@link Dictionary}.
     * Written on the thread that delivers events and read on the thread that builds requests.
     */
    static final class Remembered implements Dictionary {

        /** What a value is kept under, and so found by. */
        enum Under {
            /** The name of the property or parameter: a petId is a petId at any depth. */
            NAME,
            /** The name the document gives the schema of a whole object. */
            SHAPE
        }

        private final Under under;
        private final RecentByKey<Observation> byKey;

        Remembered(Under under, MemorySettings settings) {
            this.under = under;
            this.byKey = new RecentByKey<>(settings.mostNames(), settings.mostValuesUnderOneName(),
                    Observation::value);
        }

        void remember(String key, JsonValue value, InteractionId from) {
            remember(key, value, key, new Learned(HeardIn.REPLY, Optional.empty(), from));
        }

        void remember(String key, JsonValue value, String heardAs, Learned learned) {
            byKey.keep(key, new Observation(value, heardAs, learned.heardIn(), learned.sentTo(),
                    learned.from()));
        }

        /** The values recorded under the request's name, or its schema's name, the latest last. */
        List<Observation> observationsFor(ValueRequest request) {
            Objects.requireNonNull(request, "request");
            return keyFor(request).map(byKey::under).orElse(List.of());
        }

        private Optional<String> keyFor(ValueRequest request) {
            return switch (under) {
                case NAME -> Optional.of(request.name());
                case SHAPE -> request.shape();
            };
        }

        @Override
        public List<JsonValue> valuesFor(ValueRequest request) {
            return observationsFor(request).stream().map(Observation::value).toList();
        }

        @Override
        public String name() {
            return NAME;
        }

        /** How many different names or shapes are held. */
        int size() {
            return byKey.size();
        }

        @Override
        public String toString() {
            return "what this run has seen, by "
                    + under.name().toLowerCase(Locale.ROOT) + " (" + byKey.size() + " so far)";
        }
    }

    /**
     * Returned resources under the kind of thing each is, with only their strings and numbers,
     * which are what a path parameter takes. Bounded, written and read as {@link Remembered} is.
     */
    static final class Resources {

        private final RecentByKey<Observation> byKind;

        Resources(MemorySettings settings) {
            this.byKind = new RecentByKey<>(settings.mostNames(),
                    settings.mostValuesUnderOneName(), Observation::value);
        }

        void remember(String kind, JsonValue.JsonObject thing, InteractionId from) {
            byKind.keep(kind,
                    new Observation(thing, kind, HeardIn.REPLY, Optional.empty(), from));
        }

        /** The things of this kind, most recently seen last, each a {@code JsonObject}. */
        List<Observation> thingsOfKind(String kind) {
            return byKind.under(Objects.requireNonNull(kind, "kind"));
        }

        /** How many kinds of thing are held. */
        int size() {
            return byKind.size();
        }

        @Override
        public String toString() {
            return "what this run has seen, by the kind of thing (" + byKind.size() + " so far)";
        }
    }
}
