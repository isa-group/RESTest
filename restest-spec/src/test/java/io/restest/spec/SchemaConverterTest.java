package io.restest.spec;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.LIST;
import static org.assertj.core.api.InstanceOfAssertFactories.MAP;
import static org.assertj.core.api.InstanceOfAssertFactories.type;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import io.restest.core.json.JsonValue;
import io.restest.core.schema.AnySchema;
import io.restest.core.schema.ArraySchema;
import io.restest.core.schema.BooleanSchema;
import io.restest.core.schema.CanonicalSchema;
import io.restest.core.schema.ChoiceSchema;
import io.restest.core.schema.NothingSchema;
import io.restest.core.schema.NumberKind;
import io.restest.core.schema.NumberSchema;
import io.restest.core.schema.ObjectSchema;
import io.restest.core.schema.SchemaMetadata;
import io.restest.core.schema.SchemaReference;
import io.restest.core.schema.StringSchema;
import io.restest.core.schema.UnsupportedSchema;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.media.Discriminator;
import io.swagger.v3.oas.models.media.Schema;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class SchemaConverterTest {

    private static CanonicalSchema convert(Schema<?> schema) {
        return SchemaConverter.convert(schema, null);
    }

    @Test
    void a_string_schema_carries_its_length_pattern_and_format() {
        Schema<Object> schema = new Schema<>();
        schema.setType("string");
        schema.setMinLength(1);
        schema.setMaxLength(10);
        schema.setPattern("^[a-z]+$");
        schema.setFormat("email");

        CanonicalSchema converted = convert(schema);

        assertThat(converted).isInstanceOf(StringSchema.class);
        StringSchema string = (StringSchema) converted;
        assertThat(string.minLength()).contains(1);
        assertThat(string.maxLength()).contains(10);
        assertThat(string.pattern()).contains("^[a-z]+$");
        assertThat(string.format()).contains("email");
    }

    @Test
    void integer_and_number_become_number_schema_with_the_right_kind() {
        Schema<Object> integer = new Schema<>();
        integer.setType("integer");
        Schema<Object> number = new Schema<>();
        number.setType("number");

        assertThat(((NumberSchema) convert(integer)).kind()).isEqualTo(NumberKind.INTEGER);
        assertThat(((NumberSchema) convert(number)).kind()).isEqualTo(NumberKind.NUMBER);
    }

    @Test
    void a_boolean_type_becomes_a_boolean_schema() {
        Schema<Object> schema = new Schema<>();
        schema.setType("boolean");

        assertThat(convert(schema)).isInstanceOf(BooleanSchema.class);
    }

    @Test
    void an_object_schema_carries_its_properties_and_required_names() {
        Schema<Object> name = new Schema<>();
        name.setType("string");
        Schema<Object> schema = new Schema<>();
        schema.setType("object");
        schema.setProperties(Map.of("name", name));
        schema.setRequired(List.of("name"));

        CanonicalSchema converted = convert(schema);

        assertThat(converted).isInstanceOf(ObjectSchema.class);
        ObjectSchema object = (ObjectSchema) converted;
        assertThat(object.property("name")).contains(StringSchema.of());
        assertThat(object.isRequired("name")).isTrue();
    }

    @Test
    void additional_properties_false_becomes_nothing_schema() {
        Schema<Object> schema = new Schema<>();
        schema.setType("object");
        schema.setAdditionalProperties(Boolean.FALSE);

        ObjectSchema object = (ObjectSchema) convert(schema);

        assertThat(object.isClosed()).isTrue();
        assertThat(object.additionalProperties()).contains(NothingSchema.of());
    }

    @Test
    void an_array_schema_carries_the_shape_of_its_elements() {
        Schema<Object> items = new Schema<>();
        items.setType("string");
        Schema<Object> schema = new Schema<>();
        schema.setType("array");
        schema.setItems(items);
        schema.setMinItems(1);
        schema.setUniqueItems(true);

        CanonicalSchema converted = convert(schema);

        assertThat(converted).isInstanceOf(ArraySchema.class);
        ArraySchema array = (ArraySchema) converted;
        assertThat(array.items()).isEqualTo(StringSchema.of());
        assertThat(array.minItems()).contains(1);
        assertThat(array.uniqueItems()).isTrue();
    }

    @Test
    void no_type_and_no_structural_hint_becomes_any_schema() {
        Schema<Object> schema = new Schema<>();

        assertThat(convert(schema)).isEqualTo(AnySchema.of());
    }

    @Test
    void a_reference_stays_a_schema_reference_not_inlined() {
        Schema<Object> schema = new Schema<>();
        schema.set$ref("#/components/schemas/Pet");

        CanonicalSchema converted = convert(schema);

        assertThat(converted).isEqualTo(SchemaReference.to("Pet"));
    }

    @Test
    void one_of_and_any_of_both_become_a_choice_schema() {
        Schema<Object> number = new Schema<>();
        number.setType("integer");
        Schema<Object> text = new Schema<>();
        text.setType("string");

        Schema<Object> oneOf = new Schema<>();
        oneOf.setOneOf(List.of(number, text));
        Schema<Object> anyOf = new Schema<>();
        anyOf.setAnyOf(List.of(number, text));

        for (CanonicalSchema converted : List.of(convert(oneOf), convert(anyOf))) {
            assertThat(converted).asInstanceOf(type(ChoiceSchema.class))
                    .extracting(ChoiceSchema::alternatives).asInstanceOf(LIST)
                    .hasSize(2)
                    .satisfies(shapes -> {
                        assertThat(shapes.get(0)).isInstanceOf(NumberSchema.class);
                        assertThat(shapes.get(1)).isInstanceOf(StringSchema.class);
                    });
        }
    }

    @Test
    void a_choice_with_an_unreadable_shape_is_unreadable() {
        Schema<Object> text = new Schema<>();
        text.setType("string");
        Schema<Object> unreadable = new Schema<>();
        unreadable.setNot(text);

        Schema<Object> choice = new Schema<>();
        choice.setOneOf(List.of(text, unreadable));

        assertThat(convert(choice)).asInstanceOf(type(UnsupportedSchema.class))
                .extracting(UnsupportedSchema::reason).asString()
                .contains("fewer shapes than the document");
    }

    @Test
    void a_construct_left_out_is_unsupported_with_its_name() {
        Schema<Object> option = new Schema<>();
        option.setType("string");

        Schema<Object> not = new Schema<>();
        not.setNot(option);
        Schema<Object> discriminated = new Schema<>();
        discriminated.setType("object");
        discriminated.setDiscriminator(new Discriminator().propertyName("kind"));
        Schema<Object> choiceInsideACombination = new Schema<>();
        choiceInsideACombination.setAllOf(List.of(option));
        choiceInsideACombination.setOneOf(List.of(option));

        assertThat(convert(not)).asInstanceOf(type(UnsupportedSchema.class))
                .extracting(UnsupportedSchema::reason).asString().contains("not");
        assertThat(convert(discriminated)).asInstanceOf(type(UnsupportedSchema.class))
                .extracting(UnsupportedSchema::reason).asString().contains("discriminator");
        assertThat(convert(choiceInsideACombination)).asInstanceOf(type(UnsupportedSchema.class))
                .extracting(UnsupportedSchema::reason).asString().contains("allOf beside oneOf");
    }

    @Test
    void a_combination_becomes_one_shape() {
        Schema<Object> half = new Schema<>();
        half.setType("string");
        half.setMaxLength(20);
        Schema<Object> combined = new Schema<>();
        combined.setAllOf(List.of(half));

        assertThat(convert(combined)).asInstanceOf(type(StringSchema.class))
                .extracting(StringSchema::maxLength).isEqualTo(Optional.of(20));
    }

    @Test
    void a_named_half_is_written_out_in_place() {
        Schema<Object> ownerFields = new Schema<>();
        ownerFields.setType("object");
        ownerFields.setProperties(Map.of("telephone", stringSchema()));

        Schema<Object> withIdentifier = new Schema<>();
        withIdentifier.setType("object");
        withIdentifier.setProperties(Map.of("id", stringSchema()));

        Schema<Object> reference = new Schema<>();
        reference.set$ref("#/components/schemas/OwnerFields");
        Schema<Object> owner = new Schema<>();
        owner.setAllOf(List.of(reference, withIdentifier));

        CanonicalSchema converted = SchemaConverter.convert(owner,
                componentsDeclaring("OwnerFields", ownerFields));

        assertThat(converted).asInstanceOf(type(ObjectSchema.class))
                .extracting(ObjectSchema::properties).asInstanceOf(MAP)
                .containsOnlyKeys("telephone", "id");
    }

    @Test
    void a_half_naming_an_undeclared_shape_is_reported() {
        Schema<Object> reference = new Schema<>();
        reference.set$ref("#/components/schemas/Missing");
        Schema<Object> combined = new Schema<>();
        combined.setAllOf(List.of(reference));

        assertThat(SchemaConverter.convert(combined, new Components()))
                .asInstanceOf(type(UnsupportedSchema.class))
                .extracting(UnsupportedSchema::reason).asString().contains("Missing");
    }

    @Test
    void a_shape_built_from_itself_is_reported() {
        Schema<Object> toB = new Schema<>();
        toB.set$ref("#/components/schemas/B");
        Schema<Object> a = new Schema<>();
        a.setAllOf(List.of(toB));

        Schema<Object> toA = new Schema<>();
        toA.set$ref("#/components/schemas/A");
        Schema<Object> b = new Schema<>();
        b.setAllOf(List.of(toA));

        Components components = new Components();
        components.setSchemas(new LinkedHashMap<>(Map.of("A", a, "B", b)));

        assertThat(SchemaConverter.convert(a, components))
                .asInstanceOf(type(UnsupportedSchema.class))
                .extracting(UnsupportedSchema::reason).asString().contains("built from itself");
    }

    @Test
    void a_half_naming_only_another_name_is_followed_to_the_shape() {
        Schema<Object> real = new Schema<>();
        real.setType("object");
        real.setProperties(Map.of("telephone", stringSchema()));
        Schema<Object> alias = new Schema<>();
        alias.set$ref("#/components/schemas/Real");

        Schema<Object> toAlias = new Schema<>();
        toAlias.set$ref("#/components/schemas/Alias");
        Schema<Object> combined = new Schema<>();
        combined.setAllOf(List.of(toAlias));

        Components components = new Components();
        components.setSchemas(new LinkedHashMap<>(Map.of("Real", real, "Alias", alias)));

        assertThat(SchemaConverter.convert(combined, components))
                .asInstanceOf(type(ObjectSchema.class))
                .extracting(ObjectSchema::properties).asInstanceOf(MAP)
                .containsOnlyKeys("telephone");
    }

    @Test
    void a_half_in_another_document_is_not_mistaken_for_a_local_one() {
        Schema<Object> localPet = new Schema<>();
        localPet.setType("object");
        localPet.setProperties(Map.of("localOnly", stringSchema()));

        Schema<Object> elsewhere = new Schema<>();
        elsewhere.set$ref("./other.yaml#/components/schemas/Pet");
        Schema<Object> combined = new Schema<>();
        combined.setAllOf(List.of(elsewhere));

        assertThat(SchemaConverter.convert(combined, componentsDeclaring("Pet", localPet)))
                .asInstanceOf(type(UnsupportedSchema.class))
                .extracting(UnsupportedSchema::reason).asString().contains("another document");
    }

    @Test
    void a_combination_nested_too_deep_is_reported() {
        int depth = 5_000;
        Map<String, Schema<?>> schemas = new LinkedHashMap<>();
        for (int level = 0; level < depth; level++) {
            Schema<Object> toNext = new Schema<>();
            toNext.set$ref("#/components/schemas/S" + (level + 1));
            Schema<Object> link = new Schema<>();
            link.setAllOf(List.of(toNext));
            schemas.put("S" + level, link);
        }
        schemas.put("S" + depth, stringSchema());
        Components components = new Components();
        components.setSchemas(new LinkedHashMap<>(schemas));

        // Followed all the way down, this once overflowed the stack and ended the run.
        assertThat(SchemaConverter.convert(schemas.get("S0"), components))
                .isInstanceOf(UnsupportedSchema.class);
    }

    @Test
    void a_combination_that_branches_beyond_the_budget_is_converted_within_ten_seconds() {
        int depth = 40;
        Map<String, Schema<?>> schemas = new LinkedHashMap<>();
        for (int level = 0; level < depth; level++) {
            Schema<Object> toNext = new Schema<>();
            toNext.set$ref("#/components/schemas/S" + (level + 1));
            Schema<Object> twoWays = new Schema<>();
            // The same shape reached along both halves: the work doubles at every level, so forty
            // levels is about a million million lookups if nothing stops it.
            twoWays.setAllOf(List.of(toNext, toNext));
            schemas.put("S" + level, twoWays);
        }
        schemas.put("S" + depth, stringSchema());
        Components components = new Components();
        components.setSchemas(new LinkedHashMap<>(schemas));

        assertTimeoutPreemptively(Duration.ofSeconds(10),
                () -> assertThat(SchemaConverter.convert(schemas.get("S0"), components)).isNotNull());
    }

    @Test
    void what_is_stated_beside_a_choice_narrows_every_shape() {
        Schema<Object> completed = new Schema<>();
        completed.setType("object");
        completed.setRequired(List.of("conclusion"));
        Schema<Object> running = new Schema<>();
        running.setType("object");

        Schema<Object> body = new Schema<>();
        body.setType("object");
        body.setProperties(Map.of("name", stringSchema(), "head_sha", stringSchema()));
        body.setRequired(List.of("name", "head_sha"));
        body.setOneOf(List.of(completed, running));

        assertThat(convert(body)).asInstanceOf(type(ChoiceSchema.class))
                .extracting(ChoiceSchema::alternatives).asInstanceOf(LIST)
                .allSatisfy(shape -> assertThat(shape).asInstanceOf(type(ObjectSchema.class))
                        .satisfies(object -> {
                            assertThat(object.properties()).containsOnlyKeys("name", "head_sha");
                            assertThat(object.required()).contains("name", "head_sha");
                        }));
    }

    @Test
    void a_shape_offered_by_name_stays_a_name() {
        Schema<Object> toItself = new Schema<>();
        toItself.set$ref("#/components/schemas/Comment");
        Schema<Object> text = new Schema<>();
        text.setType("string");
        Schema<Object> comment = new Schema<>();
        comment.setOneOf(List.of(text, toItself));

        assertThat(SchemaConverter.convert(comment, componentsDeclaring("Comment", comment)))
                .asInstanceOf(type(ChoiceSchema.class))
                .extracting(ChoiceSchema::alternatives).asInstanceOf(LIST)
                .satisfies(shapes -> {
                    assertThat(shapes.get(0)).isInstanceOf(StringSchema.class);
                    assertThat(shapes.get(1)).asInstanceOf(type(SchemaReference.class))
                            .extracting(SchemaReference::name).isEqualTo("Comment");
                });
    }

    @Test
    void a_choice_between_no_shapes_is_read_as_the_type_beside_it() {
        Schema<Object> empty = new Schema<>();
        empty.setOneOf(List.of());
        empty.setType("string");

        assertThat(convert(empty)).isInstanceOf(StringSchema.class);
    }

    @Test
    void a_single_3_0_example_is_read() {
        Schema<Object> named = stringSchema();
        named.setExample("Davis");

        assertThat(convert(named).metadata().examples()).containsExactly(JsonValue.of("Davis"));
    }

    @Test
    void a_3_1_list_of_examples_is_read_and_merged_with_a_single_one() {
        Schema<Object> several = stringSchema();
        several.setExamples(List.of("Jane Doe", "John Roe"));

        assertThat(convert(several).metadata().examples())
                .containsExactly(JsonValue.of("Jane Doe"), JsonValue.of("John Roe"));

        Schema<Object> both = stringSchema();
        both.setExample("Davis");
        both.setExamples(List.of("Jane Doe", "Davis"));

        assertThat(convert(both).metadata().examples())
                .describedAs("a document writing the same value under both spellings offers one "
                        + "sample, not the same one twice")
                .containsExactly(JsonValue.of("Davis"), JsonValue.of("Jane Doe"));
    }

    @Test
    void examples_held_as_the_parsers_nodes_are_read_and_a_repeat_is_one(@org.junit.jupiter.api.io.TempDir
            java.nio.file.Path directory) throws java.io.IOException {
        // As in a real 3.1 document, the list holds the parser's own nodes, not plain Java values.
        io.restest.core.model.ApiModel api = parse(directory, """
                openapi: 3.1.0
                info: {title: samples, version: "1"}
                paths:
                  /owners:
                    get:
                      operationId: listOwners
                      parameters:
                        - name: lastName
                          in: query
                          schema:
                            type: string
                            example: Davis
                            examples: [Davis, Roe]
                      responses: {"200": {description: ok}}
                """);

        assertThat(api.operation(io.restest.core.model.OperationId.of("listOwners")).orElseThrow()
                .parameter("lastName", io.restest.core.model.ParameterLocation.QUERY).orElseThrow()
                .schema().metadata().examples())
                .describedAs("the same value under both spellings is one sample, not two")
                .containsExactly(JsonValue.of("Davis"), JsonValue.of("Roe"));
    }

    @Test
    void a_schema_without_an_example_offers_none() {
        assertThat(convert(stringSchema()).metadata().examples()).isEmpty();
    }

    @Test
    void an_example_written_as_null_is_kept() {
        Schema<Object> withNullExample = stringSchema();
        withNullExample.setExample(null);
        withNullExample.setExampleSetFlag(true);

        assertThat(convert(withNullExample).metadata().examples()).containsExactly(JsonValue.NULL);
    }

    @Test
    void an_example_written_as_a_date_is_offered_as_the_document_wrote_it() {
        Schema<Object> day = stringSchema();
        day.setFormat("date");
        day.setExample(java.util.Date.from(java.time.LocalDate.of(2020, 1, 31)
                .atStartOfDay(java.time.ZoneId.systemDefault()).toInstant()));
        day.setExampleSetFlag(true);

        assertThat(convert(day).metadata().examples())
                .describedAs("printed the ordinary way this would be a sentence no API accepts")
                .containsExactly(JsonValue.of("2020-01-31"));
    }

    private static io.restest.core.model.ApiModel parse(java.nio.file.Path directory,
            String document) throws java.io.IOException {
        java.nio.file.Path file = directory.resolve("openapi.yaml");
        java.nio.file.Files.writeString(file, document);
        return new SwaggerSpecificationParser().parse(file.toString());
    }

    private static Schema<Object> stringSchema() {
        Schema<Object> schema = new Schema<>();
        schema.setType("string");
        return schema;
    }

    @Test
    void nullable_beside_an_all_of_of_a_reference_is_kept() {
        Schema<Object> pet = new Schema<>();
        pet.setType("object");
        pet.setProperties(Map.of("name", stringSchema()));
        Schema<Object> reference = new Schema<>();
        reference.set$ref("#/components/schemas/Pet");
        Schema<Object> maybeAPet = new Schema<>();
        maybeAPet.setNullable(true);
        maybeAPet.setAllOf(List.of(reference));

        CanonicalSchema converted = SchemaConverter.convert(maybeAPet,
                componentsDeclaring("Pet", pet));

        assertThat(converted).isInstanceOf(ObjectSchema.class);
        assertThat(converted.metadata().nullable()).isTrue();
    }

    @Test
    void a_nullable_half_of_an_all_of_stays_nullable_in_either_spelling() {
        Schema<Object> nullableIn30 = new Schema<>();
        nullableIn30.setType("string");
        nullableIn30.setNullable(true);
        Schema<Object> nullableIn31 = new Schema<>();
        nullableIn31.setTypes(Set.of("string", "null"));

        for (Schema<Object> half : List.of(nullableIn30, nullableIn31)) {
            Schema<Object> combined = new Schema<>();
            combined.setAllOf(List.of(half));

            CanonicalSchema converted = convert(combined);

            assertThat(converted).isInstanceOf(StringSchema.class);
            assertThat(converted.metadata().nullable())
                    .describedAs("a schema that is nothing but its halves says nothing about null, "
                            + "and so cannot take it away from the half that allows it")
                    .isTrue();
        }
    }

    @Test
    void only_the_nullable_alternative_of_a_choice_stays_nullable() {
        Schema<Object> word = new Schema<>();
        word.setType("string");
        word.setNullable(true);
        Schema<Object> number = new Schema<>();
        number.setType("integer");
        Schema<Object> choice = new Schema<>();
        choice.setOneOf(List.of(word, number));

        assertThat(convert(choice)).asInstanceOf(type(ChoiceSchema.class))
                .extracting(ChoiceSchema::alternatives).asInstanceOf(LIST)
                .satisfies(shapes -> {
                    assertThat(shapes.get(0)).asInstanceOf(type(CanonicalSchema.class))
                            .extracting(shape -> shape.metadata().nullable()).isEqualTo(true);
                    assertThat(shapes.get(1)).asInstanceOf(type(CanonicalSchema.class))
                            .extracting(shape -> shape.metadata().nullable()).isEqualTo(false);
                });
    }

    private static Components componentsDeclaring(String name, Schema<?> schema) {
        Components components = new Components();
        components.setSchemas(new LinkedHashMap<>(Map.of(name, schema)));
        return components;
    }

    @Test
    void a_tuple_form_array_becomes_unsupported() {
        Schema<Object> first = new Schema<>();
        first.setType("string");
        Schema<Object> second = new Schema<>();
        second.setType("integer");
        Schema<Object> schema = new Schema<>();
        schema.setType("array");
        schema.setPrefixItems(List.of(first, second));

        assertThat(convert(schema)).isInstanceOf(UnsupportedSchema.class);
    }

    @Test
    void nullable_as_a_3_0_boolean_is_read() {
        Schema<Object> schema = new Schema<>();
        schema.setType("string");
        schema.setNullable(true);

        assertThat(convert(schema).metadata().nullable()).isTrue();
    }

    @Test
    void nullable_as_a_3_1_type_array_is_read() {
        Schema<Object> schema = new Schema<>();
        schema.setTypes(Set.of("string", "null"));

        CanonicalSchema converted = convert(schema);

        assertThat(converted).isInstanceOf(StringSchema.class);
        assertThat(converted.metadata().nullable()).isTrue();
    }

    @Test
    void exclusive_minimum_as_a_3_0_boolean_moves_the_bound() {
        Schema<Object> schema = new Schema<>();
        schema.setType("number");
        schema.setMinimum(BigDecimal.valueOf(5));
        schema.setExclusiveMinimum(true);

        NumberSchema number = (NumberSchema) convert(schema);

        assertThat(number.minimum()).isEmpty();
        assertThat(number.exclusiveMinimum()).contains(BigDecimal.valueOf(5));
    }

    @Test
    void exclusive_minimum_as_a_3_1_number_is_read_directly() {
        Schema<Object> schema = new Schema<>();
        schema.setType("number");
        schema.setExclusiveMinimumValue(BigDecimal.ZERO);

        NumberSchema number = (NumberSchema) convert(schema);

        assertThat(number.minimum()).isEmpty();
        assertThat(number.exclusiveMinimum()).contains(BigDecimal.ZERO);
    }

    @Test
    void read_only_and_write_only_become_one_access() {
        Schema<Object> readOnly = new Schema<>();
        readOnly.setType("string");
        readOnly.setReadOnly(true);
        Schema<Object> writeOnly = new Schema<>();
        writeOnly.setType("string");
        writeOnly.setWriteOnly(true);

        assertThat(convert(readOnly).metadata().access())
                .isEqualTo(SchemaMetadata.Access.READ_ONLY);
        assertThat(convert(writeOnly).metadata().access())
                .isEqualTo(SchemaMetadata.Access.WRITE_ONLY);
    }

    @Test
    void has_unsupported_construct_finds_one_nested_in_an_object_or_an_array() {
        Schema<Object> composed = new Schema<>();
        composed.setNot(new Schema<>());
        Schema<Object> nestedInObject = new Schema<>();
        nestedInObject.setType("object");
        nestedInObject.setProperties(Map.of("bad", composed));
        Schema<Object> nestedInArray = new Schema<>();
        nestedInArray.setType("array");
        nestedInArray.setItems(composed);
        Schema<Object> clean = new Schema<>();
        clean.setType("string");

        assertThat(SchemaConverter.hasUnsupportedConstruct(
                convert(nestedInObject), Map.of())).isTrue();
        assertThat(SchemaConverter.hasUnsupportedConstruct(
                convert(nestedInArray), Map.of())).isTrue();
        assertThat(SchemaConverter.hasUnsupportedConstruct(
                convert(clean), Map.of())).isFalse();
    }

    @Test
    void properties_without_a_type_become_an_object_schema() {
        Schema<Object> name = new Schema<>();
        name.setType("string");
        Schema<Object> untyped = new Schema<>();
        untyped.setProperties(Map.of("name", name));
        untyped.setRequired(List.of("name"));

        CanonicalSchema converted = convert(untyped);

        assertThat(converted).isInstanceOf(ObjectSchema.class);
        ObjectSchema object = (ObjectSchema) converted;
        assertThat(object.properties()).containsOnlyKeys("name");
        assertThat(object.properties().get("name")).isInstanceOf(StringSchema.class);
        assertThat(object.required()).containsExactly("name");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("formattedDefaults")
    void a_formatted_default_is_read_back_as_the_text_the_document_wrote(String format,
            Object parsed, String written, String description) {
        Schema<Object> schema = new Schema<>();
        schema.setType("string");
        schema.setFormat(format);
        schema.setDefault(parsed);

        assertThat(convert(schema).metadata().defaultValue())
                .describedAs(description)
                .contains(JsonValue.of(written));
    }

    static List<Arguments> formattedDefaults() {
        return List.of(
                // Built the way the parser builds one: midnight on that day, where this machine is.
                Arguments.of("date", Date.from(
                        LocalDate.of(2020, 1, 31).atStartOfDay(ZoneId.systemDefault()).toInstant()),
                        "2020-01-31", "the day the document wrote, wherever the machine is"),
                Arguments.of("date-time", OffsetDateTime.parse("2020-01-31T10:00:00Z"),
                        "2020-01-31T10:00:00Z", "a moment in time keeps its seconds"),
                Arguments.of("byte", "hi".getBytes(java.nio.charset.StandardCharsets.UTF_8), "aGk=",
                        "its base-64 text, not an address in memory"),
                Arguments.of("uuid", UUID.fromString("550e8400-e29b-41d4-a716-446655440000"),
                        "550e8400-e29b-41d4-a716-446655440000",
                        "the parser turns this one into an object of its own, whose text is "
                                + "not JSON, so leaving it to the last resort would drop a good value"));
    }

    @Test
    void a_node_shaped_default_is_read_back_as_a_value() {
        Schema<Object> schema = new Schema<>();
        schema.setType("object");
        schema.setDefault(printsAs("{\"a\":1}"));

        assertThat(convert(schema).metadata().defaultValue())
                .get()
                .isInstanceOf(JsonValue.JsonObject.class);
    }

    @Test
    void an_unrepresentable_default_is_left_out() {
        Schema<Object> schema = new Schema<>();
        schema.setType("string");
        schema.setDefault(printsAs("Fri Jan 31 00:00:00 CET 2020"));

        assertThat(convert(schema).metadata().defaultValue()).isEmpty();
    }

    @Test
    void a_partly_unreadable_enumeration_is_unsupported() {
        Schema<Object> schema = new Schema<>();
        schema.setType("string");
        schema.setEnum(List.of("a", printsAs("not json at all"), "b"));

        CanonicalSchema converted = convert(schema);

        assertThat(converted).isInstanceOf(UnsupportedSchema.class);
        assertThat(((UnsupportedSchema) converted).reason()).contains("allowed to take");
    }

    @Test
    void a_readable_enumeration_is_kept_whole() {
        Schema<Object> schema = new Schema<>();
        schema.setType("string");
        schema.setEnum(List.of("a", "b"));

        assertThat(convert(schema).metadata().enumeration())
                .containsExactly(JsonValue.of("a"), JsonValue.of("b"));
    }

    @Test
    void a_dangling_reference_is_an_unsupported_construct_until_declared() {
        Schema<Object> reference = new Schema<>();
        reference.set$ref("#/components/schemas/Missing");

        CanonicalSchema converted = convert(reference);

        assertThat(converted).isInstanceOf(SchemaReference.class);
        assertThat(SchemaConverter.hasUnsupportedConstruct(converted, Map.of())).isTrue();
        assertThat(SchemaConverter.hasUnsupportedConstruct(converted,
                Map.of("Missing", AnySchema.of()))).isFalse();
    }

    private static Object printsAs(String text) {
        return new Object() {
            @Override
            public String toString() {
                return text;
            }
        };
    }
}
