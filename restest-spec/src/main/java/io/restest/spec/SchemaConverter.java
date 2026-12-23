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

import io.restest.core.json.JsonException;
import io.restest.core.json.JsonText;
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
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.media.Schema;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoField;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Converts a {@code swagger-parser} schema into a {@link CanonicalSchema}. */
final class SchemaConverter {

    // RFC 3339 requires the seconds, and OffsetDateTime.toString prints 10:00:00 as 10:00.
    private static final DateTimeFormatter RFC_3339_DATE_TIME = new DateTimeFormatterBuilder()
            .append(DateTimeFormatter.ISO_LOCAL_DATE)
            .appendLiteral('T')
            .appendValue(ChronoField.HOUR_OF_DAY, 2)
            .appendLiteral(':')
            .appendValue(ChronoField.MINUTE_OF_HOUR, 2)
            .appendLiteral(':')
            .appendValue(ChronoField.SECOND_OF_MINUTE, 2)
            .appendFraction(ChronoField.NANO_OF_SECOND, 0, 9, true)
            .appendOffsetId()
            .toFormatter(Locale.ROOT);

    private SchemaConverter() {
    }

    /**
     * The canonical shape of a schema, or {@link AnySchema} for {@code null}.
     *
     * @param components where an {@code allOf} looks up the schemas it names; may be {@code null}
     * @throws IllegalArgumentException if the model refuses the schema, such as for a
     *     {@code minLength} over its {@code maxLength}
     */
    static CanonicalSchema convert(Schema<?> schema, Components components) {
        return convert(schema, components, new AllOfExpansion());
    }

    private static CanonicalSchema convert(Schema<?> schema, Components components,
            AllOfExpansion expansion) {
        if (schema == null) {
            return AnySchema.of();
        }
        if (schema.get$ref() != null) {
            return new SchemaReference(metadataOf(schema), refName(schema.get$ref()));
        }
        SchemaMetadata metadata = metadataOf(schema);
        if (schema.getEnum() != null && schema.getEnum().size() != metadata.enumeration().size()) {
            // Without the missing value, the list would refuse something the document allows.
            return new UnsupportedSchema(metadata, "one of the values this is allowed to take could "
                    + "not be read, so the list of them would be shorter than the document's");
        }
        Optional<String> unsupportedReason = unsupportedCompositionReason(schema);
        if (unsupportedReason.isPresent()) {
            return new UnsupportedSchema(metadata, unsupportedReason.get());
        }
        if (isNonEmpty(schema.getOneOf())) {
            return convertChoice(schema.getOneOf(), schema, metadata, components, expansion);
        }
        if (isNonEmpty(schema.getAnyOf())) {
            return convertChoice(schema.getAnyOf(), schema, metadata, components, expansion);
        }
        if (isNonEmpty(schema.getAllOf())) {
            return convertAllOf(schema, components, expansion);
        }
        return convertWithoutComposition(schema, metadata, components, expansion);
    }

    private static CanonicalSchema convertWithoutComposition(Schema<?> schema,
            SchemaMetadata metadata, Components components, AllOfExpansion expansion) {
        if (schema.getPrefixItems() != null && !schema.getPrefixItems().isEmpty()) {
            return new UnsupportedSchema(metadata, "a tuple-form array, where each element has its "
                    + "own declared shape (prefixItems), is not supported yet");
        }
        Set<String> nonNullTypes = nonNullTypes(schema);
        if (nonNullTypes.size() > 1) {
            return new UnsupportedSchema(metadata, "a value declared as one of several plain JSON "
                    + "Schema types (" + String.join(", ", nonNullTypes) + ") is not supported yet");
        }
        String type = effectiveType(schema);
        return switch (type) {
            case "object" -> convertObject(schema, metadata, components, expansion);
            case "array" -> convertArray(schema, metadata, components, expansion);
            case "string" -> convertString(schema, metadata);
            case "integer" -> convertNumber(schema, metadata, NumberKind.INTEGER);
            case "number" -> convertNumber(schema, metadata, NumberKind.NUMBER);
            case "boolean" -> new BooleanSchema(metadata);
            case "null" -> new NullSchema(metadata);
            case null -> new AnySchema(metadata);
            default -> new UnsupportedSchema(metadata, "an unrecognised schema type: '" + type + "'");
        };
    }

    /**
     * Whether the shape is, holds or refers to an {@link UnsupportedSchema}. A reference to a name
     * that {@code schemas} does not declare counts as one.
     */
    static boolean hasUnsupportedConstruct(CanonicalSchema schema, Map<String, CanonicalSchema> schemas) {
        return hasUnsupportedConstruct(schema, schemas, new HashSet<>());
    }

    private static boolean hasUnsupportedConstruct(CanonicalSchema schema,
            Map<String, CanonicalSchema> schemas, Set<String> visited) {
        return switch (schema) {
            case UnsupportedSchema u -> true;
            case ObjectSchema o -> o.properties().values().stream()
                    .anyMatch(v -> hasUnsupportedConstruct(v, schemas, visited))
                    || o.additionalProperties().map(v -> hasUnsupportedConstruct(v, schemas, visited))
                            .orElse(false);
            case ArraySchema a -> hasUnsupportedConstruct(a.items(), schemas, visited);
            case ChoiceSchema c -> c.alternatives().stream()
                    .anyMatch(shape -> hasUnsupportedConstruct(shape, schemas, visited));
            case SchemaReference r -> {
                if (!visited.add(r.name())) {
                    yield false;
                }
                CanonicalSchema target = schemas.get(r.name());
                yield target == null || hasUnsupportedConstruct(target, schemas, visited);
            }
            case AnySchema ignored -> false;
            case BooleanSchema ignored -> false;
            case NothingSchema ignored -> false;
            case NullSchema ignored -> false;
            case NumberSchema ignored -> false;
            case StringSchema ignored -> false;
        };
    }

    private static Optional<String> unsupportedCompositionReason(Schema<?> schema) {
        if (isNonEmpty(schema.getOneOf()) && isNonEmpty(schema.getAnyOf())) {
            return Optional.of("a value offering two separate choices of shape (oneOf and anyOf at "
                    + "once) is not supported yet");
        }
        if ((isNonEmpty(schema.getOneOf()) || isNonEmpty(schema.getAnyOf()))
                && isNonEmpty(schema.getAllOf())) {
            return Optional.of("a value that has to be several shapes at once and also offers a "
                    + "choice between shapes (allOf beside oneOf or anyOf) is not supported yet");
        }
        if (schema.getNot() != null) {
            return Optional.of("a value declared by the shape it must not have (not) is not "
                    + "supported yet");
        }
        if (schema.getDiscriminator() != null) {
            return Optional.of("a value whose shape is chosen by a discriminator property is not "
                    + "supported yet");
        }
        return Optional.empty();
    }

    // A type variable, since getOneOf and getAnyOf give lists of the raw Schema.
    private static <T extends Schema<?>> CanonicalSchema convertChoice(List<T> alternatives,
            Schema<?> schema, SchemaMetadata metadata, Components components,
            AllOfExpansion expansion) {
        CanonicalSchema ownShape =
                convertWithoutComposition(schema, metadata, components, expansion);
        List<CanonicalSchema> shapes = new ArrayList<>();
        for (Schema<?> alternative : alternatives) {
            CanonicalSchema shape = AllOfMerger.merge(ownShape,
                    convert(alternative, components, expansion));
            if (shape instanceof UnsupportedSchema unreadable) {
                return new UnsupportedSchema(metadata, "one of the shapes this value is allowed to "
                        + "have could not be read (" + unreadable.reason() + "), so the choice would "
                        + "offer fewer shapes than the document does");
            }
            shapes.add(shape);
        }
        return new ChoiceSchema(metadata, shapes);
    }

    private static CanonicalSchema convertAllOf(Schema<?> schema, Components components,
            AllOfExpansion expansion) {
        List<CanonicalSchema> shapes = new ArrayList<>();
        // First, since a merge prefers the description and the default of its first shape.
        shapes.add(convertWithoutComposition(schema, metadataOf(schema), components, expansion));
        for (Schema<?> branch : schema.getAllOf()) {
            shapes.add(convertAllOfBranch(branch, components, expansion));
        }
        return AllOfMerger.fold(shapes);
    }

    // Replaces a reference with the shape it names, since AllOfMerger does not look names up.
    private static CanonicalSchema convertAllOfBranch(Schema<?> branch, Components components,
            AllOfExpansion expansion) {
        if (branch == null || branch.get$ref() == null) {
            return convert(branch, components, expansion);
        }
        String reference = branch.get$ref();
        if (!reference.startsWith("#")) {
            return UnsupportedSchema.of("this is built from a shape in another document ('"
                    + reference + "'), which RESTest does not open");
        }
        if (expansion.open.size() >= AllOfExpansion.DEEPEST) {
            return UnsupportedSchema.of("this is built from shapes nested more than "
                    + AllOfExpansion.DEEPEST + " deep, which is further than RESTest follows");
        }
        if (expansion.remainingLookups-- <= 0) {
            return UnsupportedSchema.of("this document builds shapes out of one another in more "
                    + "combinations than RESTest works through; the rest are left unread");
        }

        String name = refName(reference);
        Schema<?> named = namedSchema(name, components);
        Set<String> alreadyFollowed = new LinkedHashSet<>();
        while (named != null && named.get$ref() != null && named.get$ref().startsWith("#")
                && alreadyFollowed.add(name)) {
            name = refName(named.get$ref());
            named = namedSchema(name, components);
        }
        if (named == null) {
            return UnsupportedSchema.of("this is built from a shape named '" + name + "' that the "
                    + "document does not declare");
        }
        if (named.get$ref() != null) {
            return UnsupportedSchema.of("the shape '" + name + "' is named through a circle of "
                    + "names that never reaches a shape");
        }
        if (!expansion.open.add(name)) {
            return UnsupportedSchema.of("the shape '" + name + "' is built from itself, directly or "
                    + "through others, so what a value must look like cannot be worked out");
        }
        try {
            return convert(named, components, expansion);
        } finally {
            expansion.open.remove(name);
        }
    }

    private static Schema<?> namedSchema(String name, Components components) {
        return components == null || components.getSchemas() == null
                ? null : components.getSchemas().get(name);
    }

    // Limits that every allOf of one converted schema shares: a long chain of names could exhaust
    // the stack, and shapes that each name the next one twice double the work at every level.
    private static final class AllOfExpansion {

        private static final int DEEPEST = 64;

        private final Set<String> open = new LinkedHashSet<>();

        private int remainingLookups = 2_000;
    }

    private static boolean isNonEmpty(List<?> list) {
        return list != null && !list.isEmpty();
    }

    // Only for a schema with at most one type besides null, which the caller has checked.
    private static String effectiveType(Schema<?> schema) {
        if (schema.getType() != null) {
            return schema.getType();
        }
        return nonNullTypes(schema).stream().findFirst()
                .orElseGet(() -> describesAnObject(schema) ? "object" : null);
    }

    // With no type, these keywords constrain only objects and let any other value pass. RESTest
    // reads such a schema as an object, so that its properties are kept.
    private static boolean describesAnObject(Schema<?> schema) {
        return (schema.getProperties() != null && !schema.getProperties().isEmpty())
                || isNonEmpty(schema.getRequired())
                || schema.getAdditionalProperties() != null
                || schema.getMinProperties() != null
                || schema.getMaxProperties() != null;
    }

    private static Set<String> nonNullTypes(Schema<?> schema) {
        if (schema.getTypes() == null) {
            return Set.of();
        }
        return schema.getTypes().stream().filter(candidate -> !"null".equals(candidate))
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static ObjectSchema convertObject(Schema<?> schema, SchemaMetadata metadata,
            Components components, AllOfExpansion expansion) {
        Map<String, CanonicalSchema> properties = new LinkedHashMap<>();
        if (schema.getProperties() != null) {
            schema.getProperties().forEach((name, value) ->
                    properties.put(name, convert(value, components, expansion)));
        }
        Set<String> required = schema.getRequired() == null
                ? Set.of() : new LinkedHashSet<>(schema.getRequired());
        Optional<CanonicalSchema> additionalProperties = convertAdditionalProperties(
                schema.getAdditionalProperties(), components, expansion);
        Optional<Integer> minProperties = Optional.ofNullable(schema.getMinProperties());
        Optional<Integer> maxProperties = Optional.ofNullable(schema.getMaxProperties());
        return new ObjectSchema(metadata, properties, required, additionalProperties, minProperties,
                maxProperties);
    }

    private static Optional<CanonicalSchema> convertAdditionalProperties(Object additionalProperties,
            Components components, AllOfExpansion expansion) {
        if (additionalProperties == null) {
            return Optional.empty();
        }
        if (additionalProperties instanceof Boolean allowed) {
            return allowed ? Optional.empty() : Optional.of(NothingSchema.of());
        }
        if (additionalProperties instanceof Schema<?> nested) {
            return Optional.of(convert(nested, components, expansion));
        }
        return Optional.empty();
    }

    private static ArraySchema convertArray(Schema<?> schema, SchemaMetadata metadata,
            Components components, AllOfExpansion expansion) {
        CanonicalSchema items = convert(schema.getItems(), components, expansion);
        Optional<Integer> minItems = Optional.ofNullable(schema.getMinItems());
        Optional<Integer> maxItems = Optional.ofNullable(schema.getMaxItems());
        boolean uniqueItems = Boolean.TRUE.equals(schema.getUniqueItems());
        return new ArraySchema(metadata, items, minItems, maxItems, uniqueItems);
    }

    private static StringSchema convertString(Schema<?> schema, SchemaMetadata metadata) {
        Optional<Integer> minLength = Optional.ofNullable(schema.getMinLength());
        Optional<Integer> maxLength = Optional.ofNullable(schema.getMaxLength());
        Optional<String> pattern = Optional.ofNullable(schema.getPattern());
        Optional<String> format = Optional.ofNullable(schema.getFormat());
        return new StringSchema(metadata, minLength, maxLength, pattern, format);
    }

    private static NumberSchema convertNumber(Schema<?> schema, SchemaMetadata metadata,
            NumberKind kind) {
        BigDecimal minimum = schema.getMinimum();
        BigDecimal exclusiveMinimum = schema.getExclusiveMinimumValue();
        if (exclusiveMinimum == null && Boolean.TRUE.equals(schema.getExclusiveMinimum())) {
            // In OpenAPI 3.0, exclusiveMinimum is a flag beside minimum.
            exclusiveMinimum = minimum;
            minimum = null;
        }
        BigDecimal maximum = schema.getMaximum();
        BigDecimal exclusiveMaximum = schema.getExclusiveMaximumValue();
        if (exclusiveMaximum == null && Boolean.TRUE.equals(schema.getExclusiveMaximum())) {
            exclusiveMaximum = maximum;
            maximum = null;
        }
        return new NumberSchema(metadata, kind, Optional.ofNullable(minimum),
                Optional.ofNullable(exclusiveMinimum), Optional.ofNullable(maximum),
                Optional.ofNullable(exclusiveMaximum), Optional.ofNullable(schema.getMultipleOf()),
                Optional.ofNullable(schema.getFormat()));
    }

    private static SchemaMetadata metadataOf(Schema<?> schema) {
        Optional<String> description = Optional.ofNullable(schema.getDescription());
        boolean nullable = Boolean.TRUE.equals(schema.getNullable())
                || (schema.getTypes() != null && schema.getTypes().contains("null"));
        List<JsonValue> enumeration = schema.getEnum() == null
                ? List.of()
                : schema.getEnum().stream()
                        .map(SchemaConverter::toJsonValue)
                        .flatMap(Optional::stream)
                        .toList();
        Optional<JsonValue> defaultValue = schema.getDefault() == null
                ? Optional.empty() : toJsonValue(schema.getDefault());
        boolean deprecated = Boolean.TRUE.equals(schema.getDeprecated());
        SchemaMetadata.Access access = Boolean.TRUE.equals(schema.getReadOnly())
                ? SchemaMetadata.Access.READ_ONLY
                : Boolean.TRUE.equals(schema.getWriteOnly())
                        ? SchemaMetadata.Access.WRITE_ONLY
                        : SchemaMetadata.Access.READ_WRITE;
        return new SchemaMetadata(description, nullable, enumeration, defaultValue,
                examplesOf(schema), deprecated, access);
    }

    static List<JsonValue> examplesOf(Schema<?> schema) {
        List<JsonValue> stated = new ArrayList<>();
        // The flag tells an example of null from no example.
        if (schema.getExampleSetFlag()) {
            toJsonValue(schema.getExample()).ifPresent(stated::add);
        }
        if (schema.getExamples() != null) {
            for (Object example : schema.getExamples()) {
                toJsonValue(example).ifPresent(stated::add);
            }
        }
        return List.copyOf(new LinkedHashSet<>(stated));
    }

    // The name after the last slash of any $ref, not only a schema's.
    // Drops the file: ./other.yaml#/components/schemas/Pet reads as the Pet of this document.
    static String refName(String ref) {
        Objects.requireNonNull(ref, "ref");
        int lastSlash = ref.lastIndexOf('/');
        return lastSlash < 0 ? ref : ref.substring(lastSlash + 1);
    }

    /**
     * The JSON of a value as {@code swagger-parser} gives it, JSON null for {@code null}. Empty if
     * the value, or one inside it, has no JSON form.
     */
    static Optional<JsonValue> toJsonValue(Object value) {
        return switch (value) {
            case null -> Optional.of(JsonValue.NULL);
            case Boolean b -> Optional.of(JsonValue.of(b));
            case BigDecimal d -> Optional.of(JsonValue.of(d));
            case Integer i -> Optional.of(JsonValue.of(i.longValue()));
            case Long l -> Optional.of(JsonValue.of(l));
            case Double d -> Optional.of(JsonValue.of(BigDecimal.valueOf(d)));
            case Float f -> Optional.of(JsonValue.of(BigDecimal.valueOf(f)));
            case String s -> Optional.of(JsonValue.of(s));
            // Only a byte default or enum of OpenAPI 3.0 arrives decoded from base64.
            case byte[] bytes -> Optional.of(JsonValue.of(Base64.getEncoder().encodeToString(bytes)));
            // Its text is not JSON, so the default arm would drop it.
            case UUID identifier -> Optional.of(JsonValue.of(identifier.toString()));
            // The Date of a 3.0 default or enum was read in this zone, and any other Date in UTC.
            case Date date -> Optional.of(JsonValue.of(
                    date.toInstant().atZone(ZoneId.systemDefault()).toLocalDate().toString()));
            case OffsetDateTime moment ->
                    Optional.of(JsonValue.of(RFC_3339_DATE_TIME.format(moment)));
            case List<?> list -> {
                List<JsonValue> elements = new ArrayList<>();
                for (Object element : list) {
                    Optional<JsonValue> converted = toJsonValue(element);
                    if (converted.isEmpty()) {
                        yield Optional.empty();
                    }
                    elements.add(converted.get());
                }
                yield Optional.of(JsonValue.array(elements));
            }
            case Map<?, ?> map -> {
                Map<String, JsonValue> members = new LinkedHashMap<>();
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    Optional<JsonValue> converted = toJsonValue(entry.getValue());
                    if (converted.isEmpty()) {
                        yield Optional.empty();
                    }
                    members.put(String.valueOf(entry.getKey()), converted.get());
                }
                yield Optional.of(JsonValue.object(members));
            }
            default -> tryParseJson(value);
        };
    }

    // Meant for the Jackson nodes that swagger-parser gives, which print as their JSON.
    private static Optional<JsonValue> tryParseJson(Object value) {
        try {
            return Optional.of(JsonText.read(String.valueOf(value)));
        } catch (JsonException notJson) {
            return Optional.empty();
        }
    }
}
