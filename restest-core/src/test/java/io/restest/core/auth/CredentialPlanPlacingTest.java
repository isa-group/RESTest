package io.restest.core.auth;

import static io.restest.core.auth.CredentialModels.IN_THE_HEADER;
import static io.restest.core.auth.CredentialModels.KEY;
import static io.restest.core.auth.CredentialModels.credentials;
import static io.restest.core.auth.CredentialModels.fields;
import static io.restest.core.auth.CredentialModels.gather;
import static io.restest.core.auth.CredentialModels.get;
import static io.restest.core.auth.CredentialModels.languageTool;
import static io.restest.core.auth.CredentialModels.model;
import static io.restest.core.auth.CredentialModels.orderedSchemes;
import static io.restest.core.auth.CredentialModels.petstore;
import static io.restest.core.auth.CredentialModels.post;
import static io.restest.core.auth.CredentialModels.requiring;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import io.restest.core.json.JsonValue;
import io.restest.core.model.ApiModel;
import io.restest.core.model.BodyContent;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.Parameter;
import io.restest.core.model.ParameterLocation;
import io.restest.core.model.SecurityRequirement;
import io.restest.core.model.SecurityScheme;
import io.restest.core.schema.CanonicalSchema;
import io.restest.core.schema.ChoiceSchema;
import io.restest.core.schema.ObjectSchema;
import io.restest.core.schema.SchemaReference;
import io.restest.core.schema.StringSchema;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class CredentialPlanPlacingTest {

    @Nested
    class PlacingEachKey {

        @Test
        void in_petstore_the_key_goes_where_asked_and_fills_the_header_delete_pet_declares() {
            CredentialPlan.Found found = gather(petstore(), AuthGiven.typed(KEY, 1));
            CredentialPlan plan = found.plan();

            assertThat(operationsWithAKey(plan, petstore()))
                    .containsExactlyInAnyOrder("getPetById", "getInventory", "deletePet");
            assertThat(plan.placed()).singleElement().satisfies(placed -> {
                assertThat(placed.named()).isEqualTo("the key given with --auth");
                assertThat(placed.mask()).isEqualTo("REDACTED-AUTH");
                assertThat(placed.places())
                        .containsExactly(new Place(Place.Where.HEADER, "api_key"));
                assertThat(placed.operations()).extracting(OperationId::value)
                        .containsExactlyInAnyOrder("getPetById", "getInventory", "deletePet");
                assertThat(placed.whyWithNone()).isEmpty();
            });
            assertThat(plan.missing()).isEmpty();
            assertThat(plan.isEmpty()).isFalse();
        }

        @Test
        void the_first_alternative_made_of_keys_given_is_taken() {
            ApiModel model = model(Map.of("api_key", IN_THE_HEADER,
                            "oauth", new SecurityScheme.Other("oauth2")),
                    Optional.empty(),
                    get("anybodyOrTheKey", "/a").withSecurity(new SecurityRequirement(
                            List.of(Set.of(), Set.of("api_key")))),
                    get("oauthThenTheKey", "/b").withSecurity(new SecurityRequirement(
                            List.of(Set.of("oauth"), Set.of("api_key")))),
                    get("theKeyAndOauth", "/c").withSecurity(new SecurityRequirement(
                            List.of(Set.of("api_key", "oauth")))),
                    get("undeclared", "/d").withSecurity(requiring("missing")));

            CredentialPlan plan = gather(model, AuthGiven.typed(KEY, 1)).plan();

            assertThat(operationsWithAKey(plan, model))
                    .containsExactlyInAnyOrder("anybodyOrTheKey", "oauthThenTheKey");
        }

        @Test
        void of_two_alternatives_made_of_keys_given_only_the_first_is_taken() {
            ApiModel model = model(orderedSchemes("key", IN_THE_HEADER,
                            "other", new SecurityScheme.ApiKey(ParameterLocation.QUERY, "token")),
                    Optional.of(new SecurityRequirement(List.of(Set.of("other"), Set.of("key")))),
                    get("listPets", "/pets"));

            CredentialPlan.Found found = gather(model, AuthGiven.typed("key=" + KEY, 1),
                    AuthGiven.typed("other=Qm7-leakprobe-8x", 2));

            assertThat(credentials(found, "listPets")).extracting(Credential::place)
                    .containsExactly(new Place(Place.Where.QUERY, "token"));
        }

        @Test
        void the_document_requirement_applies_unless_an_operation_says_otherwise() {
            ApiModel model = model(Map.of("api_key", IN_THE_HEADER),
                    Optional.of(requiring("api_key")),
                    get("inherits", "/a"),
                    get("asksForNothing", "/b").withSecurity(SecurityRequirement.none()));

            CredentialPlan plan = gather(model, AuthGiven.typed(KEY, 1)).plan();

            assertThat(operationsWithAKey(plan, model)).containsExactly("inherits");
        }

        @Test
        void a_key_asked_for_nowhere_goes_with_every_operation_but_those_asking_for_nothing() {
            ApiModel bigOven = model(Map.of("api_key",
                            new SecurityScheme.ApiKey(ParameterLocation.HEADER, "X-BigOven-API-Key")),
                    Optional.empty(),
                    get("recipes", "/recipes"),
                    get("open", "/open").withSecurity(SecurityRequirement.none()));

            CredentialPlan plan = gather(bigOven, AuthGiven.typed(KEY, 1)).plan();

            assertThat(operationsWithAKey(plan, bigOven)).containsExactly("recipes");
        }

        @Test
        void in_language_tool_a_key_with_its_place_fills_the_query_and_form_inputs_of_its_name() {
            ApiModel model = languageTool();

            CredentialPlan plan = gather(model, AuthGiven.typed("query:apiKey=" + KEY, 1)).plan();

            Place query = new Place(Place.Where.QUERY, "apiKey");
            Place field = new Place(Place.Where.FORM_FIELD, "apiKey");
            assertThat(plan.forOperation(OperationId.of("check"))).extracting(Credential::place)
                    .containsExactly(query, field);
            assertThat(plan.forOperation(OperationId.of("words"))).extracting(Credential::place)
                    .containsExactly(query);
            assertThat(plan.forOperation(OperationId.of("addWord"))).extracting(Credential::place)
                    .containsExactly(query, field);
            assertThat(plan.placed()).singleElement().extracting(CredentialPlan.Placed::places)
                    .isEqualTo(List.of(query, field));
        }

        @Test
        void the_keys_of_one_operation_go_in_one_order_whatever_order_they_are_typed_in() {
            Map<String, SecurityScheme> schemes = orderedSchemes(
                    "neverAsked", new SecurityScheme.ApiKey(ParameterLocation.HEADER, "X-Spare"),
                    "asked", IN_THE_HEADER);
            ApiModel model = model(schemes, Optional.of(requiring("asked")),
                    post("addWord", "/words", ObjectSchema.of(fields("word", "apiKey"), Set.of())));

            CredentialPlan.Found found = gather(model,
                    AuthGiven.typed("neverAsked=Qm7-leakprobe-8x", 1),
                    AuthGiven.typed("asked=Wt3-leakprobe-6y", 2),
                    AuthGiven.typed("query:apiKey=" + KEY, 3));

            assertThat(credentials(found, "addWord")).containsExactly(
                    new Credential(new Place(Place.Where.QUERY, "apiKey"),
                            new Secret(KEY, "REDACTED-AUTH.query.apiKey")),
                    new Credential(new Place(Place.Where.HEADER, "api_key"),
                            new Secret("Wt3-leakprobe-6y", "REDACTED-AUTH.asked")),
                    new Credential(new Place(Place.Where.HEADER, "X-Spare"),
                            new Secret("Qm7-leakprobe-8x", "REDACTED-AUTH.neverAsked")),
                    new Credential(new Place(Place.Where.FORM_FIELD, "apiKey"),
                            new Secret(KEY, "REDACTED-AUTH.query.apiKey")));
        }

        @Test
        void an_input_is_filled_only_in_its_own_part() {
            ApiModel model = model(Map.of(), Optional.empty(),
                    get("search", "/search/{key}",
                            Parameter.of("key", ParameterLocation.PATH, true, StringSchema.of()),
                            Parameter.of("key", ParameterLocation.HEADER, false, StringSchema.of()),
                            Parameter.of("key", ParameterLocation.COOKIE, false, StringSchema.of()),
                            Parameter.of("Key", ParameterLocation.QUERY, false, StringSchema.of())));

            CredentialPlan plan = gather(model, AuthGiven.typed("query:key=" + KEY, 1)).plan();

            assertThat(plan.forOperation(OperationId.of("search"))).extracting(Credential::place)
                    .containsExactly(new Place(Place.Where.QUERY, "key"));
            assertThat(plan.modelToFillIn(model))
                    .describedAs("nothing of its name is in the query, so nothing is left out")
                    .isSameAs(model);

            CredentialPlan inTheHeader = gather(model,
                    AuthGiven.typed("header:KEY=" + KEY, 1)).plan();
            assertThat(inTheHeader.forOperation(OperationId.of("search")))
                    .extracting(Credential::place)
                    .containsExactly(new Place(Place.Where.HEADER, "KEY"));
            assertThat(inTheHeader.modelToFillIn(model).operation(OperationId.of("search"))
                    .orElseThrow().parameters())
                    .extracting(Parameter::name, Parameter::location)
                    .containsExactly(
                            org.assertj.core.groups.Tuple.tuple("key", ParameterLocation.PATH),
                            org.assertj.core.groups.Tuple.tuple("key", ParameterLocation.COOKIE),
                            org.assertj.core.groups.Tuple.tuple("Key", ParameterLocation.QUERY));

            CredentialPlan inACookie = gather(model, AuthGiven.typed("cookie:key=" + KEY, 1))
                    .plan();
            assertThat(inACookie.forOperation(OperationId.of("search")))
                    .extracting(Credential::place)
                    .containsExactly(new Place(Place.Where.COOKIE, "key"));
        }

        @Test
        void a_key_fills_only_the_input_of_its_name_in_its_part() {
            for (ParameterLocation location : List.of(ParameterLocation.HEADER,
                    ParameterLocation.QUERY, ParameterLocation.COOKIE)) {
                ApiModel model = model(Map.of(), Optional.empty(), get("listPets", "/pets",
                        Parameter.of("sid", location, false, StringSchema.of()),
                        Parameter.of("trace", location, false, StringSchema.of())));

                CredentialPlan plan = gather(model,
                        AuthGiven.typed(location.written() + ":sid=" + KEY, 1)).plan();

                assertThat(plan.forOperation(OperationId.of("listPets")))
                        .describedAs(location.written())
                        .extracting(credential -> credential.place().name())
                        .containsExactly("sid");
                assertThat(plan.modelToFillIn(model).operation(OperationId.of("listPets"))
                        .orElseThrow().parameters()).describedAs(location.written())
                        .extracting(Parameter::name).containsExactly("trace");
            }
        }

        @Test
        void a_key_given_with_the_place_of_a_scheme_counts_as_that_scheme() {
            CredentialPlan plan = gather(petstore(),
                    AuthGiven.typed("header:API_KEY=" + KEY, 1)).plan();

            assertThat(plan.missing()).isEmpty();
            assertThat(plan.forOperation(OperationId.of("getInventory")))
                    .extracting(Credential::place)
                    .containsExactly(new Place(Place.Where.HEADER, "API_KEY"));
        }

        @Test
        void a_key_that_goes_with_no_operation_says_why() {
            ApiModel model = model(Map.of("api_key", IN_THE_HEADER,
                            "oauth", new SecurityScheme.Other("oauth2")),
                    Optional.of(new SecurityRequirement(List.of(Set.of("api_key", "oauth")))),
                    get("listPets", "/pets"));

            CredentialPlan plan = gather(model, AuthGiven.typed(KEY, 1)).plan();

            assertThat(plan.isEmpty()).describedAs("a key was handed over").isFalse();
            assertThat(plan.placed()).singleElement().satisfies(placed -> {
                assertThat(placed.operations()).isEmpty();
                assertThat(placed.whyWithNone()).hasValueSatisfying(why ->
                        assertThat(why).startsWith("every operation that asks for api_key"));
            });
        }

        @Test
        void the_reasons_a_key_goes_with_no_operation_keep_their_words() {
            ApiModel keyAndOauth = model(Map.of("api_key", IN_THE_HEADER,
                            "oauth", new SecurityScheme.Other("oauth2")),
                    Optional.of(new SecurityRequirement(List.of(Set.of("api_key", "oauth")))),
                    get("listPets", "/pets"));
            ApiModel noOperations = model(Map.of("api_key", IN_THE_HEADER), Optional.empty());

            assertThat(whyWithNone(keyAndOauth, KEY)).isEqualTo("every operation that asks for "
                    + "api_key asks for something else with it that is not a key RESTest was "
                    + "given, or says it asks for nothing");
            assertThat(whyWithNone(noOperations, KEY))
                    .isEqualTo("the document describes no operation");
            assertThat(whyWithNone(noOperations, "query:apiKey=" + KEY))
                    .isEqualTo("the document describes no operation");
        }

        private static String whyWithNone(ApiModel model, String typed) {
            List<CredentialPlan.Placed> placed =
                    gather(model, AuthGiven.typed(typed, 1)).plan().placed();
            assertThat(placed).hasSize(1);
            return placed.get(0).whyWithNone().orElseThrow();
        }
    }

    @Nested
    class WhatIsMissing {

        @Test
        void only_the_operations_asking_for_a_key_nobody_gave_are_named() {
            CredentialPlan plan = gather(petstore()).plan();

            assertThat(plan.isEmpty()).isTrue();
            assertThat(plan.missing()).singleElement().satisfies(missing -> {
                assertThat(missing.scheme()).isEqualTo("api_key");
                assertThat(missing.place()).isEqualTo(new Place(Place.Where.HEADER, "api_key"));
                assertThat(missing.operations()).extracting(OperationId::value)
                        .containsExactlyInAnyOrder("getPetById", "getInventory");
                assertThat(missing.askedForNowhere()).isFalse();
            });
        }

        @Test
        void an_operation_anybody_may_call_or_asking_for_more_than_keys_is_not_counted() {
            ApiModel model = model(Map.of("api_key", IN_THE_HEADER,
                            "oauth", new SecurityScheme.Other("oauth2")),
                    Optional.empty(),
                    get("anybody", "/a").withSecurity(new SecurityRequirement(
                            List.of(Set.of(), Set.of("api_key")))),
                    get("withOauth", "/b").withSecurity(new SecurityRequirement(
                            List.of(Set.of("api_key", "oauth")))),
                    get("theKey", "/c").withSecurity(requiring("api_key")));

            assertThat(gather(model).plan().missing()).singleElement()
                    .extracting(CredentialPlan.Missing::operations)
                    .isEqualTo(Set.of(OperationId.of("theKey")));
        }

        @Test
        void a_key_asked_for_nowhere_is_missing_from_every_operation_until_given() {
            ApiModel two = model(orderedSchemes(
                            "first", new SecurityScheme.ApiKey(ParameterLocation.QUERY, "api_key"),
                            "second", new SecurityScheme.ApiKey(ParameterLocation.HEADER, "X-Key")),
                    Optional.empty(),
                    get("recipes", "/recipes"),
                    get("open", "/open").withSecurity(SecurityRequirement.none()));

            List<CredentialPlan.Missing> missing = gather(two).plan().missing();
            assertThat(missing).extracting(CredentialPlan.Missing::scheme)
                    .containsExactly("first", "second");
            assertThat(missing).allSatisfy(each -> {
                assertThat(each.askedForNowhere()).isTrue();
                assertThat(each.operations()).containsExactly(OperationId.of("recipes"));
            });
            assertThat(gather(two, AuthGiven.typed("first=" + KEY, 1)).plan().missing())
                    .isEmpty();
        }
    }

    @Nested
    class TheModelToFillIn {

        @Test
        void with_no_key_the_model_to_fill_in_is_the_same_model() {
            ApiModel model = languageTool();

            assertThat(gather(model).plan().modelToFillIn(model)).isSameAs(model);
            assertThat(CredentialPlan.none().modelToFillIn(model)).isSameAs(model);
            assertThat(CredentialPlan.none().isEmpty()).isTrue();
            assertThat(CredentialPlan.none().placed()).isEmpty();
            assertThat(CredentialPlan.none().missing()).isEmpty();
        }

        @Test
        void an_input_the_key_fills_is_left_out_and_other_operations_stay_the_same() {
            ApiModel model = petstore();
            ApiModel trimmed = gather(model, AuthGiven.typed(KEY, 1)).plan().modelToFillIn(model);

            assertThat(trimmed.operation(OperationId.of("deletePet")).orElseThrow().parameters())
                    .extracting(Parameter::name).containsExactly("petId");
            assertThat(trimmed.operation(OperationId.of("getInventory")))
                    .containsSame(model.operation(OperationId.of("getInventory")).orElseThrow());
            assertThat(trimmed.securitySchemes()).isEqualTo(model.securitySchemes());
        }

        @Test
        void a_form_field_is_left_out_of_its_schema_examples_and_limits() {
            ApiModel model = languageTool();
            ApiModel trimmed = gather(model, AuthGiven.typed("query:apiKey=" + KEY, 1)).plan()
                    .modelToFillIn(model);

            BodyContent form = trimmed.operation(OperationId.of("addWord")).orElseThrow()
                    .requestBody().orElseThrow().content().get(ModelToFillIn.FORM);
            ObjectSchema shape = (ObjectSchema) form.schema();
            assertThat(shape.properties()).containsOnlyKeys("word");
            assertThat(shape.required()).containsExactly("word");
            assertThat(shape.minProperties()).contains(0);
            assertThat(shape.maxProperties()).contains(1);
            assertThat(shape.metadata().examples())
                    .containsExactly(JsonValue.object(Map.of("word", JsonValue.of("a"))));
            assertThat(shape.metadata().defaultValue())
                    .contains(JsonValue.object(Map.of("word", JsonValue.of("b"))));
            assertThat(shape.metadata().enumeration()).containsExactly(JsonValue.of("unchanged"));
            assertThat(form.examples())
                    .containsExactly(JsonValue.object(Map.of("word", JsonValue.of("c"))));
            assertThat(trimmed.operation(OperationId.of("words")).orElseThrow().parameters())
                    .extracting(Parameter::name).containsExactly("username");
        }

        @Test
        void a_form_with_a_named_or_choice_schema_loses_the_field_in_every_schema() {
            ObjectSchema named = ObjectSchema.of(fields("apiKey", "word"), Set.of("apiKey"));
            ObjectSchema other = ObjectSchema.of(fields("apiKey", "text"), Set.of());
            ApiModel model = model(Map.of(), Optional.empty(),
                    post("byName", "/a", SchemaReference.to("Form")),
                    post("byChoice", "/b", ChoiceSchema.of(List.of(SchemaReference.to("Form"),
                            other))),
                    post("loop", "/c", SchemaReference.to("Loop")))
                    .withSchemas(Map.of("Form", named, "Loop", SchemaReference.to("Loop")));

            ApiModel trimmed = gather(model, AuthGiven.typed("query:apiKey=" + KEY, 1)).plan()
                    .modelToFillIn(model);

            assertThat(formOf(trimmed, "byName")).isInstanceOfSatisfying(ObjectSchema.class,
                    shape -> assertThat(shape.properties()).containsOnlyKeys("word"));
            assertThat(formOf(trimmed, "byChoice")).isInstanceOfSatisfying(ChoiceSchema.class,
                    choice -> assertThat(choice.alternatives()).allSatisfy(alternative ->
                            assertThat(((ObjectSchema) alternative).properties())
                                    .doesNotContainKey("apiKey")));
            assertThat(formOf(trimmed, "loop")).isEqualTo(SchemaReference.to("Loop"));
            assertThat(trimmed.schema("Form")).contains(named);
        }
    }

    @Nested
    class ShapesThatLeadBack {

        @Test
        void each_named_schema_is_copied_once_not_once_for_every_way_round() {
            // Every shape a choice among the others and the form itself: followed afresh each time,
            // every way round would multiply the work by four, over and over. Three shapes rather
            // than four already take seconds that way.
            ObjectSchema theFields = ObjectSchema.of(fields("apiKey", "word"), Set.of("apiKey"));
            Map<String, CanonicalSchema> shapes = new LinkedHashMap<>();
            shapes.put("Form", ChoiceSchema.of(List.of(SchemaReference.to("A"),
                    SchemaReference.to("B"), SchemaReference.to("C"), SchemaReference.to("D"),
                    theFields)));
            for (String name : List.of("A", "B", "C", "D")) {
                List<CanonicalSchema> others = new ArrayList<>();
                for (String other : List.of("A", "B", "C", "D", "Form")) {
                    if (!other.equals(name)) {
                        others.add(SchemaReference.to(other));
                    }
                }
                shapes.put(name, ChoiceSchema.of(others));
            }
            ApiModel model = model(Map.of(), Optional.empty(),
                    post("addWord", "/words", SchemaReference.to("Form"))).withSchemas(shapes);

            ApiModel trimmed = assertTimeoutPreemptively(Duration.ofSeconds(5), () ->
                    gather(model, AuthGiven.typed("query:apiKey=" + KEY, 1)).plan()
                            .modelToFillIn(model));

            assertThat(formOf(trimmed, "addWord")).isInstanceOfSatisfying(ChoiceSchema.class,
                    choice -> assertThat(choice.alternatives().get(4))
                            .isInstanceOfSatisfying(ObjectSchema.class, shape ->
                                    assertThat(shape.properties()).containsOnlyKeys("word")));
        }
    }

    private static List<String> operationsWithAKey(CredentialPlan plan, ApiModel model) {
        List<String> with = new ArrayList<>();
        for (Operation operation : model.operations()) {
            if (!plan.forOperation(operation.id()).isEmpty()) {
                with.add(operation.id().value());
            }
        }
        return with;
    }

    private static CanonicalSchema formOf(ApiModel model, String operation) {
        return model.operation(OperationId.of(operation)).orElseThrow().requestBody().orElseThrow()
                .content().get(ModelToFillIn.FORM).schema();
    }
}
