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
package io.restest.spec;

import io.restest.core.json.JsonValue;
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
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Merges shapes that a value must satisfy together into one.
 *
 * <p>What it finds contradictory, such as a string and an object, gives {@link NothingSchema}. What
 * it does not work out, such as which strings match two different patterns, gives an
 * {@link UnsupportedSchema}.
 *
 * <p>The {@code additionalProperties} of an object apply to the properties that only the other
 * declares: a closed object with {@code name}, merged with one that has an optional {@code id},
 * gives an {@code id} that is {@link NothingSchema}.
 */
final class AllOfMerger {

    private AllOfMerger() {
    }

    /** Merges the shapes in order; gives {@link AnySchema} for none. */
    static CanonicalSchema fold(List<CanonicalSchema> shapes) {
        if (shapes.isEmpty()) {
            return AnySchema.of();
        }
        CanonicalSchema folded = shapes.get(0);
        for (CanonicalSchema shape : shapes.subList(1, shapes.size())) {
            folded = merge(folded, shape);
        }
        return folded;
    }

    /**
     * Prefers the description and the default of {@code first}, unless {@code second} is an
     * {@link UnsupportedSchema}. Drops a default or an example when it can tell that the result
     * refuses it.
     */
    static CanonicalSchema merge(CanonicalSchema first, CanonicalSchema second) {
        return filterDefaultAndExamples(mergeShapes(first, second));
    }

    private static CanonicalSchema mergeShapes(CanonicalSchema first, CanonicalSchema second) {
        if (first instanceof UnsupportedSchema unreadable) {
            return unreadable;
        }
        if (second instanceof UnsupportedSchema unreadable) {
            return unreadable;
        }
        if (first instanceof NothingSchema || second instanceof NothingSchema) {
            return NothingSchema.of();
        }

        SchemaMetadata metadata = mergeMetadata(first.metadata(), second.metadata());
        if (haveDisjointEnumerations(first.metadata(), second.metadata(), metadata)) {
            return NothingSchema.of();
        }

        // With no type on one side, either side can allow null: a document may write nullable
        // beside an allOf or inside it.
        if (first instanceof AnySchema || second instanceof AnySchema) {
            CanonicalSchema typed = first instanceof AnySchema ? second : first;
            return withMetadata(typed, metadata.withNullable(
                    first.metadata().nullable() || second.metadata().nullable()));
        }

        if (first instanceof ChoiceSchema || second instanceof ChoiceSchema) {
            return new UnsupportedSchema(metadata, "this has to be a choice between shapes and "
                    + "something else at once, and working out what satisfies both is not "
                    + "supported yet");
        }
        return mergeTypedKinds(first, second, metadata);
    }

    private static CanonicalSchema mergeTypedKinds(CanonicalSchema first, CanonicalSchema second,
            SchemaMetadata metadata) {
        // No default here or in mergeDifferentKinds: a new kind must not compile unhandled.
        return switch (first) {
            case ObjectSchema left -> second instanceof ObjectSchema right
                    ? mergeObjects(left, right, metadata) : mergeDifferentKinds(second, metadata);
            case StringSchema left -> second instanceof StringSchema right
                    ? mergeStrings(left, right, metadata) : mergeDifferentKinds(second, metadata);
            case NumberSchema left -> second instanceof NumberSchema right
                    ? mergeNumbers(left, right, metadata) : mergeDifferentKinds(second, metadata);
            case ArraySchema left -> second instanceof ArraySchema right
                    ? mergeArrays(left, right, metadata) : mergeDifferentKinds(second, metadata);
            case BooleanSchema ignored -> second instanceof BooleanSchema
                    ? new BooleanSchema(metadata) : mergeDifferentKinds(second, metadata);
            case NullSchema ignored -> second instanceof NullSchema
                    ? new NullSchema(metadata) : mergeDifferentKinds(second, metadata);
            case SchemaReference left -> second instanceof SchemaReference right
                    ? mergeReferences(left, right, metadata)
                    : unsupportedReferenceAndShape(metadata);
            case AnySchema ignored -> throw answeredBefore(first);
            case NothingSchema ignored -> throw answeredBefore(first);
            case ChoiceSchema ignored -> throw answeredBefore(first);
            case UnsupportedSchema ignored -> throw answeredBefore(first);
        };
    }

    // Only for a first shape with a type, and a second one of another kind.
    private static CanonicalSchema mergeDifferentKinds(CanonicalSchema second,
            SchemaMetadata metadata) {
        return switch (second) {
            case SchemaReference ignored -> unsupportedReferenceAndShape(metadata);
            case ObjectSchema ignored -> NothingSchema.of();
            case StringSchema ignored -> NothingSchema.of();
            case NumberSchema ignored -> NothingSchema.of();
            case ArraySchema ignored -> NothingSchema.of();
            case BooleanSchema ignored -> NothingSchema.of();
            case NullSchema ignored -> NothingSchema.of();
            case AnySchema ignored -> throw answeredBefore(second);
            case NothingSchema ignored -> throw answeredBefore(second);
            case ChoiceSchema ignored -> throw answeredBefore(second);
            case UnsupportedSchema ignored -> throw answeredBefore(second);
        };
    }

    private static CanonicalSchema mergeReferences(SchemaReference first, SchemaReference second,
            SchemaMetadata metadata) {
        if (first.name().equals(second.name())) {
            return new SchemaReference(metadata, first.name());
        }
        return new UnsupportedSchema(metadata, "this has to be both '" + first.name() + "' and '"
                + second.name() + "' at once, and combining two shapes named elsewhere is not "
                + "supported yet");
    }

    private static UnsupportedSchema unsupportedReferenceAndShape(SchemaMetadata metadata) {
        return new UnsupportedSchema(metadata, "this has to be both a shape named elsewhere and "
                + "one written out in place, and combining those is not supported yet");
    }

    private static IllegalStateException answeredBefore(CanonicalSchema schema) {
        return new IllegalStateException("mergeShapes answers " + schema.getClass().getSimpleName()
                + " before comparing kinds");
    }

    private static CanonicalSchema mergeObjects(ObjectSchema first, ObjectSchema second,
            SchemaMetadata metadata) {
        Set<String> names = new LinkedHashSet<>(first.properties().keySet());
        names.addAll(second.properties().keySet());

        Map<String, CanonicalSchema> properties = new LinkedHashMap<>();
        for (String name : names) {
            CanonicalSchema inFirst = first.properties().get(name);
            CanonicalSchema inSecond = second.properties().get(name);
            if (inFirst != null && inSecond != null) {
                properties.put(name, merge(inFirst, inSecond));
            } else if (inFirst != null) {
                properties.put(name,
                        applyAdditionalProperties(inFirst, second.additionalProperties()));
            } else {
                properties.put(name,
                        applyAdditionalProperties(inSecond, first.additionalProperties()));
            }
        }

        Set<String> required = new LinkedHashSet<>(first.required());
        required.addAll(second.required());
        for (String name : required) {
            if (properties.get(name) instanceof NothingSchema) {
                return NothingSchema.of();
            }
        }

        Optional<Integer> minProperties = largest(first.minProperties(), second.minProperties());
        Optional<Integer> maxProperties = smallest(first.maxProperties(), second.maxProperties());
        if (isEmptyCountRange(minProperties, maxProperties)) {
            return NothingSchema.of();
        }

        return new ObjectSchema(metadata, properties, required,
                mergeAdditionalProperties(first.additionalProperties(), second.additionalProperties()),
                minProperties, maxProperties);
    }

    private static CanonicalSchema applyAdditionalProperties(CanonicalSchema shape,
            Optional<CanonicalSchema> additionalProperties) {
        return additionalProperties.map(additional -> merge(shape, additional)).orElse(shape);
    }

    private static Optional<CanonicalSchema> mergeAdditionalProperties(
            Optional<CanonicalSchema> first, Optional<CanonicalSchema> second) {
        if (first.isEmpty()) {
            return second;
        }
        if (second.isEmpty()) {
            return first;
        }
        return Optional.of(merge(first.get(), second.get()));
    }

    private static CanonicalSchema mergeStrings(StringSchema first, StringSchema second,
            SchemaMetadata metadata) {
        if (bothStatedDifferent(first.pattern(), second.pattern())) {
            return new UnsupportedSchema(metadata, "this has to match two different patterns at "
                    + "once ('" + first.pattern().orElseThrow() + "' and '"
                    + second.pattern().orElseThrow() + "'), and working out what satisfies both is "
                    + "not supported yet");
        }
        if (bothStatedDifferent(first.format(), second.format())) {
            return unsupportedTwoFormats(first.format().orElseThrow(),
                    second.format().orElseThrow(), metadata);
        }

        Optional<Integer> minLength = largest(first.minLength(), second.minLength());
        Optional<Integer> maxLength = smallest(first.maxLength(), second.maxLength());
        if (isEmptyCountRange(minLength, maxLength)) {
            return NothingSchema.of();
        }
        return new StringSchema(metadata, minLength, maxLength,
                first.pattern().or(second::pattern), first.format().or(second::format));
    }

    private static CanonicalSchema mergeNumbers(NumberSchema first, NumberSchema second,
            SchemaMetadata metadata) {
        if (bothStatedDifferent(first.format(), second.format())) {
            return unsupportedTwoFormats(first.format().orElseThrow(),
                    second.format().orElseThrow(), metadata);
        }
        if (bothStatedDifferent(first.multipleOf(), second.multipleOf())) {
            return new UnsupportedSchema(metadata, "this has to be a multiple of two different "
                    + "numbers at once (" + first.multipleOf().orElseThrow().toPlainString() + " and "
                    + second.multipleOf().orElseThrow().toPlainString() + "), and working out what "
                    + "satisfies both is not supported yet");
        }

        NumberKind kind = first.kind() == NumberKind.INTEGER || second.kind() == NumberKind.INTEGER
                ? NumberKind.INTEGER : NumberKind.NUMBER;
        Optional<BigDecimal> minimum = largestNumber(first.minimum(), second.minimum());
        Optional<BigDecimal> exclusiveMinimum =
                largestNumber(first.exclusiveMinimum(), second.exclusiveMinimum());
        Optional<BigDecimal> maximum = smallestNumber(first.maximum(), second.maximum());
        Optional<BigDecimal> exclusiveMaximum =
                smallestNumber(first.exclusiveMaximum(), second.exclusiveMaximum());
        if (boundsContradict(minimum, exclusiveMinimum, maximum, exclusiveMaximum)) {
            return NothingSchema.of();
        }
        return new NumberSchema(metadata, kind, minimum, exclusiveMinimum, maximum, exclusiveMaximum,
                first.multipleOf().or(second::multipleOf), first.format().or(second::format));
    }

    private static UnsupportedSchema unsupportedTwoFormats(String first, String second,
            SchemaMetadata metadata) {
        return new UnsupportedSchema(metadata, "this is written in two different formats at once ('"
                + first + "' and '" + second + "'), and working out what satisfies both is not "
                + "supported yet");
    }

    private static CanonicalSchema mergeArrays(ArraySchema first, ArraySchema second,
            SchemaMetadata metadata) {
        Optional<Integer> minItems = largest(first.minItems(), second.minItems());
        Optional<Integer> maxItems = smallest(first.maxItems(), second.maxItems());
        if (isEmptyCountRange(minItems, maxItems)) {
            return NothingSchema.of();
        }
        return new ArraySchema(metadata, merge(first.items(), second.items()), minItems, maxItems,
                first.uniqueItems() || second.uniqueItems());
    }

    private static SchemaMetadata mergeMetadata(SchemaMetadata first, SchemaMetadata second) {
        List<JsonValue> enumeration;
        if (first.enumeration().isEmpty()) {
            enumeration = second.enumeration();
        } else if (second.enumeration().isEmpty()) {
            enumeration = first.enumeration();
        } else {
            enumeration = new ArrayList<>(first.enumeration());
            enumeration.retainAll(second.enumeration());
        }
        Set<JsonValue> examples = new LinkedHashSet<>(first.examples());
        examples.addAll(second.examples());
        return new SchemaMetadata(
                first.description().or(second::description),
                first.nullable() && second.nullable(),
                enumeration,
                first.defaultValue().or(second::defaultValue),
                List.copyOf(examples),
                first.deprecated() || second.deprecated(),
                stricterAccess(first.access(), second.access()));
    }

    private static boolean haveDisjointEnumerations(SchemaMetadata first, SchemaMetadata second,
            SchemaMetadata merged) {
        return !first.enumeration().isEmpty() && !second.enumeration().isEmpty()
                && merged.enumeration().isEmpty();
    }

    private static SchemaMetadata.Access stricterAccess(SchemaMetadata.Access first,
            SchemaMetadata.Access second) {
        if (first == second || second == SchemaMetadata.Access.READ_WRITE) {
            return first;
        }
        if (first == SchemaMetadata.Access.READ_WRITE) {
            return second;
        }
        // One is only returned, the other only sent: READ_ONLY, so that RESTest invents no value.
        return SchemaMetadata.Access.READ_ONLY;
    }

    private static CanonicalSchema withMetadata(CanonicalSchema schema, SchemaMetadata metadata) {
        return switch (schema) {
            case ObjectSchema o -> new ObjectSchema(metadata, o.properties(), o.required(),
                    o.additionalProperties(), o.minProperties(), o.maxProperties());
            case StringSchema s -> new StringSchema(metadata, s.minLength(), s.maxLength(),
                    s.pattern(), s.format());
            case NumberSchema n -> new NumberSchema(metadata, n.kind(), n.minimum(),
                    n.exclusiveMinimum(), n.maximum(), n.exclusiveMaximum(), n.multipleOf(),
                    n.format());
            case ArraySchema a -> new ArraySchema(metadata, a.items(), a.minItems(), a.maxItems(),
                    a.uniqueItems());
            case BooleanSchema ignored -> new BooleanSchema(metadata);
            case NullSchema ignored -> new NullSchema(metadata);
            case AnySchema ignored -> new AnySchema(metadata);
            case NothingSchema ignored -> NothingSchema.of();
            case ChoiceSchema c -> new ChoiceSchema(metadata, c.alternatives());
            case SchemaReference r -> new SchemaReference(metadata, r.name());
            case UnsupportedSchema u -> new UnsupportedSchema(metadata, u.reason());
        };
    }

    private static <T extends Comparable<T>> boolean bothStatedDifferent(Optional<T> first,
            Optional<T> second) {
        return first.isPresent() && second.isPresent()
                && first.get().compareTo(second.get()) != 0;
    }

    private static Optional<Integer> largest(Optional<Integer> first, Optional<Integer> second) {
        return first.isEmpty() ? second
                : second.isEmpty() ? first : Optional.of(Math.max(first.get(), second.get()));
    }

    private static Optional<Integer> smallest(Optional<Integer> first, Optional<Integer> second) {
        return first.isEmpty() ? second
                : second.isEmpty() ? first : Optional.of(Math.min(first.get(), second.get()));
    }

    private static Optional<BigDecimal> largestNumber(Optional<BigDecimal> first,
            Optional<BigDecimal> second) {
        return first.isEmpty() ? second
                : second.isEmpty() ? first : Optional.of(first.get().max(second.get()));
    }

    private static Optional<BigDecimal> smallestNumber(Optional<BigDecimal> first,
            Optional<BigDecimal> second) {
        return first.isEmpty() ? second
                : second.isEmpty() ? first : Optional.of(first.get().min(second.get()));
    }

    private static boolean isEmptyCountRange(Optional<Integer> lower, Optional<Integer> upper) {
        return lower.isPresent() && upper.isPresent() && lower.get() > upper.get();
    }

    private static boolean boundsContradict(Optional<BigDecimal> minimum,
            Optional<BigDecimal> exclusiveMinimum, Optional<BigDecimal> maximum,
            Optional<BigDecimal> exclusiveMaximum) {
        return isEmptyRange(minimum, maximum, false)
                || isEmptyRange(exclusiveMinimum, maximum, true)
                || isEmptyRange(minimum, exclusiveMaximum, true)
                || isEmptyRange(exclusiveMinimum, exclusiveMaximum, true);
    }

    private static CanonicalSchema filterDefaultAndExamples(CanonicalSchema schema) {
        SchemaMetadata stated = schema.metadata();
        Optional<JsonValue> keptDefault = stated.defaultValue()
                .filter(value -> accepts(schema, value));
        List<JsonValue> keptExamples = stated.examples().stream()
                .filter(value -> accepts(schema, value))
                .toList();
        if (keptDefault.equals(stated.defaultValue())
                && keptExamples.size() == stated.examples().size()) {
            return schema;
        }
        return withMetadata(schema, new SchemaMetadata(stated.description(), stated.nullable(),
                stated.enumeration(), keptDefault, keptExamples, stated.deprecated(),
                stated.access()));
    }

    // Also true when it cannot tell, such as inside an array or an object, or for a reference.
    private static boolean accepts(CanonicalSchema schema, JsonValue value) {
        if (value instanceof JsonValue.JsonNull && schema.metadata().nullable()) {
            return true;
        }
        List<JsonValue> allowed = schema.metadata().enumeration();
        if (!allowed.isEmpty() && !allowed.contains(value)) {
            return false;
        }
        return switch (schema) {
            case NothingSchema ignored -> false;
            case StringSchema text -> value instanceof JsonValue.JsonString string
                    && withinLength(string.value(), text) && matchesPattern(string.value(), text);
            case NumberSchema number -> value instanceof JsonValue.JsonNumber amount
                    && withinBounds(amount.value(), number);
            case BooleanSchema ignored -> value instanceof JsonValue.JsonBoolean;
            case NullSchema ignored -> value instanceof JsonValue.JsonNull;
            case ArraySchema ignored -> value instanceof JsonValue.JsonArray;
            case ObjectSchema ignored -> value instanceof JsonValue.JsonObject;
            case ChoiceSchema choice -> choice.alternatives().stream()
                    .anyMatch(alternative -> accepts(alternative, value));
            case AnySchema ignored -> true;
            case SchemaReference ignored -> true;
            case UnsupportedSchema ignored -> true;
        };
    }

    private static boolean withinLength(String value, StringSchema schema) {
        int length = value.codePointCount(0, value.length());
        return schema.minLength().map(minimum -> length >= minimum).orElse(true)
                && schema.maxLength().map(maximum -> length <= maximum).orElse(true);
    }

    private static boolean matchesPattern(String value, StringSchema schema) {
        if (schema.pattern().isEmpty()) {
            return true;
        }
        try {
            return Pattern.compile(schema.pattern().get()).matcher(value).find();
        } catch (PatternSyntaxException cannotBeJudged) {
            return true;
        }
    }

    private static boolean withinBounds(BigDecimal value, NumberSchema schema) {
        if (schema.kind() == NumberKind.INTEGER && value.stripTrailingZeros().scale() > 0) {
            return false;
        }
        if (schema.minimum().map(bound -> value.compareTo(bound) < 0).orElse(false)
                || schema.maximum().map(bound -> value.compareTo(bound) > 0).orElse(false)
                || schema.exclusiveMinimum().map(bound -> value.compareTo(bound) <= 0).orElse(false)
                || schema.exclusiveMaximum().map(bound -> value.compareTo(bound) >= 0).orElse(false)) {
            return false;
        }
        return schema.multipleOf()
                .map(factor -> value.remainder(factor).compareTo(BigDecimal.ZERO) == 0)
                .orElse(true);
    }

    private static boolean isEmptyRange(Optional<BigDecimal> lower, Optional<BigDecimal> upper,
            boolean exclusive) {
        if (lower.isEmpty() || upper.isEmpty()) {
            return false;
        }
        int order = lower.get().compareTo(upper.get());
        return order > 0 || (exclusive && order == 0);
    }
}
