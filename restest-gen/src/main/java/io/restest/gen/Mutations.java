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

import io.restest.core.execution.BodyValue;
import io.restest.core.execution.Intent;
import io.restest.core.execution.Mutation;
import io.restest.core.execution.ParameterValue;
import io.restest.core.execution.TestCase;
import io.restest.core.execution.ValueOrigin;
import io.restest.core.gen.ValueRequest;
import io.restest.core.json.JsonText;
import io.restest.core.json.JsonValue;
import io.restest.core.model.ApiModel;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.ParameterLocation;
import io.restest.core.schema.AnySchema;
import io.restest.core.schema.ArraySchema;
import io.restest.core.schema.BooleanSchema;
import io.restest.core.schema.CanonicalSchema;
import io.restest.core.schema.ChoiceSchema;
import io.restest.core.schema.NothingSchema;
import io.restest.core.schema.NullSchema;
import io.restest.core.schema.NumberKind;
import io.restest.core.schema.NumberSchema;
import io.restest.core.schema.ObjectSchema;
import io.restest.core.schema.SchemaReference;
import io.restest.core.schema.StringSchema;
import io.restest.core.schema.UnsupportedSchema;
import io.restest.core.settings.GenerationSettings;
import io.restest.core.settings.MutationSettings;
import io.restest.gen.NumberWidths.Extreme;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.random.RandomGenerator;

/**
 * Makes a new request out of one the API accepted by changing one thing in it: one parameter, one
 * value inside a JSON body, or the body as a whole. Each kind of change is meant to break what the
 * document states, so the new request expects a refusal; its {@link Mutation} names the accepted
 * request and the change.
 *
 * <p>The kinds of change are the {@link Operator}s the settings leave on. A kind is drawn among
 * those with somewhere to go in the request, then a place for it. A path parameter is never left
 * out, moved or emptied; a header that {@link RequestBuilder} or the HTTP client may write is never
 * left out or moved; and a body sent as a form, or as text of its own, is not changed.
 */
final class Mutations {

    // Headers that RequestBuilder or the HTTP client may write on their own, in lower case: a
    // change that leaves one out or moves one might not reach the API.
    private static final Set<String> WRITTEN_BY_THE_CLIENT = Set.of("accept", "accept-encoding",
            "connection", "content-length", "content-type", "cookie", "host", "transfer-encoding",
            "user-agent");

    // Headers whose value the HTTP client may set from the body, in lower case: a change to one
    // might not reach the API.
    private static final Set<String> WRITTEN_OVER_BY_THE_CLIENT = Set.of("content-length",
            "content-type", "transfer-encoding");

    // Formats that no empty string satisfies.
    private static final Set<String> NEVER_EMPTY = Set.of("date-time", "date", "time", "duration",
            "email", "idn-email", "hostname", "idn-hostname", "ipv4", "ipv6", "uri", "url", "iri",
            "uuid");

    // A token of RFC 9110, section 5.6.2, which a header name is, and a cookie name by RFC 6265.
    private static final Pattern TOKEN = Pattern.compile("[!#$%&'*+\\-.^_`|~0-9A-Za-z]+");

    private static final List<CanonicalSchema> EVERY_KIND = List.of(StringSchema.of(),
            NumberSchema.of(NumberKind.INTEGER), NumberSchema.of(NumberKind.NUMBER),
            BooleanSchema.of(), ArraySchema.of(AnySchema.of()), ObjectSchema.of(Map.of()));

    private static final OperationId NO_OPERATION_IN_PARTICULAR = OperationId.of("any");

    private static final int QUOTED_AT_MOST = 40;

    private final ApiModel model;
    private final MutationSettings settings;
    private final GenerationSettings generation;
    private final RandomGenerator random;
    private final WrongValues wrongValues;
    // A number with as many digits as an oversized string, built on first use: it may be long.
    private BigDecimal farPast;

    /**
     * Changes accepted requests of this API.
     *
     * @param settings which kinds of change are on, and how long an oversized value is
     * @param generation how deep inside a body a change goes, and the longest string and list a
     *     change one past a maximum builds
     * @param awkward the values of {@link #awkwardValuesIn}, among which values of the wrong kind
     *     are drawn
     */
    Mutations(ApiModel model, MutationSettings settings, GenerationSettings generation,
            RandomGenerator random, List<JsonValue> awkward) {
        this.model = Objects.requireNonNull(model, "model");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.generation = Objects.requireNonNull(generation, "generation");
        this.random = Objects.requireNonNull(random, "random");
        this.wrongValues = new WrongValues(model, generation.hardNestingDepth(), awkward,
                settings.oversizedLength());
    }

    private BigDecimal farPast() {
        if (farPast == null) {
            farPast = NumberWidths.ofDigits(settings.oversizedLength());
        }
        return farPast;
    }

    /**
     * The values the dictionary named {@code fuzzing} holds for strings, integers, numbers,
     * booleans, arrays and objects, in that order, each once, {@code null} left out. Every other
     * dictionary is skipped: a person's holds values for the places of one API.
     */
    static List<JsonValue> awkwardValuesIn(List<Dictionary> dictionaries) {
        Set<JsonValue> found = new LinkedHashSet<>();
        for (Dictionary dictionary : dictionaries) {
            if (!FuzzingList.NAME.equals(dictionary.name())) {
                continue;
            }
            for (CanonicalSchema kind : EVERY_KIND) {
                for (JsonValue value : dictionary.valuesFor(ValueRequest.of(
                        NO_OPERATION_IN_PARTICULAR, "value", ParameterLocation.BODY, kind))) {
                    // Never null, which is a change of its own.
                    if (!(value instanceof JsonValue.JsonNull)) {
                        found.add(value);
                    }
                }
            }
        }
        return List.copyOf(found);
    }

    /** Whether {@link MutationSettings#violations()} and at least one kind of change are on. */
    static boolean anythingSwitchedOn(MutationSettings settings) {
        for (Operator operator : Operator.values()) {
            if (operator.isOn(settings)) {
                return true;
            }
        }
        return false;
    }

    /**
     * A request made by changing one thing in one the API accepted for this operation.
     *
     * @return nothing when no kind of change that is on can change the accepted request
     */
    Optional<TestCase> changeOneThingIn(Operation operation, AcceptedRequests.Accepted accepted) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(accepted, "accepted");
        if (!anythingSwitchedOn(settings)) {
            return Optional.empty();
        }
        List<Place> places = placesIn(operation, accepted.testCase());
        Map<Operator, List<Place>> possible = new EnumMap<>(Operator.class);
        for (Operator operator : Operator.values()) {
            if (!operator.isOn(settings)) {
                continue;
            }
            List<Place> where = new ArrayList<>();
            for (Place place : places) {
                if (applies(operator, place, operation)) {
                    where.add(place);
                }
            }
            if (!where.isEmpty()) {
                possible.put(operator, where);
            }
        }
        // A kind first, then a place, so that a kind that goes to many places does not crowd out
        // one with few. A place where the change turns out impossible is dropped and another
        // drawn.
        while (!possible.isEmpty()) {
            List<Operator> kinds = new ArrayList<>(possible.keySet());
            Operator operator = kinds.get(random.nextInt(kinds.size()));
            List<Place> where = possible.get(operator);
            Place place = where.remove(random.nextInt(where.size()));
            if (where.isEmpty()) {
                possible.remove(operator);
            }
            Optional<TestCase> changed = edit(operator, place, operation)
                    .flatMap(edit -> applied(edit, operator, place, operation, accepted));
            if (changed.isPresent()) {
                return changed;
            }
        }
        return Optional.empty();
    }

    private List<Place> placesIn(Operation operation, TestCase testCase) {
        List<Place> places = new ArrayList<>();
        for (ParameterValue given : testCase.parameterValues()) {
            operation.parameter(given.name(), given.location()).ifPresent(declared ->
                    places.add(new Place(given.location(), given.name(), List.of(),
                            declared.schema(), resolved(declared.schema()), given.value(),
                            declared.required())));
        }
        testCase.body()
                .filter(body -> !RequestBuilder.isForm(body.mediaType())
                        && body.sentAs().isEmpty())
                .ifPresent(body -> operation.requestBody().ifPresent(declared ->
                        declared.schemaFor(body.mediaType()).ifPresent(schema -> {
                            places.add(new Place(ParameterLocation.BODY, ValueRequest.THE_BODY,
                                    List.of(), schema, resolved(schema), body.value(),
                                    declared.required()));
                            addPlacesInside(body.value(), schema, List.of(),
                                    ValueRequest.THE_BODY, 0, places);
                        })));
        return places;
    }

    // Each declared property of an object, and one element of a list drawn at random, since all
    // its elements share one shape. A property the API only returns is skipped, as a request does
    // not carry it; a choice of shapes, or a shape that allows anything, is not entered.
    private void addPlacesInside(JsonValue value, CanonicalSchema declared, List<Object> segments,
            String path, int depth, List<Place> into) {
        if (depth >= generation.hardNestingDepth()) {
            return;
        }
        CanonicalSchema shape = resolved(declared);
        if (shape instanceof ObjectSchema object && value instanceof JsonValue.JsonObject thing) {
            thing.members().forEach((name, member) -> {
                CanonicalSchema property = object.properties().get(name);
                if (property == null || Shapes.onlyEverReturned(model, property, hops())) {
                    return;
                }
                List<Object> down = followedBy(segments, name);
                String there = path + ValueRequest.PATH_SEPARATOR + name;
                into.add(new Place(ParameterLocation.BODY, there, down, property,
                        resolved(property), member, object.required().contains(name)));
                addPlacesInside(member, property, down, there, depth + 1, into);
            });
        } else if (shape instanceof ArraySchema list && value instanceof JsonValue.JsonArray elements
                && !elements.elements().isEmpty()) {
            int at = random.nextInt(elements.elements().size());
            List<Object> down = followedBy(segments, at);
            String there = path + ValueRequest.EVERY_ELEMENT;
            JsonValue element = elements.elements().get(at);
            into.add(new Place(ParameterLocation.BODY, there, down, list.items(),
                    resolved(list.items()), element, false));
            addPlacesInside(element, list.items(), down, there, depth + 1, into);
        }
    }

    // Asked of each switched-on kind of change at each place: it may list what a change would draw
    // from, but builds no change.
    private boolean applies(Operator operator, Place place, Operation operation) {
        if (!operator.goesTo(place) || clientOverwritesHeader(place)) {
            return false;
        }
        if (operator.judgesTheShape() && !understood(place.shape())) {
            return false;
        }
        return switch (operator) {
            case DROP_REQUIRED -> place.required() && (place.inTheBody()
                    ? place.segments().getLast() instanceof String
                    : canOmitOrMove(place));
            case WRONG_LOCATION -> !place.inTheBody() && place.required()
                    && canOmitOrMove(place) && !destinations(place, operation).isEmpty();
            case WRONG_TYPE -> place.inTheBody()
                    ? !wrongValues.kindsItIsNot(place.declared()).isEmpty()
                    : !wrongValues.wordsItIsNot(place.shape(), place.location()).isEmpty();
            case OUTSIDE_A_BOUND -> !stepsPastALimit(place).isEmpty();
            case BREAK_AN_ENUMERATION -> !acceptedList(place).isEmpty();
            case BREAK_A_PATTERN -> place.shape() instanceof StringSchema text
                    && text.pattern().isPresent() && place.value() instanceof JsonValue.JsonString;
            case BREAK_A_FORMAT -> !WrongValues.notQuite(place.shape(), place.value(),
                    acceptedList(place)).isEmpty();
            case SEND_NULL -> place.inTheBody() && !(place.value() instanceof JsonValue.JsonNull)
                    && !mayBeNull(place);
            case SEND_EMPTY -> canBeEmptied(place) && emptyIsForbidden(place);
            case OVERSIZE -> statedMost(place).filter(most -> most < oversized(place)).isPresent();
            case WRONG_ROOT -> !BodyBreakage.rootsItIsNot(place.value(), place.declared(), model,
                    hops()).isEmpty();
            case EMPTY_BODY -> place.required();
            case NOT_JSON -> true;
            case WRONG_CONTENT_TYPE -> !BodyBreakage.otherMediaTypes(operation).isEmpty();
            case BEYOND_ITS_WIDTH -> !beyondItsWidth(place).isEmpty();
        };
    }

    // Empty when applies() let the change through and the place still has nothing to send: no
    // value off the list, no variation the pattern refuses, no text that is not JSON.
    private Optional<Edit> edit(Operator operator, Place place, Operation operation) {
        return switch (operator) {
            case DROP_REQUIRED -> Optional.of(new Edit.Remove("left out the required "
                    + place.described()));
            case WRONG_LOCATION -> {
                List<ParameterLocation> to = destinations(place, operation);
                ParameterLocation chosen = to.get(random.nextInt(to.size()));
                yield Optional.of(new Edit.Move(chosen, "moved the required " + place.described()
                        + " to " + where(chosen)));
            }
            case WRONG_TYPE -> {
                JsonValue with;
                List<JsonValue> kinds = place.inTheBody()
                        ? wrongValues.kindsItIsNot(place.declared())
                        : wrongValues.wordsItIsNot(place.shape(), place.location());
                with = kinds.get(random.nextInt(kinds.size()));
                yield Optional.of(new Edit.Replace(with, "sent " + quoted(with) + " for "
                        + place.described() + ", declared as " + kindOf(place.shape())));
            }
            case OUTSIDE_A_BOUND -> {
                List<Function<Place, Edit.Replace>> ways = stepsPastALimit(place);
                yield Optional.of(ways.get(random.nextInt(ways.size())).apply(place));
            }
            case BREAK_AN_ENUMERATION -> outsideTheList(place).map(with -> new Edit.Replace(with,
                    "sent " + quoted(with) + " for " + place.described()
                            + ", which is not on its list of accepted values"));
            case BREAK_A_PATTERN -> WrongValues.refusedByThePattern(place.shape(), place.value())
                    .map(with -> new Edit.Replace(with, "sent " + quoted(with) + " for "
                            + place.described() + ", which its pattern "
                            + ((StringSchema) place.shape()).pattern().orElseThrow()
                            + " refuses"));
            case BREAK_A_FORMAT -> {
                List<String> words = WrongValues.notQuite(place.shape(), place.value(),
                        acceptedList(place));
                JsonValue with = JsonValue.of(words.get(random.nextInt(words.size())));
                yield Optional.of(new Edit.Replace(with, "sent " + quoted(with) + " for "
                        + place.described() + ", which is not a valid "
                        + WrongValues.formatOf(place.shape()).orElseThrow()));
            }
            case SEND_NULL -> Optional.of(new Edit.Replace(JsonValue.NULL, "sent null for "
                    + place.described() + ", which may not be null"));
            case SEND_EMPTY -> emptyOfItsKind(place).map(with -> new Edit.Replace(with,
                    "sent " + emptiness(with) + " for " + place.described()
                            + ", which may not be empty"));
            case OVERSIZE -> Optional.of(new Edit.Replace(oversizedValue(place), "sent "
                    + size(place, oversized(place)) + " for " + place.described()
                    + ", where the most allowed is " + statedMost(place).orElseThrow()));
            case WRONG_ROOT -> {
                List<JsonValue> roots = BodyBreakage.rootsItIsNot(place.value(), place.declared(),
                        model, hops());
                JsonValue with = roots.get(random.nextInt(roots.size()));
                yield Optional.of(new Edit.Replace(with, "sent " + quoted(with) + " as the body, "
                        + "declared as " + kindOf(place.shape())));
            }
            case EMPTY_BODY -> Optional.of(new Edit.Rewrite("", "sent a body of no bytes at all, "
                    + "where a body is required"));
            case NOT_JSON -> {
                List<Edit.Rewrite> ways = notJsonRewrites(place);
                yield ways.isEmpty()
                        ? Optional.empty() : Optional.of(ways.get(random.nextInt(ways.size())));
            }
            case WRONG_CONTENT_TYPE -> {
                List<String> others = BodyBreakage.otherMediaTypes(operation);
                String chosen = others.get(random.nextInt(others.size()));
                yield Optional.of(new Edit.Relabel(chosen, "sent the body as it was under the "
                        + "media type " + chosen + ", which the description does not offer for it"));
            }
            case BEYOND_ITS_WIDTH -> {
                List<Extreme> beyond = beyondItsWidth(place);
                Extreme chosen = beyond.get(random.nextInt(beyond.size()));
                String digits = chosen.value().abs().toPlainString();
                yield Optional.of(new Edit.Replace(JsonValue.of(chosen.value()), "sent "
                        + (digits.length() <= QUOTED_AT_MOST ? chosen.value().toPlainString()
                                : "a number " + digits.length() + " digits long")
                        + " for " + place.described() + ", " + chosen.what()));
            }
        };
    }

    // The ways BodyBreakage.notJson lists, as edits and in its order, which the draw picks from.
    private static List<Edit.Rewrite> notJsonRewrites(Place place) {
        return BodyBreakage.notJson(place.value()).stream()
                .map(way -> new Edit.Rewrite(way.text(), way.description()))
                .toList();
    }

    // Nothing when the change would leave the request as it was, or its value cannot be sent
    // where it goes.
    private Optional<TestCase> applied(Edit edit, Operator operator, Place place,
            Operation operation, AcceptedRequests.Accepted accepted) {
        TestCase base = accepted.testCase();
        List<ParameterValue> values = new ArrayList<>(base.parameterValues());
        Optional<BodyValue> body = base.body();
        if (place.inTheBody()) {
            BodyValue was = body.orElseThrow();
            BodyValue changed = switch (edit) {
                case Edit.Replace replace -> new BodyValue(was.mediaType(),
                        Shapes.replaced(was.value(), place.segments(), replace.with()), was.origin());
                case Edit.Remove ignored -> new BodyValue(was.mediaType(),
                        Shapes.removed(was.value(), place.segments()), was.origin());
                case Edit.Move ignored -> was;
                case Edit.Rewrite rewrite -> was.withTextSent(was.mediaType(), rewrite.text());
                // The value as JSON text, so that only the media type changes: under a form's
                // media type, the value itself would be sent as the fields of a form.
                case Edit.Relabel relabel -> was.withTextSent(relabel.mediaType(),
                        JsonText.write(was.value()));
            };
            if (changed.equals(was)) {
                return Optional.empty();
            }
            body = Optional.of(changed);
        } else {
            int at = indexOf(values, place);
            ParameterValue was = values.get(at);
            switch (edit) {
                case Edit.Replace replace -> {
                    if (replace.with().equals(was.value())
                            || !RequestBuilder.canBeSentFrom(replace.with(), place.location())) {
                        return Optional.empty();
                    }
                    values.set(at, ParameterValue.of(was.name(), was.location(), replace.with(),
                            new ValueOrigin.Generated(operator.written())));
                }
                case Edit.Remove ignored -> values.remove(at);
                case Edit.Move move -> values.set(at, ParameterValue.of(was.name(), move.to(),
                        was.value(), was.origin()));
                case Edit.Rewrite ignored -> throw new IllegalStateException("only a body is "
                        + "sent as text of its own");
                case Edit.Relabel ignored -> throw new IllegalStateException("only a body has "
                        + "a media type");
            }
        }
        Mutation mutation = new Mutation(accepted.from(), operator.written(), place.location(),
                place.path(), edit.description());
        // A refusal: each kind of change is meant to break what the document states.
        return Optional.of(TestCase.changed(operation.id(), values, body, Intent.REFUSAL_EXPECTED,
                mutation));
    }

    private static int indexOf(List<ParameterValue> values, Place place) {
        for (int at = 0; at < values.size(); at++) {
            ParameterValue value = values.get(at);
            if (value.location() == place.location() && value.name().equals(place.path())) {
                return at;
            }
        }
        throw new IllegalStateException("the place " + place.path() + " was found in this request "
                + "and is no longer in it");
    }

    // Not a path parameter, which is part of the address, nor a header of WRITTEN_BY_THE_CLIENT.
    private static boolean canOmitOrMove(Place place) {
        return switch (place.location()) {
            case QUERY, COOKIE -> true;
            case HEADER -> !writtenByTheClient(place.path());
            case PATH, BODY -> false;
        };
    }

    // The query, a header or a cookie, other than where the parameter is, that the operation
    // declares nothing of its name in, that its name and value can travel in, and not a header of
    // WRITTEN_BY_THE_CLIENT.
    private static List<ParameterLocation> destinations(Place place, Operation operation) {
        List<ParameterLocation> to = new ArrayList<>();
        for (ParameterLocation location : List.of(ParameterLocation.QUERY,
                ParameterLocation.HEADER, ParameterLocation.COOKIE)) {
            if (location == place.location()) {
                continue;
            }
            boolean taken = operation.parameters(location).stream().anyMatch(declared ->
                    location == ParameterLocation.HEADER
                            ? declared.name().equalsIgnoreCase(place.path())
                            : declared.name().equals(place.path()));
            boolean nameTravels = location == ParameterLocation.QUERY
                    || TOKEN.matcher(place.path()).matches();
            boolean clientsOwn = location == ParameterLocation.HEADER
                    && writtenByTheClient(place.path());
            if (!taken && nameTravels && !clientsOwn
                    && RequestBuilder.canBeSentFrom(place.value(), location)) {
                to.add(location);
            }
        }
        return to;
    }

    private static boolean writtenByTheClient(String header) {
        return WRITTEN_BY_THE_CLIENT.contains(header.toLowerCase(Locale.ROOT));
    }

    private static boolean clientOverwritesHeader(Place place) {
        return place.location() == ParameterLocation.HEADER
                && WRITTEN_OVER_BY_THE_CLIENT.contains(place.path().toLowerCase(Locale.ROOT));
    }

    private static String where(ParameterLocation location) {
        return switch (location) {
            case QUERY -> "the query string";
            case HEADER -> "a header";
            case COOKIE -> "a cookie";
            case PATH -> "the path";
            case BODY -> "the body";
        };
    }

    private static String kindOf(CanonicalSchema shape) {
        return switch (shape) {
            case StringSchema ignored -> "a word";
            case NumberSchema number when number.kind() == NumberKind.INTEGER -> "a whole number";
            case NumberSchema ignored -> "a number";
            case BooleanSchema ignored -> "true or false";
            case ArraySchema ignored -> "a list";
            case ObjectSchema ignored -> "an object";
            case ChoiceSchema ignored -> "one of several shapes";
            case AnySchema ignored -> "something else";
            case NothingSchema ignored -> "something else";
            case NullSchema ignored -> "something else";
            case SchemaReference ignored -> "something else";
            case UnsupportedSchema ignored -> "something else";
        };
    }

    // Each way builds its value only once drawn.
    private List<Function<Place, Edit.Replace>> stepsPastALimit(Place place) {
        List<Function<Place, Edit.Replace>> ways = new ArrayList<>();
        switch (place.shape()) {
            case NumberSchema number when place.value() instanceof JsonValue.JsonNumber -> {
                number.minimum().ifPresent(least -> ways.add(here -> number(here,
                        least.subtract(BigDecimal.ONE), "one below the smallest allowed, "
                                + least.toPlainString())));
                number.exclusiveMinimum().ifPresent(bound -> ways.add(here -> number(here, bound,
                        "which the description rules out as the smallest")));
                number.maximum().ifPresent(most -> ways.add(here -> number(here,
                        most.add(BigDecimal.ONE), "one above the largest allowed, "
                                + most.toPlainString())));
                number.exclusiveMaximum().ifPresent(bound -> ways.add(here -> number(here, bound,
                        "which the description rules out as the largest")));
            }
            case StringSchema text when place.value() instanceof JsonValue.JsonString word -> {
                int length = word.value().codePointCount(0, word.value().length());
                text.minLength().filter(least -> least >= 1 && least - 1 < length)
                        .ifPresent(least -> ways.add(here -> new Edit.Replace(
                                JsonValue.of(lengthened(word.value(), least - 1)), "sent "
                                        + characters(least - 1) + " for " + here.described()
                                        + ", one fewer than the fewest allowed, " + least)));
                text.maxLength().filter(most -> most < generation.longestString())
                        .ifPresent(most -> ways.add(here -> new Edit.Replace(
                                JsonValue.of(lengthened(word.value(), most + 1)), "sent "
                                        + characters(most + 1) + " for " + here.described()
                                        + ", one more than the most allowed, " + most)));
            }
            case ArraySchema list when place.value() instanceof JsonValue.JsonArray elements -> {
                int size = elements.elements().size();
                // Outside a body an empty list is written as an empty string or not at all, which
                // is not one item too few.
                list.minItems().filter(least -> least >= 1 && least - 1 < size
                                && (least > 1 || place.inTheBody()))
                        .ifPresent(least -> ways.add(here -> new Edit.Replace(
                                JsonValue.array(elements.elements().subList(0, least - 1)),
                                "sent " + items(least - 1) + " for " + here.described()
                                        + ", one fewer than the fewest allowed, " + least)));
                // Repeating a list's own items is how one more is added, and where the items must
                // all differ that would break a second rule besides the one being stepped past.
                list.maxItems().filter(most -> most < generation.mostItems() && size > 0
                                && !list.uniqueItems())
                        .ifPresent(most -> ways.add(here -> new Edit.Replace(
                                repeated(elements, most + 1), "sent " + items(most + 1) + " for "
                                        + here.described() + ", one more than the most allowed, "
                                        + most)));
            }
            default -> {
                // Only a number, a word and a list have a limit to step past.
            }
        }
        return ways;
    }

    private static Edit.Replace number(Place place, BigDecimal value, String why) {
        JsonValue with = JsonValue.of(value);
        return new Edit.Replace(with, "sent " + value.toPlainString() + " for "
                + place.described() + ", " + why);
    }

    // The enumeration stated where the shape is used, or else the one of the shape itself.
    private static List<JsonValue> acceptedList(Place place) {
        List<JsonValue> stated = place.declared().metadata().enumeration();
        return stated.isEmpty() ? place.shape().metadata().enumeration() : stated;
    }

    // For strings, the first with its case inverted, which a comparison that ignores case lets
    // through, or with an X appended; for numbers, one above the largest; for one boolean, the
    // other.
    private Optional<JsonValue> outsideTheList(Place place) {
        List<JsonValue> list = acceptedList(place);
        if (list.isEmpty()) {
            return Optional.empty();
        }
        if (list.stream().allMatch(JsonValue.JsonString.class::isInstance)) {
            String first = ((JsonValue.JsonString) list.get(0)).value();
            List<JsonValue> candidates = new ArrayList<>();
            for (String candidate : List.of(caseTurnedRound(first), first + "X")) {
                JsonValue value = JsonValue.of(candidate);
                if (!list.contains(value) && !candidates.contains(value)) {
                    candidates.add(value);
                }
            }
            return candidates.isEmpty()
                    ? Optional.empty()
                    : Optional.of(candidates.get(random.nextInt(candidates.size())));
        }
        if (list.stream().allMatch(JsonValue.JsonNumber.class::isInstance)) {
            BigDecimal largest = list.stream()
                    .map(value -> ((JsonValue.JsonNumber) value).value())
                    .reduce(BigDecimal::max).orElseThrow();
            return Optional.of(JsonValue.of(largest.add(BigDecimal.ONE)));
        }
        if (list.size() == 1 && list.get(0) instanceof JsonValue.JsonBoolean only) {
            return Optional.of(JsonValue.of(!only.value()));
        }
        return Optional.empty();
    }

    private static String caseTurnedRound(String word) {
        StringBuilder turned = new StringBuilder(word.length());
        word.codePoints().forEach(point -> turned.appendCodePoint(Character.isUpperCase(point)
                ? Character.toLowerCase(point) : Character.toUpperCase(point)));
        return turned.toString();
    }

    // Nullable on the shape where it is used, on the one a reference names, or on any alternative
    // of a choice.
    private boolean mayBeNull(Place place) {
        return mayBeNull(place.declared(), 0);
    }

    private boolean mayBeNull(CanonicalSchema shape, int depth) {
        if (depth > hops()) {
            // References followed past hops, as round a circle, have not said null is refused.
            return true;
        }
        if (shape.metadata().nullable()) {
            return true;
        }
        return switch (shape) {
            case NullSchema ignored -> true;
            case AnySchema ignored -> true;
            case ChoiceSchema choice -> choice.alternatives().stream()
                    .anyMatch(alternative -> mayBeNull(alternative, depth + 1));
            case SchemaReference reference -> model.resolve(reference)
                    .map(named -> mayBeNull(named, depth + 1)).orElse(true);
            case ArraySchema ignored -> false;
            case BooleanSchema ignored -> false;
            case NothingSchema ignored -> false;
            case NumberSchema ignored -> false;
            case ObjectSchema ignored -> false;
            case StringSchema ignored -> false;
            case UnsupportedSchema ignored -> false;
        };
    }

    // Not in the path, which is part of the address, nor a value already empty. Outside a body,
    // an empty list or object would be written as an empty string or not at all, so only a
    // string, a number or a boolean is emptied there.
    private static boolean canBeEmptied(Place place) {
        if (place.location() == ParameterLocation.PATH || isEmpty(place.value())) {
            return false;
        }
        return emptyOfItsKind(place).isPresent();
    }

    private static Optional<JsonValue> emptyOfItsKind(Place place) {
        return switch (place.shape()) {
            case StringSchema ignored -> Optional.of(JsonValue.of(""));
            case NumberSchema ignored when !place.inTheBody() -> Optional.of(JsonValue.of(""));
            case BooleanSchema ignored when !place.inTheBody() -> Optional.of(JsonValue.of(""));
            case ArraySchema ignored when place.inTheBody() ->
                    Optional.of(JsonValue.array(List.of()));
            case ObjectSchema ignored when place.inTheBody() ->
                    Optional.of(JsonValue.object(Map.of()));
            // Only these five kinds have an empty value, each where it can be sent.
            default -> Optional.empty();
        };
    }

    private static boolean isEmpty(JsonValue value) {
        return switch (value) {
            case JsonValue.JsonString word -> word.value().isEmpty();
            case JsonValue.JsonArray list -> list.elements().isEmpty();
            case JsonValue.JsonObject object -> object.members().isEmpty();
            default -> false;
        };
    }

    // A minimum length, a pattern or an enumeration that refuses "", or a format of NEVER_EMPTY;
    // a minimum of items; a minimum of properties, or a required one a request carries; and any
    // number or boolean, which "" is not.
    private boolean emptyIsForbidden(Place place) {
        return switch (place.shape()) {
            case StringSchema text -> text.minLength().filter(least -> least >= 1).isPresent()
                    || (text.pattern().isPresent() && !MatchingStrings.allows(text.pattern(), ""))
                    || (!acceptedList(place).isEmpty()
                            && !acceptedList(place).contains(JsonValue.of("")))
                    || text.format().filter(NEVER_EMPTY::contains).isPresent();
            case ArraySchema list -> list.minItems().filter(least -> least >= 1).isPresent();
            case ObjectSchema object -> object.minProperties().filter(least -> least >= 1)
                    .isPresent()
                    || object.required().stream().anyMatch(name -> object.property(name)
                            .filter(property -> !Shapes.onlyEverReturned(model, property, hops()))
                            .isPresent());
            case NumberSchema ignored -> true;
            case BooleanSchema ignored -> true;
            // Only a word, a list, an object, a number or a boolean can refuse an empty value.
            default -> false;
        };
    }

    private static String emptiness(JsonValue empty) {
        return switch (empty) {
            case JsonValue.JsonArray ignored -> "an empty list";
            case JsonValue.JsonObject ignored -> "an empty object";
            default -> "an empty word";
        };
    }

    private static Optional<Integer> statedMost(Place place) {
        return switch (place.shape()) {
            case StringSchema text when place.value() instanceof JsonValue.JsonString ->
                    text.maxLength();
            case ArraySchema list when place.value() instanceof JsonValue.JsonArray elements
                    && !elements.elements().isEmpty() && !list.uniqueItems() -> list.maxItems();
            // Only a word and a list are oversized, each when it holds a value of its kind.
            default -> Optional.empty();
        };
    }

    private int oversized(Place place) {
        return place.shape() instanceof ArraySchema
                ? settings.oversizedItems() : settings.oversizedLength();
    }

    private JsonValue oversizedValue(Place place) {
        return switch (place.value()) {
            case JsonValue.JsonArray elements -> repeated(elements, settings.oversizedItems());
            case JsonValue.JsonString word ->
                    JsonValue.of(lengthened(word.value(), settings.oversizedLength()));
            default -> throw new IllegalStateException("only a word or a list is made too long");
        };
    }

    private static String size(Place place, int howMany) {
        return place.shape() instanceof ArraySchema ? items(howMany) : characters(howMany);
    }

    private List<Extreme> beyondItsWidth(Place place) {
        if (!(place.shape() instanceof NumberSchema number)
                || !(place.value() instanceof JsonValue.JsonNumber)) {
            return List.of();
        }
        return NumberWidths.beyondTheWidth(number, acceptedList(place), place.inTheBody(),
                this::farPast);
    }

    // Cut or padded to this many code points, padded with its last one, or with 'a' when empty.
    private static String lengthened(String word, int length) {
        int[] points = word.codePoints().toArray();
        int filler = points.length == 0 ? 'a' : points[points.length - 1];
        StringBuilder built = new StringBuilder(length);
        for (int at = 0; at < length; at++) {
            built.appendCodePoint(at < points.length ? points[at] : filler);
        }
        return built.toString();
    }

    private static JsonValue repeated(JsonValue.JsonArray elements, int howMany) {
        List<JsonValue> built = new ArrayList<>(howMany);
        for (int at = 0; at < howMany; at++) {
            built.add(elements.elements().get(at % elements.elements().size()));
        }
        return JsonValue.array(built);
    }

    private static String characters(int howMany) {
        return howMany + (howMany == 1 ? " character" : " characters");
    }

    private static String items(int howMany) {
        return howMany + (howMany == 1 ? " item" : " items");
    }

    // Cut by code points, so never inside a surrogate pair, which would leave half a character.
    private static String quoted(JsonValue value) {
        String written = JsonText.write(value);
        return written.codePointCount(0, written.length()) <= QUOTED_AT_MOST
                ? written
                : written.substring(0, written.offsetByCodePoints(0, QUOTED_AT_MOST)) + "...";
    }

    // False for a shape that could not be read, one that allows no value, and a reference that
    // Shapes.resolved could not follow: pointing at nothing, or followed past hops, as round a
    // circle.
    private static boolean understood(CanonicalSchema shape) {
        return !(shape instanceof UnsupportedSchema) && !(shape instanceof NothingSchema)
                && !(shape instanceof SchemaReference);
    }

    private CanonicalSchema resolved(CanonicalSchema schema) {
        return Shapes.resolved(model, schema, hops());
    }

    private int hops() {
        return generation.hardNestingDepth();
    }

    private static List<Object> followedBy(List<Object> segments, Object segment) {
        List<Object> down = new ArrayList<>(segments);
        down.add(segment);
        return List.copyOf(down);
    }

    // path: a parameter's name, or the path into the body a Mutation records; segments: that
    // path as property names and list positions, empty outside a body; declared: the shape
    // where the value is used, maybe a reference; shape: declared, resolved.
    private record Place(ParameterLocation location, String path, List<Object> segments,
            CanonicalSchema declared, CanonicalSchema shape, JsonValue value, boolean required) {

        boolean inTheBody() {
            return location == ParameterLocation.BODY;
        }

        boolean isTheBody() {
            return inTheBody() && segments.isEmpty();
        }

        String described() {
            if (isTheBody()) {
                return "the body";
            }
            return switch (location) {
                case QUERY -> "query parameter '" + path + "'";
                case HEADER -> "header '" + path + "'";
                case COOKIE -> "cookie '" + path + "'";
                case PATH -> "path parameter '" + path + "'";
                case BODY -> path;
            };
        }
    }

    // What a change does to the value at its place.
    private sealed interface Edit {

        String description();

        /** Sends something else there. */
        record Replace(JsonValue with, String description) implements Edit {
        }

        /** Sends nothing there at all. */
        record Remove(String description) implements Edit {
        }

        /** Sends the same value somewhere else. */
        record Move(ParameterLocation to, String description) implements Edit {
        }

        /** Sends the body as this exact text instead of its value written out. */
        record Rewrite(String text, String description) implements Edit {
        }

        /** Sends the body as it was, under another media type. */
        record Relabel(String mediaType, String description) implements Edit {
        }
    }

    /**
     * The kinds of change, each with its name as a setting, where in a request it goes, and whether
     * it judges the shape.
     */
    enum Operator {

        DROP_REQUIRED("dropRequired", Reach.ONE_VALUE, false, MutationSettings::dropRequired),
        WRONG_LOCATION("wrongLocation", Reach.ONE_VALUE, true, MutationSettings::wrongLocation),
        WRONG_TYPE("wrongType", Reach.ONE_VALUE, true, MutationSettings::wrongType),
        OUTSIDE_A_BOUND("outsideABound", Reach.ONE_VALUE, true, MutationSettings::outsideABound),
        BREAK_AN_ENUMERATION("breakAnEnumeration", Reach.ONE_VALUE, true,
                MutationSettings::breakAnEnumeration),
        BREAK_A_PATTERN("breakAPattern", Reach.ONE_VALUE, true, MutationSettings::breakAPattern),
        BREAK_A_FORMAT("breakAFormat", Reach.ONE_VALUE, true, MutationSettings::breakAFormat),
        SEND_NULL("sendNull", Reach.ONE_VALUE, true, MutationSettings::sendNull),
        SEND_EMPTY("sendEmpty", Reach.ONE_VALUE, true, MutationSettings::sendEmpty),
        OVERSIZE("oversize", Reach.ONE_VALUE, true, MutationSettings::oversize),
        WRONG_ROOT("wrongRoot", Reach.THE_WHOLE_BODY, true, MutationSettings::wrongRoot),
        EMPTY_BODY("emptyBody", Reach.THE_WHOLE_BODY, false, MutationSettings::emptyBody),
        NOT_JSON("notJson", Reach.THE_WHOLE_BODY, false, MutationSettings::notJson),
        WRONG_CONTENT_TYPE("wrongContentType", Reach.THE_WHOLE_BODY, false,
                MutationSettings::wrongContentType),
        BEYOND_ITS_WIDTH("beyondItsWidth", Reach.ANY_NUMBER, true,
                MutationSettings::beyondItsWidth);

        private final String written;
        private final Reach reach;
        private final boolean judgesTheShape;
        private final Predicate<MutationSettings> isSwitchedOn;

        Operator(String written, Reach reach, boolean judgesTheShape,
                Predicate<MutationSettings> isSwitchedOn) {
            this.written = written;
            this.reach = reach;
            this.judgesTheShape = judgesTheShape;
            this.isSwitchedOn = isSwitchedOn;
        }

        /** Its name, as a setting, and as a change records what kind it was. */
        String written() {
            return written;
        }

        /** Whether it may go to this place at all, before asking whether it has anything to do. */
        boolean goesTo(Place place) {
            return switch (reach) {
                case ONE_VALUE -> !place.isTheBody();
                case THE_WHOLE_BODY -> place.isTheBody();
                case ANY_NUMBER -> true;
            };
        }

        /**
         * Whether it needs a shape to judge by, so that it skips a place whose shape is not
         * understood. Leaving a value out, an empty body, text that is not JSON and another media
         * type need none.
         */
        boolean judgesTheShape() {
            return judgesTheShape;
        }

        /** Whether it is switched on, and changes to accepted requests are switched on at all. */
        boolean isOn(MutationSettings settings) {
            return settings.violations() && isSwitchedOn.test(settings);
        }
    }

    // Where a kind of change goes: one value and never the whole body, the whole body only, or
    // either.
    private enum Reach {
        ONE_VALUE,
        THE_WHOLE_BODY,
        ANY_NUMBER
    }
}
