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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * One case per canonical shape {@link SchemaConverter} must produce, plus the 3.0-to-3.1 differences
 * that fail silently rather than loudly if read the wrong way. Built directly against hand-constructed
 * {@code swagger-parser} schema objects, not documents, so these stay fast and pin exact behaviour
 * independent of any fixture.
 */
class SchemaConverterTest {

    /** The converter, asked about a schema from a document that declares nothing reusable. */
    private static CanonicalSchema convert(Schema<?> schema) {
        return SchemaConverter.convert(schema, null);
    }

    @Test
    @DisplayName("a string schema carries its length, pattern and format constraints")
    void a_string_type_becomes_a_string_schema() {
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
    @DisplayName("'integer' and 'number' are one record, distinguished by kind")
    void integer_and_number_become_number_schema_with_the_right_kind() {
        Schema<Object> integer = new Schema<>();
        integer.setType("integer");
        Schema<Object> number = new Schema<>();
        number.setType("number");

        assertThat(((NumberSchema) convert(integer)).kind()).isEqualTo(NumberKind.INTEGER);
        assertThat(((NumberSchema) convert(number)).kind()).isEqualTo(NumberKind.NUMBER);
    }

    @Test
    @DisplayName("a boolean schema has nothing to constrain beyond its type")
    void a_boolean_type_becomes_a_boolean_schema() {
        Schema<Object> schema = new Schema<>();
        schema.setType("boolean");

        assertThat(convert(schema)).isInstanceOf(BooleanSchema.class);
    }

    @Test
    @DisplayName("an object schema carries its properties and required names")
    void an_object_type_becomes_an_object_schema() {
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
    @DisplayName("additionalProperties: false is NothingSchema, not a failure to read the document")
    void additional_properties_false_becomes_nothing_schema() {
        Schema<Object> schema = new Schema<>();
        schema.setType("object");
        schema.setAdditionalProperties(Boolean.FALSE);

        ObjectSchema object = (ObjectSchema) convert(schema);

        assertThat(object.isClosed()).isTrue();
        assertThat(object.additionalProperties()).contains(NothingSchema.of());
    }

    @Test
    @DisplayName("an array schema carries the one shape every element has")
    void an_array_type_becomes_an_array_schema() {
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
    @DisplayName("no declared type and no structural hint is AnySchema: any value will do")
    void no_type_becomes_any_schema() {
        Schema<Object> schema = new Schema<>();

        assertThat(convert(schema)).isEqualTo(AnySchema.of());
    }

    @Test
    @DisplayName("a $ref stays a lazy reference, never inlined")
    void a_ref_becomes_a_schema_reference() {
        Schema<Object> schema = new Schema<>();
        schema.set$ref("#/components/schemas/Pet");

        CanonicalSchema converted = convert(schema);

        assertThat(converted).isEqualTo(SchemaReference.to("Pet"));
    }

    @Test
    @DisplayName("oneOf and anyOf both become a choice between shapes, which is one shape")
    void a_choice_between_shapes_becomes_one_shape() {
        Schema<Object> number = new Schema<>();
        number.setType("integer");
        Schema<Object> text = new Schema<>();
        text.setType("string");

        Schema<Object> oneOf = new Schema<>();
        oneOf.setOneOf(List.of(number, text));
        Schema<Object> anyOf = new Schema<>();
        anyOf.setAnyOf(List.of(number, text));

        // The document's word for the choice is not kept: nothing RESTest does acts on whether it
        // had to be exactly one of the shapes or any of them, and the one thing that does - judging
        // a reply - reads the document rather than this model.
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
    @DisplayName("a choice one of whose shapes cannot be read cannot be read either")
    void a_choice_with_an_unreadable_shape_is_unreadable() {
        Schema<Object> text = new Schema<>();
        text.setType("string");
        Schema<Object> unreadable = new Schema<>();
        unreadable.setNot(text);

        Schema<Object> choice = new Schema<>();
        choice.setOneOf(List.of(text, unreadable));

        // Not a choice over the shape that survived: offering fewer shapes than the document is a
        // narrower claim about what the API accepts, and it would be ours rather than the document's.
        assertThat(convert(choice)).asInstanceOf(type(UnsupportedSchema.class))
                .extracting(UnsupportedSchema::reason).asString()
                .contains("fewer shapes than the document");
    }

    @Test
    @DisplayName("what the converter leaves out still says so, naming which construct it was")
    void the_constructs_left_out_still_say_so() {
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
    @DisplayName("a value that has to be several shapes at once becomes one ordinary shape")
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
    @DisplayName("a half that names a shape declared elsewhere is written out in place")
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
    @DisplayName("a half naming a shape the document never declares is reported, not guessed at")
    void a_half_naming_nothing_is_reported() {
        Schema<Object> reference = new Schema<>();
        reference.set$ref("#/components/schemas/Missing");
        Schema<Object> combined = new Schema<>();
        combined.setAllOf(List.of(reference));

        assertThat(SchemaConverter.convert(combined, new Components()))
                .asInstanceOf(type(UnsupportedSchema.class))
                .extracting(UnsupportedSchema::reason).asString().contains("Missing");
    }

    @Test
    @DisplayName("a shape built from itself is reported rather than followed for ever")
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
    @DisplayName("a half naming a shape that is itself only another name is followed to the shape")
    void a_half_naming_only_another_name_is_followed() {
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
    @DisplayName("a half declared in another document is not read as the local shape of the same name")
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
    @DisplayName("a combination nested far deeper than any real document is reported, not followed until the stack gives out")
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

        // Never mind the answer: the point is that there is one. Followed all the way down, this
        // ends the whole run with an error no catch block here can hold, so one unusual document
        // would cost every operation in it and the run itself.
        assertThat(SchemaConverter.convert(schemas.get("S0"), components))
                .isInstanceOf(UnsupportedSchema.class);
    }

    @Test
    @DisplayName("a combination that branches faster than it can be worked through says so rather than stalling")
    void a_combination_that_branches_beyond_the_budget_is_reported() {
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
    @DisplayName("what the document states beside a choice still holds for every shape it offers")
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

        // The value has to satisfy what was stated outside the choice *and* one of the shapes on
        // offer. Reading only the shapes would leave a body accepting requests without the two
        // properties the document says it always needs.
        assertThat(convert(body)).asInstanceOf(type(ChoiceSchema.class))
                .extracting(ChoiceSchema::alternatives).asInstanceOf(LIST)
                .allSatisfy(shape -> assertThat(shape).asInstanceOf(type(ObjectSchema.class))
                        .satisfies(object -> {
                            assertThat(object.properties()).containsOnlyKeys("name", "head_sha");
                            assertThat(object.required()).contains("name", "head_sha");
                        }));
    }

    @Test
    @DisplayName("a shape a choice offers by name stays a name, so a choice may describe itself")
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
    @DisplayName("a choice between no shapes at all does not bring the parser down")
    void a_choice_between_nothing_is_read_without_crashing() {
        Schema<Object> empty = new Schema<>();
        empty.setOneOf(List.of());
        empty.setType("string");

        assertThat(convert(empty)).isInstanceOf(StringSchema.class);
    }

    @Test
    @DisplayName("a sample value is read from the singular spelling OpenAPI 3.0 uses")
    void a_single_sample_is_read() {
        Schema<Object> named = stringSchema();
        named.setExample("Davis");

        assertThat(convert(named).metadata().examples()).containsExactly(JsonValue.of("Davis"));
    }

    @Test
    @DisplayName("a sample value is read from the list OpenAPI 3.1 uses, and from both at once")
    void several_samples_are_read() {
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
    @DisplayName("samples arrive as the parser holds them, and the same value written twice is one")
    void samples_are_read_the_way_the_parser_hands_them_over(@org.junit.jupiter.api.io.TempDir
            java.nio.file.Path directory) throws java.io.IOException {
        // What a real 3.1 document produces: the list holds the parser's own document nodes, not
        // plain Java values, so a converter reading only the latter would find nothing at all.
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
    @DisplayName("a shape offering no sample says so, rather than offering the word null")
    void no_sample_is_no_sample() {
        assertThat(convert(stringSchema()).metadata().examples()).isEmpty();
    }

    @Test
    @DisplayName("a sample written as null is the author saying null, and is kept")
    void a_sample_that_is_null_is_still_a_sample() {
        Schema<Object> nothing = stringSchema();
        nothing.setExample(null);
        nothing.setExampleSetFlag(true);

        assertThat(convert(nothing).metadata().examples()).containsExactly(JsonValue.NULL);
    }

    @Test
    @DisplayName("a sample the document wrote as a date is offered the way the document wrote it")
    void a_sample_is_offered_as_the_document_wrote_it() {
        Schema<Object> day = stringSchema();
        day.setFormat("date");
        day.setExample(java.util.Date.from(java.time.LocalDate.of(2020, 1, 31)
                .atStartOfDay(java.time.ZoneId.systemDefault()).toInstant()));
        day.setExampleSetFlag(true);

        assertThat(convert(day).metadata().examples())
                .describedAs("printed the ordinary way this would be a sentence no API accepts")
                .containsExactly(JsonValue.of("2020-01-31"));
    }

    /** A document written to a file, because the parser is given a place to read from. */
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
    @DisplayName("OAS 3.0: nullable written beside an allOf of one reference, the usual way of "
            + "saying a named shape may be null, is kept")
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
    @DisplayName("a half of an allOf that may be null keeps that, in either spelling of it")
    void a_nullable_half_of_an_all_of_stays_nullable() {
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
    @DisplayName("an alternative of a choice that may be null keeps that, and the others do not gain it")
    void a_nullable_alternative_of_a_choice_stays_nullable() {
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
    @DisplayName("a tuple-form array, where every element has its own shape, is not representable")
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
    @DisplayName("OAS 3.0: nullable is a sibling boolean keyword")
    void nullable_as_a_3_0_boolean_is_read() {
        Schema<Object> schema = new Schema<>();
        schema.setType("string");
        schema.setNullable(true);

        assertThat(convert(schema).metadata().nullable()).isTrue();
    }

    @Test
    @DisplayName("OAS 3.1: nullable is a member of a JSON Schema type array, not a sibling keyword")
    void nullable_as_a_3_1_type_array_is_read() {
        Schema<Object> schema = new Schema<>();
        schema.setTypes(Set.of("string", "null"));

        CanonicalSchema converted = convert(schema);

        assertThat(converted).isInstanceOf(StringSchema.class);
        assertThat(converted.metadata().nullable()).isTrue();
    }

    @Test
    @DisplayName("OAS 3.0: exclusiveMinimum is a flag next to minimum, not a bound of its own")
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
    @DisplayName("OAS 3.1: exclusiveMinimum is itself the numeric bound (JSON Schema 2020-12)")
    void exclusive_minimum_as_a_3_1_number_is_read_directly() {
        Schema<Object> schema = new Schema<>();
        schema.setType("number");
        schema.setExclusiveMinimumValue(BigDecimal.ZERO);

        NumberSchema number = (NumberSchema) convert(schema);

        assertThat(number.minimum()).isEmpty();
        assertThat(number.exclusiveMinimum()).contains(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("readOnly and writeOnly become one Access, never both at once")
    void read_only_and_write_only_become_access() {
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
    @DisplayName("hasUnsupportedConstruct finds an unsupported shape nested inside an object or array")
    void unsupported_constructs_are_found_when_nested() {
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
    @DisplayName("a schema that names no type but describes an object is read as one")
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

    @Test
    @DisplayName("a date default is the day the document wrote, wherever the machine is")
    void a_date_default_survives_the_machines_time_zone() {
        Schema<Object> schema = new Schema<>();
        schema.setType("string");
        schema.setFormat("date");
        // Built the way the parser builds one: midnight on that day, where this machine is.
        schema.setDefault(Date.from(
                LocalDate.of(2020, 1, 31).atStartOfDay(ZoneId.systemDefault()).toInstant()));

        assertThat(convert(schema).metadata().defaultValue())
                .contains(JsonValue.of("2020-01-31"));
    }

    @Test
    @DisplayName("a moment in time keeps its seconds, which the shorthand spelling drops")
    void a_date_time_default_is_written_the_way_the_web_requires() {
        Schema<Object> schema = new Schema<>();
        schema.setType("string");
        schema.setFormat("date-time");
        schema.setDefault(OffsetDateTime.parse("2020-01-31T10:00:00Z"));

        assertThat(convert(schema).metadata().defaultValue())
                .contains(JsonValue.of("2020-01-31T10:00:00Z"));
    }

    @Test
    @DisplayName("a base-64 default is read back as its text, not as an address in memory")
    void a_byte_default_is_read_back_as_base_64() {
        Schema<Object> schema = new Schema<>();
        schema.setType("string");
        schema.setFormat("byte");
        schema.setDefault("hi".getBytes(java.nio.charset.StandardCharsets.UTF_8));

        assertThat(convert(schema).metadata().defaultValue())
                .contains(JsonValue.of("aGk="));
    }

    @Test
    @DisplayName("an identifier default keeps the text the document wrote")
    void a_uuid_default_is_read_back_as_its_text() {
        Schema<Object> schema = new Schema<>();
        schema.setType("string");
        schema.setFormat("uuid");
        schema.setDefault(UUID.fromString("550e8400-e29b-41d4-a716-446655440000"));

        assertThat(convert(schema).metadata().defaultValue())
                .describedAs("the parser turns this one into an object of its own, whose text is "
                        + "not JSON, so leaving it to the last resort would drop a good value")
                .contains(JsonValue.of("550e8400-e29b-41d4-a716-446655440000"));
    }

    @Test
    @DisplayName("a default the parser hands over as a document node is read back as the value itself")
    void a_node_shaped_default_is_read_back_as_a_value() {
        Schema<Object> schema = new Schema<>();
        schema.setType("object");
        schema.setDefault(printsAs("{\"a\":1}"));

        assertThat(convert(schema).metadata().defaultValue())
                .get()
                .isInstanceOf(JsonValue.JsonObject.class);
    }

    @Test
    @DisplayName("a default that cannot be written down exactly is left out rather than invented")
    void an_unrepresentable_default_is_left_out() {
        Schema<Object> schema = new Schema<>();
        schema.setType("string");
        schema.setDefault(printsAs("Fri Jan 31 00:00:00 CET 2020"));

        assertThat(convert(schema).metadata().defaultValue()).isEmpty();
    }

    @Test
    @DisplayName("an enumeration that cannot be read in full is not read at all")
    void a_partly_unreadable_enumeration_is_unsupported() {
        Schema<Object> schema = new Schema<>();
        schema.setType("string");
        schema.setEnum(List.of("a", printsAs("not json at all"), "b"));

        CanonicalSchema converted = convert(schema);

        // Not the same answer as for a default, and the difference is the point. A default that
        // cannot be read is dropped, and the schema then honestly says it has no default. Keeping
        // two of three allowed values would instead state something the document never said: that
        // the API accepts two things. Better to admit the list could not be read.
        assertThat(converted).isInstanceOf(UnsupportedSchema.class);
        assertThat(((UnsupportedSchema) converted).reason()).contains("allowed to take");
    }

    @Test
    @DisplayName("an enumeration every member of which can be read is kept whole")
    void a_readable_enumeration_is_kept() {
        Schema<Object> schema = new Schema<>();
        schema.setType("string");
        schema.setEnum(List.of("a", "b"));

        assertThat(convert(schema).metadata().enumeration())
                .containsExactly(JsonValue.of("a"), JsonValue.of("b"));
    }

    @Test
    @DisplayName("a reference to a name nothing declares counts as not understood")
    void a_dangling_reference_is_unsupported() {
        Schema<Object> reference = new Schema<>();
        reference.set$ref("#/components/schemas/Missing");

        CanonicalSchema converted = convert(reference);

        assertThat(converted).isInstanceOf(SchemaReference.class);
        assertThat(SchemaConverter.hasUnsupportedConstruct(converted, Map.of())).isTrue();
        assertThat(SchemaConverter.hasUnsupportedConstruct(converted,
                Map.of("Missing", AnySchema.of()))).isFalse();
    }

    /** A value that is nothing but the way it prints, standing in for one of the parser's own nodes. */
    private static Object printsAs(String text) {
        return new Object() {
            @Override
            public String toString() {
                return text;
            }
        };
    }
}
