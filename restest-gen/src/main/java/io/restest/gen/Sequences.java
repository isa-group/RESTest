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
import io.restest.core.execution.HttpResponseRecord;
import io.restest.core.execution.Intent;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.InteractionId;
import io.restest.core.execution.ParameterValue;
import io.restest.core.execution.Payload;
import io.restest.core.execution.SequenceStep;
import io.restest.core.execution.StatusCodes;
import io.restest.core.execution.TestCase;
import io.restest.core.execution.TestCaseId;
import io.restest.core.execution.ValueOrigin;
import io.restest.core.gen.GeneratedValue;
import io.restest.core.gen.ValueProvider;
import io.restest.core.gen.ValueRequest;
import io.restest.core.json.JsonText;
import io.restest.core.json.JsonValue;
import io.restest.core.model.ApiModel;
import io.restest.core.model.BodyContent;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.Parameter;
import io.restest.core.model.ParameterLocation;
import io.restest.core.schema.CanonicalSchema;
import io.restest.core.schema.NumberSchema;
import io.restest.core.schema.ObjectSchema;
import io.restest.core.schema.StringSchema;
import io.restest.core.settings.SequenceSettings;
import io.restest.gen.StepsOfASequence.Planned;
import io.restest.gen.StepsOfASequence.Target;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.random.RandomGenerator;

/**
 * The short series of requests a run sends about a thing it created. Each step after the creation
 * is built once the answer to the one before has arrived, so that it can carry the identifier the
 * API returned for the thing. The kinds are the {@link Shape}s; {@link StepsOfASequence} plans the
 * steps.
 *
 * <p>A series starts when the strategy that sends series is drawn for a creation that can start
 * one, and ends early when a step its question needs is not answered with a success. The choice of
 * series and the later steps draw from sources of their own. A creation that attaches an existing
 * thing and answers with it reads as one that made it: the series asks about that thing, and may
 * delete it. Used from the thread that builds requests only: the {@link Scheduler} queues the
 * answers from any thread and passes them on from that one.
 */
final class Sequences {

    private final ApiModel model;
    private final Creations creations;
    private final int hops;
    private final int mostAwaited;
    private final RandomGenerator shapes;
    private final RandomGenerator laterStepDraws;
    private final Filler filler;
    private final Map<OperationId, List<Shape>> possible;
    // In the order the steps were built, so that the oldest is the one forgotten.
    private final Map<TestCaseId, Open> awaiting = new LinkedHashMap<>();

    /**
     * Series for the things these creations make.
     *
     * @param settings which series are on
     * @param hops how many references a shape is followed through at most
     * @param mostAwaited how many steps may await their answers at once: past it, the oldest is
     *     forgotten and its series goes no further
     * @param draws the sources a series draws from, apart from those of the ordinary requests
     * @throws IllegalArgumentException if {@code hops} or {@code mostAwaited} is less than one
     */
    Sequences(ApiModel model, Creations creations, SequenceSettings settings, int hops,
            int mostAwaited, Draws draws, Filler filler) {
        this.model = Objects.requireNonNull(model, "model");
        this.creations = Objects.requireNonNull(creations, "creations");
        Objects.requireNonNull(settings, "settings");
        if (hops < 1) {
            throw new IllegalArgumentException("a shape is followed at least one name further, "
                    + "not " + hops);
        }
        this.hops = hops;
        if (mostAwaited < 1) {
            throw new IllegalArgumentException("at least one step has to be able to await its "
                    + "answer, not " + mostAwaited);
        }
        this.mostAwaited = mostAwaited;
        Objects.requireNonNull(draws, "draws");
        this.shapes = Objects.requireNonNull(draws.shapes(), "shapes");
        this.laterStepDraws = Objects.requireNonNull(draws.laterStepDraws(), "laterStepDraws");
        this.filler = Objects.requireNonNull(filler, "filler");
        Map<OperationId, List<Shape>> byCreation = new LinkedHashMap<>();
        for (Operation operation : model.operations()) {
            creations.of(operation).ifPresent(creation -> {
                List<Shape> here = new ArrayList<>();
                for (Shape shape : Shape.values()) {
                    if (shape.isOn(settings) && canAsk(shape, creation)) {
                        here.add(shape);
                    }
                }
                if (!here.isEmpty()) {
                    byCreation.put(operation.id(), List.copyOf(here));
                }
            });
        }
        this.possible = Collections.unmodifiableMap(byCreation);
    }

    /**
     * Whether this operation, drawn for the way of building requests that sends series, starts one.
     * Worked out without drawing anything, so an operation that starts none costs nothing.
     */
    boolean startsOn(Operation operation) {
        return possible.containsKey(Objects.requireNonNull(operation, "operation").id());
    }

    /** Whether any creation of the run starts a series at all. */
    boolean startsAny() {
        return !possible.isEmpty();
    }

    /**
     * How many steps the series of this step plans, its creation included, while the step awaits
     * its answer; zero for a request that awaits nothing here.
     */
    int stepsPlanned(TestCase step) {
        Open open = awaiting.get(Objects.requireNonNull(step, "step").id());
        return open == null ? 0 : StepsOfASequence.lastStep(open.plan);
    }

    /**
     * The first step of a series about what this creation makes: the creation itself.
     *
     * @param creation a creation {@link #startsOn} said yes to
     * @param values where the creation's values come from
     * @param later where the values of the later steps come from
     * @return nothing when a value the creation requires could not be found
     */
    Optional<TestCase> begin(Operation creation, ValueProvider values, ValueProvider later) {
        List<Shape> here = possible.get(Objects.requireNonNull(creation, "creation").id());
        if (here == null) {
            return Optional.empty();
        }
        Shape shape = here.size() == 1 ? here.get(0) : here.get(shapes.nextInt(here.size()));
        Creations.Creation made = creations.of(creation).orElseThrow();
        List<Planned> plan = plan(shape, made);
        Optional<TestCase> built = filler.fill(creation, values, Optional.empty());
        if (built.isEmpty()) {
            return Optional.empty();
        }
        TestCase first = TestCase.stepOf(creation.id(), built.get().parameterValues(),
                built.get().body(), Intent.UNKNOWN,
                SequenceStep.first(shape.named(), shape.firstStep()));
        Open open = new Open(shape, made, plan, later);
        open.sent.put(StepsOfASequence.CREATION, first);
        await(first, open);
        return Optional.of(first);
    }

    /**
     * What comes after a step, now that its answer is in.
     *
     * @param step the step, as it was built
     * @param answer what came back, or nothing when nothing did - it could not be sent, or nobody
     *     answered
     * @return the next step to build, or nothing when the series is over
     */
    Optional<Next> heard(TestCase step, Optional<Interaction> answer) {
        Objects.requireNonNull(step, "step");
        Objects.requireNonNull(answer, "answer");
        Open open = awaiting.remove(step.id());
        if (open == null || open.over || step.sequence().isEmpty()) {
            return Optional.empty();
        }
        int number = step.sequence().get().step();
        Optional<Integer> status = answer.flatMap(Interaction::statusCode);
        answer.ifPresent(heard -> open.exchanges.put(number, heard.id()));
        status.ifPresent(code -> open.statuses.put(number, code));
        boolean succeeded = status.filter(StatusCodes::isSuccess).isPresent();
        if (number == StepsOfASequence.CREATION) {
            if (!succeeded) {
                return end(open);
            }
            open.created = answer.get();
        } else if (open.planned(number).essential() && !succeeded) {
            return end(open);
        }
        return following(open, number + 1);
    }

    /**
     * What comes after a step that could not be built, and so was never sent.
     *
     * @param next the step
     * @return the step after it, or nothing when the series cannot go on without it
     */
    Optional<Next> notBuilt(Next next) {
        Objects.requireNonNull(next, "next");
        if (next.open.over || next.planned().essential()) {
            return end(next.open);
        }
        return following(next.open, next.step + 1);
    }

    /**
     * The request for a step, built now.
     *
     * @param next the step
     * @return nothing when the series is over or the request cannot be built: no identifier that
     *     fits, a value the operation requires that nothing has, or an earlier step to send again
     *     that was never sent
     */
    Optional<TestCase> build(Next next) {
        Objects.requireNonNull(next, "next");
        Open open = next.open;
        if (open.over) {
            return Optional.empty();
        }
        Planned planned = next.planned();
        Optional<TestCase> built = planned.copyOf() > 0
                ? again(open, next.step, planned)
                : fresh(open, next.step, planned);
        built.ifPresent(request -> {
            open.sent.put(next.step, request);
            await(request, open);
        });
        return built;
    }

    private void await(TestCase step, Open open) {
        awaiting.put(step.id(), open);
        if (awaiting.size() > mostAwaited) {
            Iterator<TestCaseId> oldest = awaiting.keySet().iterator();
            oldest.next();
            oldest.remove();
        }
    }

    private static Optional<Next> end(Open open) {
        open.over = true;
        return Optional.empty();
    }

    private static Optional<Next> following(Open open, int step) {
        return step > StepsOfASequence.lastStep(open.plan)
                ? end(open) : Optional.of(new Next(open, step));
    }

    private Optional<TestCase> again(Open open, int step, Planned planned) {
        TestCase earlier = open.sent.get(planned.copyOf());
        if (earlier == null) {
            return Optional.empty();
        }
        return Optional.of(TestCase.stepOf(earlier.operation(), earlier.parameterValues(),
                earlier.body(), intentOf(open, planned), recorded(open, step, planned)));
    }

    private Optional<TestCase> fresh(Open open, int step, Planned planned) {
        Target target = planned.target();
        TestCase creation = open.sent.get(StepsOfASequence.CREATION);
        Map<String, GeneratedValue> pinned = new LinkedHashMap<>();
        Optional<GeneratedValue> identifier = Optional.empty();
        if (target.gap().isPresent()) {
            identifier = identifierFor(open, target.operation(), target.gap().get());
            if (identifier.isEmpty()) {
                // Not the end of the series on its own account: another operation may declare the
                // gap in a form the identifier fits. Whether the series can do without this step
                // is the step's to say.
                return Optional.empty();
            }
            pinned.put(target.gap().get(), identifier.get());
        }
        target.shared().forEach((here, there) -> creation.parameterValue(there,
                ParameterLocation.PATH).ifPresent(sent -> pinned.put(here, new GeneratedValue(
                        sent.value(), new ValueOrigin.Derived(open.created.id(), "the '" + there
                                + "' " + open.createdBy() + " was sent, earlier in this series")))));
        Optional<TestCase> filled = filler.fill(target.operation(), pinning(open.values, pinned),
                planned.optionalParameters() ? Optional.of(laterStepDraws) : Optional.empty());
        if (filled.isEmpty()) {
            return Optional.empty();
        }
        Optional<GeneratedValue> itsIdentifier = identifier;
        Optional<BodyValue> body = filled.get().body().map(sent -> itsIdentifier
                .map(value -> withTheThingsIdentifier(open, target, sent, value.value()))
                .orElse(sent));
        return Optional.of(TestCase.stepOf(target.operation().id(),
                filled.get().parameterValues(), body, intentOf(open, planned),
                recorded(open, step, planned)));
    }

    // The plan's intent, except that no refusal is expected after a deletion answered 202, which
    // RFC 9110, section 15.3.3, defines as accepted for processing and not yet completed.
    private static Intent intentOf(Open open, Planned planned) {
        if (planned.intent() != Intent.REFUSAL_EXPECTED) {
            return planned.intent();
        }
        for (int earlier : planned.follows()) {
            if (earlier > StepsOfASequence.CREATION
                    && open.planned(earlier).target().operation().method() == HttpMethod.DELETE
                    && Integer.valueOf(202).equals(open.statuses.get(earlier))) {
                return Intent.UNKNOWN;
            }
        }
        return Intent.REFUSAL_EXPECTED;
    }

    // Names only the earlier exchanges it follows that were answered.
    private static SequenceStep recorded(Open open, int step, Planned planned) {
        List<InteractionId> follows = new ArrayList<>();
        for (int earlier : planned.follows()) {
            InteractionId exchange = open.exchanges.get(earlier);
            if (exchange != null) {
                follows.add(exchange);
            }
        }
        return new SequenceStep(open.shape.named(), step, follows, planned.description());
    }

    // From the reply, in turn: a member named like this parameter or one of the thing's own
    // addresses has, id or _id, the thing's kind followed by id; then the Location header. A member
    // whose value the creation sent in its own path is skipped: that names what it was made under.
    private Optional<GeneratedValue> identifierFor(Open open, Operation operation, String gap) {
        Optional<Parameter> declared = operation.parameter(gap, ParameterLocation.PATH);
        HttpResponseRecord response = open.created.response().orElse(null);
        if (declared.isEmpty() || response == null) {
            return Optional.empty();
        }
        CanonicalSchema schema = Shapes.resolved(model, declared.get().schema(), hops);
        Reply reply = replyOf(open, response);
        Set<String> gaps = new LinkedHashSet<>();
        gaps.add(gap);
        open.creation.own().forEach(address -> gaps.add(address.gap()));
        Optional<String> kind = ResourceNames.kindOfThingAt(open.creation.creation().path());
        List<Predicate<String>> rules = List.of(
                gaps::contains,
                ResourceNames::isABareIdentifier,
                name -> kind.isPresent() && ResourceNames.kindFromIdField(name)
                        .filter(kind.get()::equals).isPresent());
        for (Predicate<String> rule : rules) {
            for (Map<String, JsonValue> thing : reply.things()) {
                for (Map.Entry<String, JsonValue> member : thing.entrySet()) {
                    if (!rule.test(member.getKey())) {
                        continue;
                    }
                    Optional<JsonValue> fits = fitting(member.getValue(), schema,
                            ParameterLocation.PATH, reply.size(), gap);
                    if (fits.isPresent()
                            && !reply.itsAddress().contains(formatPathValue(fits.get()))) {
                        return Optional.of(new GeneratedValue(fits.get(),
                                new ValueOrigin.Derived(open.created.id(), "the '"
                                        + member.getKey() + "' of what " + open.createdBy()
                                        + " created, earlier in this series")));
                    }
                }
            }
        }
        for (String location : response.headerValues("Location")) {
            Optional<JsonValue> fits = fromTheLocation(location, open.creation)
                    .flatMap(text -> fitting(JsonValue.of(text), schema, ParameterLocation.PATH,
                            text.length(), gap));
            if (fits.isPresent()) {
                return Optional.of(new GeneratedValue(fits.get(), new ValueOrigin.Derived(
                        open.created.id(), "the identifier in the Location header "
                                + open.createdBy() + " answered with, earlier in this series")));
            }
        }
        return Optional.empty();
    }

    // Read the first time a step needs it, and kept.
    private static Reply replyOf(Open open, HttpResponseRecord response) {
        if (open.reply == null) {
            // Integer.MAX_VALUE, so that only the engine's limit on a reply applies, not the
            // memory's longestReplyRead.
            List<Map<String, JsonValue>> things = ObservedValues.readable(response,
                    Integer.MAX_VALUE).map(Sequences::thingsIn).orElse(List.of());
            Set<String> itsAddress = new HashSet<>();
            for (ParameterValue sent : open.sent.get(StepsOfASequence.CREATION).parameterValues()) {
                if (sent.location() == ParameterLocation.PATH) {
                    itsAddress.add(formatPathValue(sent.value()));
                }
            }
            open.reply = new Reply(things, response.body().map(Payload::size).orElse(0),
                    Set.copyOf(itsAddress));
        }
        return open.reply;
    }

    // The reply when it is an object, then the objects in one with no member named like an
    // identifier, which wraps the thing; never in a list, which may hold things made before. Only
    // strings and numbers are kept, all an identifier can be. JsonText limits the depth.
    private static List<Map<String, JsonValue>> thingsIn(JsonValue reply) {
        List<Map<String, JsonValue>> found = new ArrayList<>();
        if (reply instanceof JsonValue.JsonObject thing) {
            collectTheThingsIn(thing, found);
        }
        return List.copyOf(found);
    }

    private static void collectTheThingsIn(JsonValue.JsonObject thing,
            List<Map<String, JsonValue>> found) {
        Map<String, JsonValue> kept = new LinkedHashMap<>();
        thing.members().forEach((name, value) -> {
            if (value instanceof JsonValue.JsonString || value instanceof JsonValue.JsonNumber) {
                kept.put(name, value);
            }
        });
        found.add(Collections.unmodifiableMap(kept));
        if (thing.members().keySet().stream().noneMatch(ResourceNames::looksLikeAnIdentifier)) {
            for (JsonValue inside : thing.members().values()) {
                if (inside instanceof JsonValue.JsonObject wrapped) {
                    collectTheThingsIn(wrapped, found);
                }
            }
        }
    }

    // So that 12 and "12" compare as one value; any other value as its toString.
    private static String formatPathValue(JsonValue value) {
        return switch (value) {
            case JsonValue.JsonString text -> text.value();
            case JsonValue.JsonNumber number -> number.value().stripTrailingZeros().toPlainString();
            default -> value.toString();
        };
    }

    // The segment at the place of the last parameter, when the path ends like one of the thing's
    // own addresses; the end only, as the server's base path may differ. Segments are split
    // before they are unescaped: a%2Fb is one segment, a/b.
    private static Optional<String> fromTheLocation(String location, Creations.Creation creation) {
        String path;
        try {
            path = URI.create(location.trim()).getRawPath();
        } catch (IllegalArgumentException notAnAddress) {
            return Optional.empty();
        }
        if (path == null) {
            return Optional.empty();
        }
        List<String> parts = new ArrayList<>();
        for (String written : ResourceNames.partsOf(path)) {
            Optional<String> part = unescaped(written);
            if (part.isEmpty()) {
                return Optional.empty();
            }
            parts.add(part.get());
        }
        for (Creations.Address own : creation.own()) {
            List<String> template = ResourceNames.partsOf(own.path());
            if (parts.size() < template.size() || template.isEmpty()) {
                continue;
            }
            List<String> tail = parts.subList(parts.size() - template.size(), parts.size());
            String found = null;
            boolean matches = true;
            for (int at = 0; at < template.size() && matches; at++) {
                Optional<String> gap = Creations.gapNamed(template.get(at));
                if (gap.isEmpty()) {
                    matches = template.get(at).equals(tail.get(at));
                } else if (at == template.size() - 1) {
                    found = tail.get(at);
                }
            }
            if (matches && found != null && !found.isEmpty()) {
                return Optional.of(found);
            }
        }
        return Optional.empty();
    }

    private static Optional<String> unescaped(String part) {
        try {
            // URLDecoder reads + as a space, as form encoding writes one; in a path, + stands for
            // itself, a sub-delimiter of RFC 3986, section 2.2.
            return Optional.of(URLDecoder.decode(part.replace("+", "%2B"), StandardCharsets.UTF_8));
        } catch (IllegalArgumentException badlyEscaped) {
            return Optional.empty();
        }
    }

    // The first candidate no longer, written out, than longest, of a kind and in the form the
    // shape wants, and sendable there. place: the name of the parameter or property it goes in.
    private Optional<JsonValue> fitting(JsonValue value, CanonicalSchema wanted,
            ParameterLocation where, int longest, String place) {
        for (JsonValue candidate : candidates(value, wanted, longest, place)) {
            // The length first: a later check may write the value out, and 1e2147483647 written
            // out does not fit in memory.
            if (ObservedValues.smallEnoughToSend(candidate, longest)
                    && Shapes.couldSatisfy(model, candidate, wanted, hops)
                    && ObservedValueProvider.inTheDeclaredForm(candidate, wanted)
                    && RequestBuilder.canBeSentFrom(candidate, where)) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }

    // In this order: the value itself, if a string or a number; where a number is wanted, the
    // number a string of at most LONGEST_NUMBER_IN_A_REPLY characters reads as; where a string is
    // wanted under a name like an identifier, such as reviewId, a short enough number's digits.
    private static List<JsonValue> candidates(JsonValue value, CanonicalSchema wanted, int longest,
            String place) {
        List<JsonValue> candidates = new ArrayList<>();
        if (value instanceof JsonValue.JsonString || value instanceof JsonValue.JsonNumber) {
            candidates.add(value);
        }
        if (value instanceof JsonValue.JsonString text && wanted instanceof NumberSchema
                && text.value().length() <= JsonText.LONGEST_NUMBER_IN_A_REPLY) {
            try {
                candidates.add(JsonValue.of(new BigDecimal(text.value())));
            } catch (NumberFormatException notANumber) {
                // Not a number, which is what the shape wants.
            }
        }
        if (value instanceof JsonValue.JsonNumber number && wanted instanceof StringSchema
                && ResourceNames.looksLikeAnIdentifier(place)
                && ObservedValues.smallEnoughToSend(number, longest)) {
            candidates.add(JsonValue.of(number.value().toPlainString()));
        }
        return candidates;
    }

    // Into the first declared property it fits: one named like the gap, the thing's kind followed
    // by id, or, for a request about the thing itself, id or _id. Never into a property the API
    // only returns, which a request does not carry.
    private BodyValue withTheThingsIdentifier(Open open, Target target, BodyValue body,
            JsonValue identifier) {
        if (!(body.value() instanceof JsonValue.JsonObject sent) || body.sentAs().isPresent()) {
            return body;
        }
        Optional<CanonicalSchema> declared = target.operation().requestBody()
                .flatMap(described -> described.contentFor(body.mediaType()))
                .map(BodyContent::schema)
                .map(schema -> Shapes.resolved(model, schema, hops));
        if (declared.isEmpty() || !(declared.get() instanceof ObjectSchema shape)) {
            return body;
        }
        String gap = target.gap().orElseThrow();
        Optional<String> kind = ResourceNames.kindOfThingAt(open.creation.creation().path());
        for (Map.Entry<String, CanonicalSchema> property : shape.properties().entrySet()) {
            String name = property.getKey();
            boolean itsIdentifier = name.equals(gap)
                    || target.aboutTheThingItself() && ResourceNames.isABareIdentifier(name)
                    || kind.isPresent() && ResourceNames.kindFromIdField(name)
                            .filter(kind.get()::equals).isPresent();
            if (!itsIdentifier || Shapes.onlyEverReturned(model, property.getValue(), hops)) {
                continue;
            }
            // A string may be read as a number here, no longer written out than the string; a
            // number was already found short enough.
            int asLong = identifier instanceof JsonValue.JsonString word
                    ? word.value().length() : Integer.MAX_VALUE;
            Optional<JsonValue> fits = fitting(identifier,
                    Shapes.resolved(model, property.getValue(), hops), ParameterLocation.BODY,
                    asLong, name);
            if (fits.isPresent()) {
                Map<String, JsonValue> members = new LinkedHashMap<>(sent.members());
                members.put(name, fits.get());
                return new BodyValue(body.mediaType(), new JsonValue.JsonObject(members),
                        body.origin());
            }
        }
        return body;
    }

    // A whole path parameter of one of these names is answered from pinned; a piece of one, or a
    // value of the same name elsewhere, still asks the sources.
    private static ValueProvider pinning(ValueProvider values, Map<String, GeneratedValue> pinned) {
        if (pinned.isEmpty()) {
            return values;
        }
        Map<String, GeneratedValue> fixed = Map.copyOf(pinned);
        return new ValueProvider() {
            @Override
            public Optional<GeneratedValue> offer(ValueRequest request) {
                boolean aWholeGap = request.location() == ParameterLocation.PATH
                        && request.path().equals(request.name());
                return aWholeGap && fixed.containsKey(request.name())
                        ? Optional.of(fixed.get(request.name()))
                        : values.offer(request);
            }

            @Override
            public String name() {
                return values.name();
            }
        };
    }

    // Whether this series can be asked of what this creation makes, from its addresses alone.
    private static boolean canAsk(Shape shape, Creations.Creation creation) {
        boolean reads = creation.first(HttpMethod.GET).isPresent();
        boolean deletes = creation.first(HttpMethod.DELETE).isPresent();
        return switch (shape) {
            case READ_AFTER_DELETE -> deletes && reads;
            case DELETE_TWICE -> deletes;
            case WRITE_UNDER_DELETED -> deletes && !StepsOfASequence.writesUnder(creation).isEmpty();
            case PUT_TWICE -> creation.first(HttpMethod.PUT).isPresent() && reads;
            case SAFE_GET -> reads;
            case CREATE_TWICE -> true;
        };
    }

    // The steps after the creation, decided when the series begins: the one write under a deleted
    // thing among them is drawn now.
    private List<Planned> plan(Shape shape, Creations.Creation creation) {
        return switch (shape) {
            case READ_AFTER_DELETE -> StepsOfASequence.readAfterDelete(creation);
            case DELETE_TWICE -> StepsOfASequence.deleteTwice(creation);
            case WRITE_UNDER_DELETED -> StepsOfASequence.writeUnderDeleted(creation, shapes);
            case PUT_TWICE -> StepsOfASequence.putTwice(creation);
            case SAFE_GET -> StepsOfASequence.safeGet(creation);
            case CREATE_TWICE -> StepsOfASequence.createTwice(creation);
        };
    }

    /** How one request of a series is built, by whatever builds every other request. */
    @FunctionalInterface
    interface Filler {

        /**
         * One request for an operation.
         *
         * @param optionalParameters where the choice of which optional parameters to send comes
         *     from, or nothing for the request the operation is likeliest to accept
         * @return nothing when a value it requires could not be found
         */
        Optional<TestCase> fill(Operation operation, ValueProvider values,
                Optional<RandomGenerator> optionalParameters);
    }

    /**
     * The sources a series draws from, apart from those of the ordinary requests.
     *
     * @param shapes which series a creation starts, and which write goes under a deleted thing
     * @param laterStepDraws where the steps after the creation draw from: their optional parameters
     *     here, and their values through the sources {@link #begin} is given as {@code later}
     */
    record Draws(RandomGenerator shapes, RandomGenerator laterStepDraws) {
    }

    /** The kinds of series, each with its name, its first step and the setting of that name. */
    enum Shape {

        /** Create, read, delete, read again, and read what is under it: is it gone? */
        READ_AFTER_DELETE("readAfterDelete", "create a thing to read after deleting it",
                SequenceSettings::readAfterDelete),
        /** Create, delete, delete again: is the second deletion answered without a server error? */
        DELETE_TWICE("deleteTwice", "create a thing to delete twice",
                SequenceSettings::deleteTwice),
        /** Create, delete, then one write under it: can something be written under it still? */
        WRITE_UNDER_DELETED("writeUnderDeleted",
                "create a thing to write under once it has been deleted",
                SequenceSettings::writeUnderDeleted),
        /** Create, replace, read, replace the same again, read again: is it the same both times? */
        PUT_TWICE("putTwice", "create a thing to replace twice", SequenceSettings::putTwice),
        /** Create, read, other reads, read again: did reading change anything? */
        SAFE_GET("safeGet", "create a thing to read around", SequenceSettings::safeGet),
        /** The same creation twice: is the second answered without a server error? */
        CREATE_TWICE("createTwice", "create a thing, to send the same creation again",
                SequenceSettings::createTwice);

        private final String named;
        private final String firstStep;
        private final Predicate<SequenceSettings> isSwitchedOn;

        Shape(String named, String firstStep, Predicate<SequenceSettings> isSwitchedOn) {
            this.named = named;
            this.firstStep = firstStep;
            this.isSwitchedOn = isSwitchedOn;
        }

        /** The name its switch has, and the one a step records. */
        String named() {
            return named;
        }

        String firstStep() {
            return firstStep;
        }

        boolean isOn(SequenceSettings settings) {
            return isSwitchedOn.test(settings);
        }
    }

    // Read once for all the steps. things: of thingsIn; size: the reply's length in bytes, past
    // which no value read from it is sent; itsAddress: what the creation sent in its path.
    private record Reply(List<Map<String, JsonValue>> things, int size, Set<String> itsAddress) {
    }

    // One series under way.
    private static final class Open {

        private final Shape shape;
        private final Creations.Creation creation;
        private final List<Planned> plan;
        private final ValueProvider values;
        private final Map<Integer, TestCase> sent = new HashMap<>();
        private final Map<Integer, InteractionId> exchanges = new HashMap<>();
        private final Map<Integer, Integer> statuses = new HashMap<>();
        private Interaction created;
        private Reply reply;
        private boolean over;

        private Open(Shape shape, Creations.Creation creation, List<Planned> plan,
                ValueProvider values) {
            this.shape = shape;
            this.creation = creation;
            this.plan = plan;
            this.values = values;
        }

        private Planned planned(int step) {
            return StepsOfASequence.step(plan, step);
        }

        private String createdBy() {
            return creation.creation().method() + " " + creation.creation().path();
        }
    }

    /** The next step of a series under way, not yet built. */
    static final class Next {

        private final Open open;
        private final int step;

        private Next(Open open, int step) {
            this.open = open;
            this.step = step;
        }

        Operation operation() {
            return planned().target().operation();
        }

        private Planned planned() {
            return open.planned(step);
        }

        @Override
        public String toString() {
            return "step " + step + " of " + open.shape.named() + " for " + open.createdBy();
        }
    }
}
