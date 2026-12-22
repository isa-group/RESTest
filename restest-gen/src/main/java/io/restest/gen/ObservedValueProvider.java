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

import io.restest.core.execution.InteractionId;
import io.restest.core.execution.ValueOrigin;
import io.restest.core.gen.GeneratedValue;
import io.restest.core.gen.ValueProvider;
import io.restest.core.gen.ValueRequest;
import io.restest.core.json.JsonText;
import io.restest.core.json.JsonValue;
import io.restest.core.model.ApiModel;
import io.restest.core.model.ParameterLocation;
import io.restest.core.schema.AnySchema;
import io.restest.core.schema.ArraySchema;
import io.restest.core.schema.CanonicalSchema;
import io.restest.core.schema.ChoiceSchema;
import io.restest.core.schema.NumberSchema;
import io.restest.core.schema.ObjectSchema;
import io.restest.core.schema.StringSchema;
import io.restest.core.settings.GenerationSettings;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * Offers values that {@link ObservedValues} recorded from earlier replies and accepted requests.
 *
 * <p>For an object whose shape the document names, it first offers one the API returned under
 * that name, cut down to what the operation accepts, with one single value inside it replaced when
 * the strategy offers a different one. Otherwise it offers a value recorded under the requested
 * name and, for a whole path parameter while {@code memory.identifiersByResource} is on, an
 * identifier or name of a returned resource of the kind the path or the parameter names. A
 * recorded single value, alone or inside an object, is offered only when its JSON type, its
 * enumeration and its string length fit the schema declared for it. Each value names the
 * interaction it came from.
 */
public final class ObservedValueProvider implements ValueProvider {

    private final ApiModel model;
    private final ObservedValues seen;
    private final RandomGenerator random;
    private final ValueProvider fillsTheChangedValue;
    private final int changedValueAttempts;

    /**
     * Uses the default number of attempts at a replacement value.
     *
     * @param fillsTheChangedValue supplies the replacement value inside a recorded object, or
     *     {@code null} to offer recorded objects unchanged
     */
    public ObservedValueProvider(ApiModel model, ObservedValues seen, RandomGenerator random,
            ValueProvider fillsTheChangedValue) {
        this(model, seen, random, fillsTheChangedValue,
                GenerationSettings.defaults().changedValueAttempts());
    }

    /**
     * Asks for a replacement up to {@code changedValueAttempts} times for one value of a recorded
     * object before trying the next value.
     *
     * @throws IllegalArgumentException if {@code changedValueAttempts} is less than 1
     */
    public ObservedValueProvider(ApiModel model, ObservedValues seen, RandomGenerator random,
            ValueProvider fillsTheChangedValue, int changedValueAttempts) {
        this.model = Objects.requireNonNull(model, "model");
        this.seen = Objects.requireNonNull(seen, "seen");
        this.random = Objects.requireNonNull(random, "random");
        this.fillsTheChangedValue = fillsTheChangedValue;
        if (changedValueAttempts < 1) {
            throw new IllegalArgumentException("a fresh value has to be asked for at least once: "
                    + changedValueAttempts);
        }
        this.changedValueAttempts = changedValueAttempts;
    }

    @Override
    public Optional<GeneratedValue> offer(ValueRequest request) {
        Objects.requireNonNull(request, "request");
        // A whole object the API returned first: its values belong together, which values
        // assembled one at a time do not.
        Optional<GeneratedValue> whole = oneTheApiProduced(request);
        if (whole.isPresent()) {
            return whole;
        }
        if (!isWholePathParameter(request) || !seen.settings().identifiersByResource()) {
            return chooseValueByName(request);
        }
        List<Kind> kinds = kindsOfThingFor(request);
        if (!seen.settings().identifiersByResourceFirst()) {
            Optional<GeneratedValue> byName = chooseValueByName(request);
            return byName.isPresent() ? byName : chooseResourceValue(request, kinds);
        }
        // The kind of thing first, because the name is often the worse guide in a path: {id} in
        // /flights/{id} would otherwise take the id of an airport as readily as that of a flight.
        Optional<GeneratedValue> convincing =
                chooseResourceValue(request, kinds, Likeness.CONVINCING);
        if (convincing.isPresent()) {
            return convincing;
        }
        Optional<GeneratedValue> byName = chooseValueByName(request);
        return byName.isPresent()
                ? byName
                : chooseResourceValue(request, kinds, Likeness.LESS_CONVINCING);
    }

    // The path parameter itself, not a value nested inside it.
    private static boolean isWholePathParameter(ValueRequest request) {
        return request.location() == ParameterLocation.PATH
                && request.path().equals(request.name());
    }

    // kept is the key of the memory; written is the document's own word, from the path or from the
    // parameter's name, and is shown in the origin of a value.
    private record Kind(String kept, String written, boolean writtenInTheAddress) {

        String oneOfThem() {
            return writtenInTheAddress ? "one of the " + written : "one " + written;
        }
    }

    // The kind the path names before the parameter, then the one its name names. A parameter named
    // like a name, such as {productName}, takes only its own when it has one: what precedes it in
    // the path may be another kind of thing.
    private List<Kind> kindsOfThingFor(ValueRequest request) {
        List<Kind> kinds = new ArrayList<>();
        if (namedLikeAName(request)) {
            ResourceNames.nameWithoutTheNameEnding(request.name())
                    .ifPresent(written -> ResourceNames.kindOfThingNamed(written)
                            .ifPresent(kept -> kinds.add(new Kind(kept, written, false))));
            if (!kinds.isEmpty()) {
                return kinds;
            }
        }
        model.operation(request.operation())
                .flatMap(operation -> ResourceNames.fixedPartBefore(operation.path(),
                        request.name()))
                .ifPresent(written -> ResourceNames.kindOfThingNamed(written)
                        .ifPresent(kept -> kinds.add(new Kind(kept, written, true))));
        Optional<String> inTheName = ResourceNames.nameWithoutTheIdentifierEnding(request.name());
        if (inTheName.isEmpty() && seen.settings().pluralIdentifiers()) {
            inTheName = ResourceNames.nameWithoutThePluralIdentifierEnding(request.name());
        }
        inTheName.ifPresent(written -> ResourceNames.kindOfThingNamed(written)
                .filter(kept -> kinds.stream().noneMatch(kind -> kind.kept().equals(kept)))
                .ifPresent(kept -> kinds.add(new Kind(kept, written, false))));
        return kinds;
    }

    // While pluralIdentifiers is on, {ids} in /persons/{ids} is filled as {id} is, with one.
    private boolean namedLikeAnIdentifier(ValueRequest request) {
        return ResourceNames.looksLikeAnIdentifier(request.name())
                || seen.settings().pluralIdentifiers()
                        && ResourceNames.looksLikeSeveralIdentifiers(request.name());
    }

    // False while namesByResource is off.
    private boolean namedLikeAName(ValueRequest request) {
        return seen.settings().namesByResource()
                && !ResourceNames.looksLikeAnIdentifier(request.name())
                && ResourceNames.looksLikeAName(request.name());
    }

    // LESS_CONVINCING is asked after the values recorded under the parameter's own name, so that a
    // {userName} the API accepted at a registration goes before the name property of a user.
    private enum Likeness {
        CONVINCING,
        LESS_CONVINCING
    }

    private Optional<GeneratedValue> chooseResourceValue(ValueRequest request,
            List<Kind> kinds) {
        Optional<GeneratedValue> convincing =
                chooseResourceValue(request, kinds, Likeness.CONVINCING);
        return convincing.isPresent()
                ? convincing
                : chooseResourceValue(request, kinds, Likeness.LESS_CONVINCING);
    }

    // A property named exactly like the parameter goes before id: a cluster with id and cluster_id
    // says which one the path wants. A parameter named like neither an identifier nor a name, such
    // as {slug}, takes only a property of its own name.
    private Optional<GeneratedValue> chooseResourceValue(ValueRequest request,
            List<Kind> kinds, Likeness likeness) {
        boolean namedLikeAnIdentifier = namedLikeAnIdentifier(request);
        boolean namedLikeAName = !namedLikeAnIdentifier && namedLikeAName(request);
        if (likeness == Likeness.LESS_CONVINCING && !namedLikeAnIdentifier && !namedLikeAName) {
            return Optional.empty();
        }
        for (Kind kind : kinds) {
            List<ObservedValues.Observation> things =
                    seen.underTheKindOfThingTheyAre().thingsOfKind(kind.kept());
            List<PropertyMatch> steps = new ArrayList<>();
            if (likeness == Likeness.CONVINCING) {
                steps.add(name -> name.equals(request.name()));
                if (namedLikeAnIdentifier) {
                    steps.add(name -> ResourceNames.isTheIdentifierOf(name, kind.kept()));
                }
            } else if (namedLikeAName) {
                steps.add(name -> ResourceNames.isTheNameOf(name, kind.kept()));
            } else {
                steps.add(ResourceNames::looksLikeAnIdentifier);
            }
            for (PropertyMatch step : steps) {
                List<Sendable> usable = new ArrayList<>();
                List<String> from = new ArrayList<>();
                for (ObservedValues.Observation thing : things) {
                    ((JsonValue.JsonObject) thing.value()).members().forEach((name, value) -> {
                        if (step.matches(name) && fitsAnIdentifier(value, request)) {
                            usable.add(new Sendable(value, thing.from()));
                            from.add(name);
                        }
                    });
                }
                if (!usable.isEmpty()) {
                    int chosen = random.nextInt(usable.size());
                    return Optional.of(new GeneratedValue(usable.get(chosen).value(),
                            new ValueOrigin.Derived(usable.get(chosen).from(), "the '"
                                    + from.get(chosen) + "' of " + kind.oneOfThem()
                                    + " an earlier reply returned")));
                }
            }
        }
        return Optional.empty();
    }

    @FunctionalInterface
    private interface PropertyMatch {
        boolean matches(String property);
    }

    private boolean fitsAnIdentifier(JsonValue value, ValueRequest request) {
        return couldSatisfy(value, request.schema())
                && withinTheStatedLengths(value, request.schema())
                && inTheDeclaredForm(value, resolved(request.schema()))
                && canGoThere(value, request);
    }

    /**
     * Whether a value has the form its schema declares, for three formats written in lower case: a
     * {@code uuid} string must be one that {@link UUID#fromString} reads and {@link UUID#toString}
     * writes back the same, ignoring case, and an {@code int32} or {@code int64} number must lie
     * within the range of that Java type. Any other value, schema or format passes.
     */
    static boolean inTheDeclaredForm(JsonValue value, CanonicalSchema wanted) {
        if (wanted instanceof StringSchema text && value instanceof JsonValue.JsonString word
                && text.format().filter("uuid"::equals).isPresent()) {
            try {
                return UUID.fromString(word.value()).toString()
                        .equalsIgnoreCase(word.value());
            } catch (IllegalArgumentException notOne) {
                return false;
            }
        }
        if (wanted instanceof NumberSchema number && value instanceof JsonValue.JsonNumber written) {
            BigDecimal amount = written.value();
            return switch (number.format().orElse("")) {
                case "int32" -> amount.compareTo(BigDecimal.valueOf(Integer.MIN_VALUE)) >= 0
                        && amount.compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)) <= 0;
                case "int64" -> amount.compareTo(BigDecimal.valueOf(Long.MIN_VALUE)) >= 0
                        && amount.compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) <= 0;
                default -> true;
            };
        }
        return true;
    }

    @Override
    public String name() {
        return ObservedValues.NAME;
    }

    // Cut down as a whole object is: an object recorded under a name may carry readOnly
    // properties, which are not sent back.
    private Optional<GeneratedValue> chooseValueByName(ValueRequest request) {
        List<Sendable> usable = new ArrayList<>();
        List<ObservedValues.Observation> heard = new ArrayList<>();
        for (ObservedValues.Observation what : seen.underTheirOwnNames().observationsFor(request)) {
            // A value an accepted request carried goes to the other operations, not back to its
            // own: the same username sent to the same creation again asks for the same account.
            if (what.sentTo().filter(request.operation()::equals).isPresent()) {
                continue;
            }
            keptOf(what.value(), request.schema(), 0)
                    .filter(fits -> canGoThere(fits, request))
                    .ifPresent(fits -> {
                        usable.add(new Sendable(fits, what.from()));
                        heard.add(what);
                    });
        }
        if (usable.isEmpty()) {
            return Optional.empty();
        }
        int chosen = random.nextInt(usable.size());
        // Named as the reply or the request named it, which is where a person checking will look.
        ObservedValues.Observation where = heard.get(chosen);
        String described = where.heardIn() == ObservedValues.HeardIn.ACCEPTED_REQUEST
                ? "the '" + where.heardAs() + "' sent in an earlier request the API accepted"
                : "the '" + where.heardAs() + "' of an earlier reply";
        return Optional.of(new GeneratedValue(usable.get(chosen).value(),
                new ValueOrigin.Derived(usable.get(chosen).from(), described)));
    }

    private Optional<GeneratedValue> oneTheApiProduced(ValueRequest request) {
        if (request.shape().isEmpty() || !(request.schema() instanceof ObjectSchema wanted)) {
            return Optional.empty();
        }
        List<ObservedValues.Observation> remembered =
                seen.underTheNameOfTheirShape().observationsFor(request);
        List<Sendable> sendable = new ArrayList<>();
        for (ObservedValues.Observation what : remembered) {
            if (what.value() instanceof JsonValue.JsonObject thing) {
                keptOf(thing, wanted, 0).ifPresent(kept ->
                        sendable.add(new Sendable(kept, what.from())));
            }
        }
        if (sendable.isEmpty()) {
            return Optional.empty();
        }
        Sendable chosen = sendable.get(random.nextInt(sendable.size()));
        GeneratedValue offered = withOneValueChanged(chosen, wanted, request);
        return canGoThere(offered.value(), request) ? Optional.of(offered) : Optional.empty();
    }

    private record Sendable(JsonValue value, InteractionId from) {
    }

    // Drops null members, readOnly properties, members the schema does not accept (see
    // acceptedSchemaOf) and values that do not fit or lie past the depth limit. Empty when it had
    // members and none is left, or when the rest breaks required, minProperties or maxProperties.
    private Optional<JsonValue.JsonObject> keptOf(JsonValue.JsonObject thing, ObjectSchema wanted,
            int depth) {
        if (depth > deepestLevelRead()) {
            return Optional.empty();
        }
        Map<String, JsonValue> kept = new LinkedHashMap<>();
        for (Map.Entry<String, JsonValue> member : thing.members().entrySet()) {
            JsonValue was = member.getValue();
            if (was instanceof JsonValue.JsonNull) {
                continue;
            }
            Optional<CanonicalSchema> declared = acceptedSchemaOf(member.getKey(), wanted)
                    .filter(accepted -> !onlyEverReturned(accepted));
            if (declared.isEmpty()) {
                continue;
            }
            keptOf(was, resolved(declared.get()), depth)
                    .ifPresent(fits -> kept.put(member.getKey(), fits));
        }
        if (kept.isEmpty() && !thing.members().isEmpty()) {
            // An empty object is not what the API returned when that had members.
            return Optional.empty();
        }
        if (!meetsRequiredAndSize(kept, wanted)) {
            return Optional.empty();
        }
        return Optional.of(new JsonValue.JsonObject(kept));
    }

    // A schema that names no properties and refuses none is a free-form map: its members take
    // additionalProperties, or any value.
    private static Optional<CanonicalSchema> acceptedSchemaOf(String member, ObjectSchema wanted) {
        CanonicalSchema declared = wanted.properties().get(member);
        if (declared != null) {
            return Optional.of(declared);
        }
        return wanted.properties().isEmpty() && !wanted.isClosed()
                ? Optional.of(wanted.additionalProperties().orElseGet(AnySchema::of))
                : Optional.empty();
    }

    // A required property that is readOnly, or not declared, need not be there.
    private boolean meetsRequiredAndSize(Map<String, JsonValue> kept, ObjectSchema wanted) {
        for (String insisted : wanted.required()) {
            CanonicalSchema declared = wanted.properties().get(insisted);
            if (declared != null && !onlyEverReturned(declared) && !kept.containsKey(insisted)) {
                return false;
            }
        }
        return kept.size() >= wanted.minProperties().orElse(0)
                && kept.size() <= wanted.maxProperties().orElse(Integer.MAX_VALUE);
    }

    private Optional<JsonValue> keptOf(JsonValue was, CanonicalSchema wanted, int depth) {
        if (depth > deepestLevelRead()) {
            return Optional.empty();
        }
        if (wanted instanceof ObjectSchema object && was instanceof JsonValue.JsonObject thing) {
            return keptOf(thing, object, depth + 1).map(JsonValue.class::cast);
        }
        if (wanted instanceof ArraySchema list && was instanceof JsonValue.JsonArray elements) {
            List<JsonValue> kept = new ArrayList<>();
            for (JsonValue element : elements.elements()) {
                keptOf(element, resolved(list.items()), depth + 1).ifPresent(kept::add);
            }
            return kept.size() >= list.minItems().orElse(0)
                    && kept.size() <= list.maxItems().orElse(Integer.MAX_VALUE)
                    ? Optional.of(new JsonValue.JsonArray(kept))
                    : Optional.empty();
        }
        if (wanted instanceof ChoiceSchema choice) {
            for (CanonicalSchema alternative : choice.alternatives()) {
                Optional<JsonValue> fits = keptOf(was, resolved(alternative), depth + 1);
                if (fits.isPresent()) {
                    return fits;
                }
            }
            return Optional.empty();
        }
        // Measured here too: a value inside an object recorded under its shape's name was not
        // measured when the object was recorded.
        return couldSatisfy(was, wanted) && withinTheStatedLengths(was, wanted)
                && seen.smallEnoughToSend(was)
                ? Optional.of(was)
                : Optional.empty();
    }

    // The replacement must differ from the value it replaces: the strategy holds this source too,
    // which may answer with the value already there. With no different value, or no strategy, the
    // object is offered unchanged.
    private GeneratedValue withOneValueChanged(Sendable chosen, ObjectSchema wanted,
            ValueRequest request) {
        List<Value> inside = new ArrayList<>();
        valuesInside(chosen.value(), wanted, request, new ArrayList<>(), inside, 0);
        inAnyOrder(inside);
        String thing = "a " + request.shape().orElseThrow() + " the API returned";
        if (fillsTheChangedValue != null) {
            for (Value value : inside) {
                for (int attempt = 0; attempt < changedValueAttempts; attempt++) {
                    Optional<JsonValue> fresh = fillsTheChangedValue.offer(value.asked())
                            .map(GeneratedValue::value)
                            .filter(offered -> !offered.equals(value.was()));
                    if (fresh.isPresent()) {
                        JsonValue changed =
                                Shapes.replaced(chosen.value(), value.steps(), fresh.get());
                        return new GeneratedValue(changed, new ValueOrigin.Derived(chosen.from(),
                                thing + ", with '" + value.asked().path() + "' changed"));
                    }
                }
            }
        }
        return new GeneratedValue(chosen.value(),
                new ValueOrigin.Derived(chosen.from(), thing + ", unchanged"));
    }

    // So that the value changed is not always the first one of an object.
    private void inAnyOrder(List<Value> values) {
        for (int at = values.size() - 1; at > 0; at--) {
            Collections.swap(values, at, random.nextInt(at + 1));
        }
    }

    // was is carried because a replacement equal to it is no replacement.
    private record Value(List<Object> steps, JsonValue was, ValueRequest asked) {
    }

    private void valuesInside(JsonValue value, CanonicalSchema declared, ValueRequest asked,
            List<Object> steps, List<Value> into, int depth) {
        if (depth > deepestLevelRead()) {
            return;
        }
        if (value instanceof JsonValue.JsonObject thing && declared instanceof ObjectSchema object) {
            thing.members().forEach((name, member) -> {
                CanonicalSchema property = object.properties().get(name);
                if (property != null) {
                    List<Object> down = new ArrayList<>(steps);
                    down.add(name);
                    valuesInside(member, resolved(property),
                            asked.about(name, resolved(property)), down, into, depth + 1);
                }
            });
            return;
        }
        if (value instanceof JsonValue.JsonArray list && declared instanceof ArraySchema elements) {
            for (int at = 0; at < list.elements().size(); at++) {
                List<Object> down = new ArrayList<>(steps);
                down.add(at);
                valuesInside(list.elements().get(at), resolved(elements.items()),
                        asked.aboutAPieceOf(resolved(elements.items())), down, into, depth + 1);
            }
            return;
        }
        // Single values only: replacing an object or a list would replace most of what the API
        // returned.
        if (!steps.isEmpty() && !(value instanceof JsonValue.JsonObject)
                && !(value instanceof JsonValue.JsonArray)) {
            into.add(new Value(List.copyOf(steps), value, asked));
        }
    }

    private int deepestLevelRead() {
        return seen.settings().asDeepAsAReplyIsRead();
    }

    private boolean onlyEverReturned(CanonicalSchema property) {
        return Shapes.onlyEverReturned(model, property, deepestLevelRead());
    }

    // Outside a body, an object or a list written as JSON may be no longer than longestValueKept.
    // A single word or number was measured when it was recorded, or in keptOf.
    private boolean canGoThere(JsonValue value, ValueRequest request) {
        if (!RequestBuilder.canBeSentFrom(value, request.location())) {
            return false;
        }
        if (request.location() == ParameterLocation.BODY
                || !(value instanceof JsonValue.JsonObject
                        || value instanceof JsonValue.JsonArray)) {
            return true;
        }
        return JsonText.write(value).length() <= seen.settings().longestValueKept();
    }

    private boolean couldSatisfy(JsonValue value, CanonicalSchema wanted) {
        return Shapes.couldSatisfy(model, value, wanted, deepestLevelRead());
    }

    // In code points, the characters minLength and maxLength count (JSON Schema Validation,
    // draft 2020-12, section 6.3). A value that is not a string passes.
    private boolean withinTheStatedLengths(JsonValue value, CanonicalSchema wanted) {
        if (!(value instanceof JsonValue.JsonString word)
                || !(resolved(wanted) instanceof StringSchema text)) {
            return true;
        }
        int length = word.value().codePointCount(0, word.value().length());
        return length >= text.minLength().orElse(0)
                && length <= text.maxLength().orElse(Integer.MAX_VALUE);
    }

    private CanonicalSchema resolved(CanonicalSchema schema) {
        return Shapes.resolved(model, schema, deepestLevelRead());
    }
}
