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

import io.restest.core.execution.ValueOrigin;
import io.restest.core.gen.GeneratedValue;
import io.restest.core.gen.ValueProvider;
import io.restest.core.gen.ValueRequest;
import io.restest.core.json.JsonValue;
import io.restest.core.model.ApiModel;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.OperationId;
import io.restest.core.model.Parameter;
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
import io.restest.core.schema.SchemaMetadata;
import io.restest.core.schema.SchemaReference;
import io.restest.core.schema.StringSchema;
import io.restest.core.schema.UnsupportedSchema;
import io.restest.core.settings.GenerationSettings;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.random.RandomGenerator;
import java.util.stream.Stream;

/**
 * Invents a value from its schema: within its lengths, item counts, bounds and step, matching its
 * pattern where it can read it, trying its format, and with the required properties of an object
 * that are not {@code readOnly}.
 *
 * <p>It asks {@code inside} first for each value below the requested one: the properties of an
 * object, the elements of a list, the alternatives of a choice and the schema a reference names.
 * In the body of a {@code POST}, while {@code generation.freshWhereMade} is on, it passes over,
 * with probability {@code freshWhereMadeChance}, the values the API returned for properties not
 * named like identifiers, so that a new thing is not a copy of one that exists. It declines a
 * schema it cannot read, and a minimum length over {@code longestString} or a minimum item count
 * over {@code mostItems}. An instance caches what it reads and is not safe for several threads.
 */
public final class RandomValueProvider implements ValueProvider {

    private static final String LETTERS =
            "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";

    private final ApiModel model;
    private final RandomGenerator random;
    private final ValueProvider inside;
    private final GenerationSettings settings;
    private final Map<Spelling, Optional<MatchingStrings>> spellings;
    // Worked out once per key: a parameter's name and description do not change during a run.
    private final Map<ImpliedFormatKey, Optional<ImpliedFormats.Implied>> implied;
    private final Map<OperationId, Boolean> makesSomething = new HashMap<>();
    private RandomValueProvider creationValueProvider;

    private record ImpliedFormatKey(OperationId operation, ParameterLocation location, String name,
            Optional<String> beside) {
    }

    /**
     * With the default settings, asking about nested values only the enumeration and the default
     * their schema states.
     */
    public RandomValueProvider(ApiModel model, RandomGenerator random) {
        this(model, random, new DeclaredValueProvider(random));
    }

    /**
     * With the default settings.
     *
     * @param inside asked about each such value before it is invented
     */
    public RandomValueProvider(ApiModel model, RandomGenerator random, ValueProvider inside) {
        this(model, random, inside, GenerationSettings.defaults());
    }

    public RandomValueProvider(ApiModel model, RandomGenerator random, ValueProvider inside,
            GenerationSettings settings) {
        this(model, random, inside, settings, new LinkedHashMap<>(), new LinkedHashMap<>());
    }

    // Shares its caches with the copy that passes over what the API returned, so that each pattern
    // and key is read once.
    private RandomValueProvider(ApiModel model, RandomGenerator random, ValueProvider inside,
            GenerationSettings settings, Map<Spelling, Optional<MatchingStrings>> spellings,
            Map<ImpliedFormatKey, Optional<ImpliedFormats.Implied>> implied) {
        this.model = Objects.requireNonNull(model, "model");
        this.random = Objects.requireNonNull(random, "random");
        this.inside = Objects.requireNonNull(inside, "inside");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.spellings = spellings;
        this.implied = implied;
    }

    @Override
    public Optional<GeneratedValue> offer(ValueRequest request) {
        Objects.requireNonNull(request, "request");
        RandomValueProvider inventing =
                usesCreationProvider(request) ? creationValueProvider() : this;
        return inventing.invented(request);
    }

    // Whether to invent this body with creationValueProvider(), decided once for the whole body. A
    // number is drawn only when freshWhereMade is on and this is the whole body of a POST.
    private boolean usesCreationProvider(ValueRequest request) {
        return settings.freshWhereMade()
                && request.location() == ParameterLocation.BODY
                // The body as a whole. A part of one asked about on its own - one value of a thing
                // the API returned, being replaced - belongs to a body somebody else decided.
                && request.path().equals(ValueRequest.THE_BODY)
                && makesSomething(request.operation())
                && random.nextDouble() < settings.freshWhereMadeChance();
    }

    private boolean makesSomething(OperationId operation) {
        return makesSomething.computeIfAbsent(operation, id -> model.operation(id)
                .filter(found -> found.method() == HttpMethod.POST)
                .isPresent());
    }

    private RandomValueProvider creationValueProvider() {
        if (creationValueProvider == null) {
            creationValueProvider = new RandomValueProvider(model, random,
                    new CreationValueFilter(inside), settings, spellings, implied);
        }
        return creationValueProvider;
    }

    private Optional<GeneratedValue> invented(ValueRequest request) {
        // Invented again while it cannot be sent, such as an empty value for the path or a line
        // break for a header. A schema that yields nothing else runs out of attempts and offers
        // nothing, rather than a value whose request would be thrown away.
        for (int attempt = 0; attempt < settings.sendableAttempts(); attempt++) {
            Optional<JsonValue> invented = value(request, request.schema(), 0);
            if (invented.isEmpty()) {
                return Optional.empty();
            }
            if (RequestBuilder.canBeSentFrom(invented.get(), request.location())) {
                return Optional.of(GeneratedValue.generatedBy(invented.get(), name()));
            }
        }
        return Optional.empty();
    }

    @Override
    public String name() {
        return "random";
    }

    private Optional<JsonValue> value(ValueRequest request, CanonicalSchema schema, int depth) {
        if (depth > settings.hardNestingDepth()) {
            return Optional.empty();
        }
        // A reference shows no enumeration of the schema it names, so a source that defers to a
        // closed list would answer. named() asks about the schema it names instead.
        if (depth > 0 && !(schema instanceof SchemaReference)) {
            Optional<GeneratedValue> known = inside.offer(request.about(schema));
            if (known.isPresent()) {
                return Optional.of(known.get().value());
            }
        }
        // A nullable value is null one draw in nullInOneIn, but never in the path, where it would
        // address another resource.
        if (schema.metadata().nullable() && request.location() != ParameterLocation.PATH
                && settings.nullInOneIn() > 0
                && random.nextInt(settings.nullInOneIn()) == 0) {
            return Optional.of(JsonValue.NULL);
        }
        return switch (schema) {
            case StringSchema string -> text(Optional.of(request), string);
            case NumberSchema number -> number(number);
            case BooleanSchema ignored -> Optional.of(JsonValue.of(random.nextBoolean()));
            case NullSchema ignored -> Optional.of(JsonValue.NULL);
            case ArraySchema array -> list(request, array, depth);
            case ObjectSchema object -> object(request, object, depth);
            case AnySchema ignored -> Optional.of(anything());
            case ChoiceSchema choice -> oneOfTheShapes(request, choice, depth);
            case SchemaReference reference -> named(request, reference, depth);
            // No value satisfies a NothingSchema, and an unsupported schema is not guessed at.
            case NothingSchema ignored -> Optional.empty();
            case UnsupportedSchema ignored -> Optional.empty();
        };
    }

    // Tried in order: the format, the one the name or description implies, then the pattern or,
    // without one, a word; the pattern vets both formats. An unreadable pattern is ignored, and a
    // readable one that nothing of an allowed length matches leaves no value.
    private Optional<JsonValue> text(Optional<ValueRequest> asked, StringSchema schema) {
        // In long: maxLength may be 2147483647, the default of a Java @Size, and int sums overflow.
        long stated = schema.maxLength().map(Integer::longValue).orElse(Long.MAX_VALUE);
        // At least one character unless minLength says otherwise, and never more than maxLength.
        long lowest = Math.min(schema.minLength().orElse(1), stated);
        if (lowest > settings.longestString()) {
            return Optional.empty();
        }

        // The allowed lengths start at minLength, or 0, and only the preferred ones at lowest, so
        // that a pattern matching nothing but the empty string still gets a value.
        Optional<MatchingStrings> spelling = schema.pattern().flatMap(rule -> spellingsFor(rule,
                new MatchLength(schema.minLength().orElse(0), stated),
                new MatchLength(lowest, longestWorthSending(lowest, stated))));

        Optional<String> ofTheKindNamed = schema.format()
                .flatMap(kind -> FormattedStrings.of(kind, random))
                .filter(value -> value.length() >= lowest && value.length() <= stated)
                .filter(value -> spelling.map(rule -> rule.allows(value)).orElse(true));
        if (ofTheKindNamed.isPresent()) {
            return ofTheKindNamed.map(JsonValue::of);
        }

        Optional<String> ofTheKindImplied = asked.flatMap(request ->
                ofTheKindImplied(request, schema, lowest, stated, spelling));
        if (ofTheKindImplied.isPresent()) {
            return ofTheKindImplied.map(JsonValue::of);
        }

        if (spelling.isPresent()) {
            return spelling.get().next(random).map(JsonValue::of);
        }
        return Optional.of(JsonValue.of(word(lowest, stated)));
    }

    private static final String ONLY_HIDDEN = "password";

    // Draws a value of the kind the name or description implies, only where no kind, closed list or
    // sample is given, any of which says more than a name could; a password is marked only to be
    // hidden, so it is still read by its name. A name nothing implies draws nothing from random.
    private Optional<String> ofTheKindImplied(ValueRequest request, StringSchema schema,
            long lowest, long stated, Optional<MatchingStrings> spelling) {
        if (!settings.impliedFormats()
                || schema.format().filter(format -> !format.equals(ONLY_HIDDEN)).isPresent()
                || !schema.metadata().enumeration().isEmpty()
                || !schema.metadata().examples().isEmpty() || !request.examples().isEmpty()) {
            return Optional.empty();
        }
        ImpliedFormatKey key = new ImpliedFormatKey(request.operation(), request.location(), request.name(),
                schema.metadata().description());
        Optional<ImpliedFormats.Implied> kind = implied.computeIfAbsent(key,
                ignored -> ImpliedFormats.of(request.name(), descriptionOf(request, schema)));
        if (kind.isEmpty() || random.nextDouble() >= settings.impliedFormatChance()) {
            return Optional.empty();
        }
        return Optional.of(kind.get().valueFor(random))
                .filter(value -> value.length() >= lowest && value.length() <= stated)
                .filter(value -> spelling.map(rule -> rule.allows(value)).orElse(true));
    }

    private String descriptionOf(ValueRequest request, StringSchema schema) {
        Optional<String> beside = schema.metadata().description();
        if (beside.isPresent() || request.location() == ParameterLocation.BODY) {
            return beside.orElse("");
        }
        return model.operation(request.operation())
                .flatMap(operation -> operation.parameters().stream()
                        .filter(parameter -> parameter.name().equals(request.name())
                                && parameter.location() == request.location())
                        .findFirst())
                .flatMap(Parameter::description)
                .orElse("");
    }

    // Read once for each pattern and pair of lengths: reading parses the pattern.
    private Optional<MatchingStrings> spellingsFor(String rule, MatchLength allowed,
            MatchLength preferred) {
        return spellings.computeIfAbsent(new Spelling(rule, allowed, preferred), asked ->
                MatchingStrings.reading(asked.rule(), asked.allowed(), asked.preferred(),
                        settings, random));
    }

    // The lengths are part of the key: the same pattern asked for forty characters and for three
    // gives different answers.
    private record Spelling(String rule, MatchLength allowed, MatchLength preferred) {
    }

    private long longestWorthSending(long lowest, long stated) {
        return Math.min(stated, Math.max(lowest, settings.usualLongestString()));
    }

    private String word(long lowest, long stated) {
        long highest = longestWorthSending(lowest, stated);
        long length = lowest == highest ? lowest
                : lowest + random.nextLong(highest - lowest + 1);

        StringBuilder value = new StringBuilder((int) length);
        for (long i = 0; i < length; i++) {
            value.append(LETTERS.charAt(random.nextInt(LETTERS.length())));
        }
        return value.toString();
    }

    // Draws among the rungs from the lowest to the highest allowed: whole numbers, multiples of
    // multipleOf, or decimals with the most places of decimalPlaces and the bounds, one more when
    // no rung fits otherwise. Empty when none fits then.
    private Optional<JsonValue> number(NumberSchema schema) {
        BigDecimal rung = rungOf(schema);
        Optional<Ends> ends = ends(schema, rung);
        boolean decimalsWithoutAStep =
                schema.kind() != NumberKind.INTEGER && schema.multipleOf().isEmpty();
        if (ends.isEmpty() && decimalsWithoutAStep) {
            // Two limits that must both be passed, say 0 and 0.01, leave no hundredth between
            // them but do leave a thousandth. One more place is enough for any two that differ.
            rung = rung.movePointLeft(1);
            ends = ends(schema, rung);
        }
        if (ends.isEmpty()) {
            return Optional.empty();
        }

        // Both ends are rungs, so the distance between them is a whole number of rungs. One draw
        // picks one of them, the top one included, each as likely as any other.
        BigDecimal lowest = ends.get().lowest();
        BigDecimal rungs = ends.get().highest().subtract(lowest)
                .divide(rung, 0, RoundingMode.UNNECESSARY).add(BigDecimal.ONE);
        BigDecimal chosen = rungs.multiply(BigDecimal.valueOf(random.nextDouble()))
                .setScale(0, RoundingMode.FLOOR);
        return Optional.of(JsonValue.of(lowest.add(chosen.multiply(rung))));
    }

    private record Ends(BigDecimal lowest, BigDecimal highest) {
    }

    // With no minimum, numbers start at lowestNumber, or roomAboveIt below a maximum under it; with
    // no maximum, they end roomAboveIt above the larger of the minimum and lowestNumber.
    private Optional<Ends> ends(NumberSchema schema, BigDecimal rung) {
        Optional<BigDecimal> bottom = tighter(
                schema.minimum().map(bound -> atOrAbove(bound, rung)),
                schema.exclusiveMinimum().map(bound -> atOrBelow(bound, rung).add(rung)), true);
        Optional<BigDecimal> top = tighter(
                schema.maximum().map(bound -> atOrBelow(bound, rung)),
                schema.exclusiveMaximum().map(bound -> atOrAbove(bound, rung).subtract(rung)),
                false);
        BigDecimal usualStart = settings.lowestNumber();
        boolean deriveMinimumFromMaximum =
                bottom.isEmpty() && top.isPresent() && top.get().compareTo(usualStart) < 0;
        BigDecimal lowest = bottom.orElseGet(() -> atOrAbove(deriveMinimumFromMaximum
                ? top.get().subtract(settings.roomAboveIt()) : usualStart, rung));
        BigDecimal highest = top.orElseGet(() ->
                atOrBelow(lowest.max(usualStart).add(settings.roomAboveIt()), rung));
        return lowest.compareTo(highest) > 0 ? Optional.empty()
                : Optional.of(new Ends(lowest, highest));
    }

    // An integer with a multipleOf of 1.5 takes the smallest whole multiple, 3, as its rung.
    private BigDecimal rungOf(NumberSchema schema) {
        boolean whole = schema.kind() == NumberKind.INTEGER;
        if (schema.multipleOf().isPresent()) {
            BigDecimal step = schema.multipleOf().get().stripTrailingZeros();
            if (!whole || step.scale() <= 0) {
                return step;
            }
            BigInteger digits = step.unscaledValue();
            return new BigDecimal(digits.divide(digits.gcd(BigInteger.TEN.pow(step.scale()))));
        }
        if (whole) {
            return BigDecimal.ONE;
        }
        int places = Stream.of(schema.minimum(), schema.exclusiveMinimum(), schema.maximum(),
                        schema.exclusiveMaximum())
                .flatMap(Optional::stream)
                .mapToInt(BigDecimal::scale)
                .reduce(settings.decimalPlaces(), Math::max);
        return BigDecimal.ONE.movePointLeft(places);
    }

    private static BigDecimal atOrAbove(BigDecimal value, BigDecimal rung) {
        return value.divide(rung, 0, RoundingMode.CEILING).multiply(rung);
    }

    private static BigDecimal atOrBelow(BigDecimal value, BigDecimal rung) {
        return value.divide(rung, 0, RoundingMode.FLOOR).multiply(rung);
    }

    private static Optional<BigDecimal> tighter(Optional<BigDecimal> inclusive,
            Optional<BigDecimal> fromExclusive, boolean lowerSide) {
        if (inclusive.isEmpty() || fromExclusive.isEmpty()) {
            return inclusive.or(() -> fromExclusive);
        }
        return Optional.of(lowerSide
                ? inclusive.get().max(fromExclusive.get())
                : inclusive.get().min(fromExclusive.get()));
    }

    private Optional<JsonValue> list(ValueRequest request, ArraySchema schema, int depth) {
        int stated = schema.maxItems().orElse(Integer.MAX_VALUE);
        // One item unless minItems says otherwise, none from optionalNestingDepth on, and never
        // more than maxItems.
        int lowest = Math.min(
                schema.minItems().orElse(depth >= settings.optionalNestingDepth() ? 0 : 1), stated);
        if (lowest > settings.mostItems()) {
            return Optional.empty();
        }
        int highest = Math.min(stated, Math.max(lowest, settings.usualMostItems()));
        int wanted = depth >= settings.optionalNestingDepth() || lowest == highest
                ? lowest
                : lowest + random.nextInt(highest - lowest + 1);

        List<JsonValue> elements = new ArrayList<>(wanted);
        for (int i = 0; i < wanted; i++) {
            Optional<JsonValue> element = element(request, schema, depth, elements);
            if (element.isEmpty()) {
                break;
            }
            elements.add(element.get());
        }
        return elements.size() >= lowest ? Optional.of(JsonValue.array(elements)) : Optional.empty();
    }

    // A repeat in a list of unique items is drawn again, up to uniqueAttempts times: two booleans
    // that must differ need it.
    private Optional<JsonValue> element(ValueRequest request, ArraySchema schema, int depth,
            List<JsonValue> already) {
        int attempts = schema.uniqueItems() ? settings.uniqueAttempts() : 1;
        for (int attempt = 0; attempt < attempts; attempt++) {
            Optional<JsonValue> element =
                    value(request.aboutAPieceOf(schema.items()), schema.items(), depth + 1);
            if (element.isEmpty()) {
                return Optional.empty();
            }
            if (!schema.uniqueItems() || !already.contains(element.get())) {
                return element;
            }
        }
        return Optional.empty();
    }

    private Optional<JsonValue> object(ValueRequest request, ObjectSchema schema, int depth) {
        int fewest = schema.minProperties().orElse(0);
        int most = schema.maxProperties().orElse(Integer.MAX_VALUE);
        if (schema.required().size() > most) {
            return Optional.empty();
        }

        Map<String, JsonValue> members = new LinkedHashMap<>();
        List<Map.Entry<String, CanonicalSchema>> optional = new ArrayList<>();
        for (Map.Entry<String, CanonicalSchema> property : schema.properties().entrySet()) {
            // Not sent even when required: OpenAPI 3.0 says required takes effect on the response
            // only for a readOnly property (Schema Object, readOnly).
            if (property.getValue().metadata().access() == SchemaMetadata.Access.READ_ONLY) {
                continue;
            }
            if (schema.isRequired(property.getKey())) {
                Optional<JsonValue> value =
                        value(request.about(property.getKey(), property.getValue()), depth + 1);
                if (value.isEmpty()) {
                    // A property the API insists on and nothing can satisfy makes the whole object
                    // impossible; saying so beats sending an object that is knowingly incomplete.
                    return Optional.empty();
                }
                members.put(property.getKey(), value.get());
            } else {
                optional.add(property);
            }
        }

        for (Map.Entry<String, CanonicalSchema> property : optional) {
            boolean needed = members.size() < fewest;
            boolean wanted = depth < settings.optionalNestingDepth()
                    && random.nextDouble() < settings.optionalPropertyChance();
            if (members.size() >= most || (!needed && !wanted)) {
                continue;
            }
            value(request.about(property.getKey(), property.getValue()), depth + 1)
                    .ifPresent(value -> members.put(property.getKey(), value));
        }

        // A specification can insist on more properties than it names, which only a value with
        // properties of its own invention can satisfy - and only if the API allows those at all.
        for (int extra = 1; members.size() < fewest && !schema.isClosed(); extra++) {
            CanonicalSchema shape = schema.additionalProperties().orElseGet(AnySchema::of);
            Optional<JsonValue> value = value(request.about("extra" + extra, shape), depth + 1);
            if (value.isEmpty()) {
                break;
            }
            members.put("extra" + extra, value.get());
        }
        return members.size() >= fewest ? Optional.of(JsonValue.object(members)) : Optional.empty();
    }

    private Optional<JsonValue> value(ValueRequest request, int depth) {
        return value(request, request.schema(), depth);
    }

    private JsonValue anything() {
        return switch (random.nextInt(4)) {
            case 0 -> JsonValue.of(random.nextBoolean());
            case 1 -> JsonValue.of(random.nextInt(1000));
            // A word with no place to imply anything from.
            default -> text(Optional.empty(), StringSchema.of()).orElse(JsonValue.of("value"));
        };
    }

    // Starts at a random alternative, so that any can come first, and goes on to the next while
    // one gives nothing: a value of any alternative satisfies the choice.
    private Optional<JsonValue> oneOfTheShapes(ValueRequest request, ChoiceSchema choice,
            int depth) {
        List<CanonicalSchema> shapes = new ArrayList<>(choice.alternatives());
        // No null in the path, as in value(): it would address another resource.
        if (request.location() == ParameterLocation.PATH) {
            shapes.removeIf(shape -> shape instanceof NullSchema);
        }
        if (shapes.isEmpty()) {
            return Optional.empty();
        }
        int chosen = random.nextInt(shapes.size());
        for (int tried = 0; tried < shapes.size(); tried++) {
            Optional<JsonValue> value =
                    value(request, shapes.get((chosen + tried) % shapes.size()), depth + 1);
            if (value.isPresent()) {
                return value;
            }
        }
        return Optional.empty();
    }

    private Optional<JsonValue> named(ValueRequest request, SchemaReference reference, int depth) {
        Optional<CanonicalSchema> shape = model.resolve(reference);
        if (shape.isEmpty()) {
            return Optional.empty();
        }
        ValueRequest about = request.aboutTheShapeNamed(reference.name(), shape.get());
        if (depth >= settings.optionalNestingDepth()) {
            // Nothing more is invented this deep, but inside may still know the value, as it is
            // asked about a schema written out in place at the same depth.
            return inside.offer(about).map(GeneratedValue::value);
        }
        return value(about, shape.get(), depth + 1);
    }

    // Passes over a value the API returned unless the property is named like one identifier or
    // several: a copied user name can get a registration refused, while ownerId must name an owner.
    private static final class CreationValueFilter implements ValueProvider {

        private final ValueProvider inside;

        CreationValueFilter(ValueProvider inside) {
            this.inside = inside;
        }

        @Override
        public Optional<GeneratedValue> offer(ValueRequest request) {
            Optional<GeneratedValue> known = inside.offer(request);
            if (known.isPresent() && known.get().origin() instanceof ValueOrigin.Derived
                    && !namesAnExistingThing(request.name())) {
                return Optional.empty();
            }
            return known;
        }

        private static boolean namesAnExistingThing(String name) {
            return ResourceNames.looksLikeAnIdentifier(name)
                    || ResourceNames.looksLikeSeveralIdentifiers(name);
        }
    }
}
