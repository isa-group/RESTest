package io.restest.gen;

import static io.restest.gen.Operations.CREATE_PET;
import static io.restest.gen.Operations.LIST_PETS;
import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.execution.ParameterValue;
import io.restest.core.execution.TestCase;
import io.restest.core.execution.ValueOrigin;
import io.restest.core.json.JsonValue;
import io.restest.core.model.ApiModel;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.Parameter;
import io.restest.core.model.ParameterLocation;
import io.restest.core.model.RequestBodyModel;
import io.restest.core.schema.ObjectSchema;
import io.restest.core.schema.SchemaMetadata;
import io.restest.core.schema.SchemaReference;
import io.restest.core.schema.StringSchema;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class RandomTestCaseGeneratorStrategiesTest {

    @Test
    void some_requests_push_at_the_api() {
        Operation search = Operation.of(HttpMethod.GET, "/pets", List.of(
                Parameter.of("name", ParameterLocation.QUERY, true, StringSchema.of()),
                Parameter.of("age", ParameterLocation.QUERY, true,
                        io.restest.core.schema.NumberSchema.of(
                                io.restest.core.schema.NumberKind.INTEGER))));
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(
                ApiModel.of("Pets", "1.0", List.of(search)), 4242L,
                List.of(awkward("", -1)));

        // Enough draws that a tenth, the share RESTest carries, is told from half of it.
        int draws = 500;
        int pushing = 0;
        for (int draw = 0; draw < draws; draw++) {
            TestCase testCase = generator.generate(search).orElseThrow();
            boolean fromTheListToPushWith = testCase.parameterValues().stream()
                    .map(io.restest.core.execution.ParameterValue::origin)
                    .anyMatch(origin -> origin.equals(
                            new io.restest.core.execution.ValueOrigin.Generated("fuzzing")));
            if (fromTheListToPushWith) {
                pushing++;
                // Every parameter at once, never a mixture: an API stops reading at the first thing
                // it does not like, so a request with one awkward value among good ones would teach
                // nothing that this one does not.
                assertThat(testCase.parameterValues()).allSatisfy(value ->
                        assertThat(value.origin()).isEqualTo(
                                new io.restest.core.execution.ValueOrigin.Generated("fuzzing")));
            }
        }

        // The share is read from the plan this generator follows, so that changing it is one
        // test's business. A fair draw lands within three standard deviations of what it asks for.
        double share = generator.campaign().strategies().stream()
                .filter(Campaign.PlannedStrategy::pushesAtTheApi).findFirst().orElseThrow()
                .share() / (double) Campaign.WHOLE;
        double expected = draws * share;
        double spread = 3 * Math.sqrt(draws * share * (1 - share));
        assertThat(pushing)
                .describedAs("a fair draw lands within three standard deviations of the share")
                .isBetween((int) Math.floor(expected - spread), (int) Math.ceil(expected + spread));
        assertThat(generator.fuzzingDictionaryNames()).containsExactly("fuzzing");
    }

    @Test
    void the_share_asked_for_is_delivered_however_many_fuzzing_dictionaries_are_given() {
        // The number people will change first, so it is the number that has to be right. Bands are
        // wide enough that a fair draw never trips them and narrow enough that a share of one and
        // a share of three could not both pass.
        assertThat(howOftenRefused(0, 1)).isZero();
        assertThat(howOftenRefused(25, 1)).isBetween(180, 320);
        assertThat(howOftenRefused(50, 1)).isBetween(430, 570);
        assertThat(howOftenRefused(75, 1)).isBetween(680, 820);
        assertThat(howOftenRefused(100, 1)).isEqualTo(1000);

        // Three lists divide the same quarter between them rather than taking a quarter each.
        assertThat(howOftenRefused(25, 3))
                .describedAs("asking for a quarter has to mean a quarter whether one list of "
                        + "awkward values is in play or three")
                .isBetween(180, 320);
    }

    private static int howOftenRefused(int share, int lists) {
        Operation search = Operation.of(HttpMethod.GET, "/pets", List.of(
                Parameter.of("name", ParameterLocation.QUERY, true, StringSchema.of())));
        List<Dictionary> awkward = IntStream.range(0, lists)
                .mapToObj(each -> awkward("", -1, "fuzzing"))
                .map(Dictionary.class::cast)
                .toList();
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(
                ApiModel.of("Pets", "1.0", List.of(search)), 20260918L, awkward,
                Plans.pushing(share));
        java.util.Set<String> refusing = generator.fuzzingDictionaryNames();

        return (int) IntStream.range(0, 1000)
                .mapToObj(draw -> generator.generate(search).orElseThrow())
                .filter(testCase -> testCase.parameterValues().stream()
                        .map(io.restest.core.execution.ParameterValue::origin)
                        .anyMatch(origin -> origin instanceof io.restest.core.execution.ValueOrigin
                                .Generated made && refusing.contains(made.source())))
                .count();
    }

    @Test
    void a_dictionary_written_for_the_api_is_sent() {
        Operation search = Operation.of(HttpMethod.GET, "/pets", List.of(
                Parameter.of("name", ParameterLocation.QUERY, true, StringSchema.of())));
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(
                ApiModel.of("Pets", "1.0", List.of(search)), 4242L,
                List.of(ours("GET /pets", "name", "Leo")), chaining());

        assertThat(generator.generate(search).orElseThrow()
                .parameterValue("name", ParameterLocation.QUERY).orElseThrow().value())
                .describedAs("a plan that asks the lists before anything else sends what they say. "
                        + "The plan RESTest carries weighs them against the rest instead, which is "
                        + "its own decision and measured where it is made")
                .isEqualTo(io.restest.core.json.JsonValue.of("Leo"));
    }

    @Test
    void every_dictionary_given_is_asked_in_the_order_given() {
        Operation search = Operation.of(HttpMethod.GET, "/pets", List.of(
                Parameter.of("name", ParameterLocation.QUERY, true, StringSchema.of())));
        ApiModel pets = ApiModel.of("Pets", "1.0", List.of(search));
        Dictionary first = ours("GET /pets", "name", "from the first");
        Dictionary second = ours("GET /pets", "name", "from the second");

        assertThat(sent(new RandomTestCaseGenerator(pets, 4242L, List.of(first, second),
                chaining()), search))
                .isEqualTo("from the first");
        assertThat(sent(new RandomTestCaseGenerator(pets, 4242L, List.of(second, first),
                chaining()), search))
                .describedAs("nothing about the lists themselves ranks one above the other")
                .isEqualTo("from the second");
    }

    @Test
    void the_campaign_says_whether_a_dictionary_comes_before_or_after_the_example() {
        io.restest.core.schema.CanonicalSchema sampled = new StringSchema(
                SchemaMetadata.none().withExamples(
                        List.of(io.restest.core.json.JsonValue.of("from the document"))),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
        Operation search = Operation.of(HttpMethod.GET, "/pets", List.of(
                Parameter.of("name", ParameterLocation.QUERY, true, sampled)));
        ApiModel pets = ApiModel.of("Pets", "1.0", List.of(search));
        Dictionary forThisParameter = ours("GET /pets", "name", "for this parameter");

        assertThat(sent(new RandomTestCaseGenerator(pets, 4242L, List.of(forThisParameter),
                planOf(theList("ours"), step(Campaign.Builtin.EXAMPLE))), search))
                .describedAs("named before the document, a list is asked before it")
                .isEqualTo("for this parameter");
        assertThat(sent(new RandomTestCaseGenerator(pets, 4242L, List.of(forThisParameter),
                planOf(step(Campaign.Builtin.EXAMPLE), theList("ours"))), search))
                .describedAs("named after it, the document's own sample is asked first, and wins")
                .isEqualTo("from the document");
    }

    @Test
    void a_weighted_campaign_gives_random_a_turn_where_the_document_offers_one_example() {
        io.restest.core.schema.CanonicalSchema sampled = new StringSchema(
                SchemaMetadata.none().withExamples(
                        List.of(io.restest.core.json.JsonValue.of("the one sample"))),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
        Operation search = Operation.of(HttpMethod.GET, "/pets", List.of(
                Parameter.of("name", ParameterLocation.QUERY, true, sampled)));
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(
                ApiModel.of("Pets", "1.0", List.of(search)), 4242L, List.of(),
                planOf(new Campaign.Entry.Group(List.of(
                        new Campaign.Share(
                                new Campaign.Source.Builtin(Campaign.Builtin.EXAMPLE), 50),
                        new Campaign.Share(
                                new Campaign.Source.Builtin(Campaign.Builtin.RANDOM), 50)))));

        java.util.Set<String> seen = new java.util.LinkedHashSet<>();
        for (int draw = 0; draw < 40; draw++) {
            seen.add(sent(generator, search));
        }
        assertThat(seen)
                .describedAs("the whole reason a plan can weight its sources instead of ordering "
                        + "them: asked in turn, the sample would be the only value ever sent")
                .contains("the one sample")
                .hasSizeGreaterThan(1);
    }

    @Test
    void nothing_overrides_an_enum_the_document_declares() {
        io.restest.core.schema.CanonicalSchema onlyThese = new StringSchema(
                SchemaMetadata.none().withEnumeration(List.of(
                        io.restest.core.json.JsonValue.of("available"),
                        io.restest.core.json.JsonValue.of("sold"))),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
        Operation search = Operation.of(HttpMethod.GET, "/pets", List.of(
                Parameter.of("status", ParameterLocation.QUERY, true, onlyThese)));
        ApiModel pets = ApiModel.of("Pets", "1.0", List.of(search));
        // Written for this very parameter, so by every other rule here it would win. A closed list
        // is not advice, though: it is the whole set of values the API takes, and sending anything
        // else is sending a value the document says is not allowed.
        Dictionary written = ours("GET /pets", "status", "not on the list");
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(pets, 4242L,
                List.of(written), Plans.neverPushing());

        for (int draw = 0; draw < 50; draw++) {
            assertThat(sent(generator, search, "status")).isIn("available", "sold");
        }

        // The same list, where the document closes nothing, is sent: so the list does name this
        // place, and what keeps it out above is the closed list alone.
        Operation open = Operation.of(HttpMethod.GET, "/pets", List.of(
                Parameter.of("status", ParameterLocation.QUERY, true, StringSchema.of())));
        RandomTestCaseGenerator withoutAClosedList = new RandomTestCaseGenerator(
                ApiModel.of("Pets", "1.0", List.of(open)), 4242L, List.of(written),
                Plans.neverPushing());
        assertThat(IntStream.range(0, 50).mapToObj(draw -> sent(withoutAClosedList, open, "status")))
                .contains("not on the list");
    }

    @Test
    void a_dictionary_entry_for_a_property_of_the_body_fills_that_property() {
        Operation addOwner = Operation.of(HttpMethod.POST, "/owners")
                .withRequestBody(RequestBodyModel.json(ObjectSchema.of(Map.of(
                        "city", StringSchema.of(),
                        "telephone", StringSchema.of()), Set.of("city", "telephone")), true));
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(model(addOwner), 4242L,
                List.of(DictionaryDocument.read("""
                        {"version": 1, "name": "ours", "keyedBy": "operationAndParameter",
                         "values": {"POST /owners": {"body.city": ["Seville"]}}}""", "ours")),
                Plans.neverPushing());

        for (int draw = 0; draw < 10; draw++) {
            JsonValue body = generator.generate(addOwner).orElseThrow().body().orElseThrow()
                    .value();
            assertThat(((JsonValue.JsonObject) body).member("city"))
                    .describedAs("the entry names one piece of this operation's body, and that is "
                            + "the piece it fills")
                    .contains(JsonValue.of("Seville"));
        }
    }

    @Test
    void a_dictionary_entry_for_the_whole_body_is_sent_whole_with_no_entry_for_its_properties_put_in() {
        Operation addOwner = Operation.of(HttpMethod.POST, "/owners")
                .withRequestBody(RequestBodyModel.json(ObjectSchema.of(Map.of(
                        "city", StringSchema.of()), Set.of("city")), true));
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(model(addOwner), 4242L,
                List.of(DictionaryDocument.read("""
                        {"version": 1, "name": "ours", "keyedBy": "operationAndParameter",
                         "values": {"POST /owners": {
                            "body": [{"city": "whole"}], "body.city": ["a piece"]}}}""",
                        "ours")), chaining());

        for (int draw = 0; draw < 10; draw++) {
            JsonValue body = generator.generate(addOwner).orElseThrow().body().orElseThrow()
                    .value();
            assertThat(((JsonValue.JsonObject) body).member("city"))
                    .describedAs("somebody who writes a whole body means that body; rewriting a "
                            + "piece of it would destroy the reason for writing it whole")
                    .contains(JsonValue.of("whole"));
        }
    }

    @Test
    void a_dictionary_entry_for_an_element_or_a_property_of_a_parameter_fills_it() {
        Operation search = Operation.of(HttpMethod.GET, "/pets", List.of(
                Parameter.of("tags", ParameterLocation.QUERY, true,
                        io.restest.core.schema.ArraySchema.of(StringSchema.of())),
                Parameter.of("filter", ParameterLocation.QUERY, true,
                        ObjectSchema.of(Map.of("city", StringSchema.of()), Set.of("city")))));
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(model(search), 4242L,
                List.of(DictionaryDocument.read("""
                        {"version": 1, "name": "ours", "keyedBy": "operationAndParameter",
                         "values": {"GET /pets": {
                            "tags[]": ["urgent"], "filter.city": ["Seville"]}}}""", "ours")),
                Plans.neverPushing());

        TestCase testCase = generator.generate(search).orElseThrow();

        assertThat(((JsonValue.JsonArray) testCase
                .parameterValue("tags", ParameterLocation.QUERY).orElseThrow().value()).elements())
                .isNotEmpty()
                .allSatisfy(element -> assertThat(element).isEqualTo(JsonValue.of("urgent")));
        assertThat(((JsonValue.JsonObject) testCase
                .parameterValue("filter", ParameterLocation.QUERY).orElseThrow().value())
                .member("city"))
                .contains(JsonValue.of("Seville"));
    }

    @Test
    void a_dictionary_entry_for_the_elements_of_an_array_in_the_body_fills_every_element() {
        Operation addOwner = Operation.of(HttpMethod.POST, "/owners")
                .withRequestBody(RequestBodyModel.json(ObjectSchema.of(Map.of(
                        "tags", new io.restest.core.schema.ArraySchema(SchemaMetadata.none(),
                                ObjectSchema.of(Map.of("label", StringSchema.of()),
                                        Set.of("label")),
                                Optional.of(1), Optional.of(3), false)),
                        Set.of("tags")), true));
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(model(addOwner), 4242L,
                List.of(DictionaryDocument.read("""
                        {"version": 1, "name": "ours", "keyedBy": "operationAndParameter",
                         "values": {"POST /owners": {"body.tags[].label": ["urgent"]}}}""",
                        "ours")), Plans.neverPushing());

        JsonValue body = generator.generate(addOwner).orElseThrow().body().orElseThrow().value();

        assertThat(((JsonValue.JsonArray) ((JsonValue.JsonObject) body).member("tags")
                .orElseThrow()).elements())
                .describedAs("a list of values is for every element, there being no one element "
                        + "somebody could have meant")
                .isNotEmpty()
                .allSatisfy(element -> assertThat(((JsonValue.JsonObject) element).member("label"))
                        .contains(JsonValue.of("urgent")));
    }

    @Test
    void an_enum_behind_a_reference_beats_a_dictionary_inside_a_body_too() {
        Operation addPet = Operation.of(HttpMethod.POST, "/pets")
                .withRequestBody(RequestBodyModel.json(ObjectSchema.of(Map.of(
                        "status", new SchemaReference(SchemaMetadata.none(), "PetStatus")),
                        Set.of("status")), true));
        ApiModel pets = ApiModel.of("Pets", "1.0", List.of(addPet)).withSchemas(Map.of("PetStatus",
                new StringSchema(SchemaMetadata.none().withEnumeration(
                        List.of(JsonValue.of("available"), JsonValue.of("sold"))),
                        Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty())));
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(pets, 4242L,
                List.of(DictionaryDocument.read("""
                        {"version": 1, "name": "ours", "keyedBy": "operationAndParameter",
                         "values": {"POST /pets": {"body.status": ["neverSent"]}}}""", "ours")),
                Plans.neverPushing());

        for (int draw = 0; draw < 20; draw++) {
            JsonValue body = generator.generate(addPet).orElseThrow().body().orElseThrow().value();
            assertThat(((JsonValue.JsonObject) body).member("status"))
                    .describedAs("the document named the only values the API takes; a pointer to "
                            + "the shape that says so does not make them advice")
                    .isIn(Optional.of(JsonValue.of("available")), Optional.of(JsonValue.of("sold")));
        }
    }

    @Test
    void a_name_declared_twice_is_filled_from_the_dictionary_where_it_has_no_enum() {
        Operation updatePet = Operation.of(HttpMethod.PUT, "/pets/{petId}", List.of(
                Parameter.of("petId", ParameterLocation.PATH, true, StringSchema.of()),
                Parameter.of("petId", ParameterLocation.QUERY, true,
                        new StringSchema(SchemaMetadata.none().withEnumeration(
                                List.of(JsonValue.of("one"), JsonValue.of("two"))),
                                Optional.empty(), Optional.empty(), Optional.empty(),
                                Optional.empty()))));
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(model(updatePet), 4242L,
                List.of(DictionaryDocument.read("""
                        {"version": 1, "name": "ours", "keyedBy": "operationAndParameter",
                         "values": {"PUT /pets/{petId}": {"petId": ["7"]}}}""", "ours")),
                chaining());

        TestCase testCase = generator.generate(updatePet).orElseThrow();

        assertThat(testCase.parameterValue("petId", ParameterLocation.PATH).orElseThrow().value())
                .describedAs("this is why an entry for a name declared twice is never called dead")
                .isEqualTo(JsonValue.of("7"));
        assertThat(testCase.parameterValue("petId", ParameterLocation.QUERY).orElseThrow().value())
                .describedAs("and this is why it cannot be called live either")
                .isIn(JsonValue.of("one"), JsonValue.of("two"));
    }

    @Test
    void a_reference_and_a_shape_written_in_place_behave_alike_at_the_depth_limit() {
        io.restest.core.schema.CanonicalSchema leaf =
                new SchemaReference(SchemaMetadata.none(), "Leaf");
        Operation deep = Operation.of(HttpMethod.POST, "/deep")
                .withRequestBody(RequestBodyModel.json(ObjectSchema.of(
                        Map.of("a", ObjectSchema.of(Map.of("b", ObjectSchema.of(
                                Map.of("c", ObjectSchema.of(Map.of("d", leaf), Set.of("d"))),
                                Set.of("c"))), Set.of("b"))), Set.of("a")), true));
        ApiModel model = ApiModel.of("Deep", "1.0", List.of(deep))
                .withSchemas(Map.of("Leaf", StringSchema.of()));
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(model, 4242L,
                List.of(DictionaryDocument.read("""
                        {"version": 1, "name": "ours", "keyedBy": "operationAndParameter",
                         "values": {"POST /deep": {"body.a.b.c.d": ["from the list"]}}}""",
                        "ours")), Plans.neverPushing());

        assertThat(generator.untestableOperations())
                .describedAs("being too deep to invent anything more is not a reason to stop "
                        + "asking whoever might know the value")
                .isEmpty();
        JsonValue body = generator.generate(deep).orElseThrow().body().orElseThrow().value();
        assertThat(((JsonValue.JsonObject) ((JsonValue.JsonObject) ((JsonValue.JsonObject)
                ((JsonValue.JsonObject) body).member("a").orElseThrow()).member("b").orElseThrow())
                .member("c").orElseThrow()).member("d"))
                .contains(JsonValue.of("from the list"));
    }

    @Test
    void a_campaign_keeps_the_run_to_its_operations_and_reports_them_apart_from_the_untestable() {
        Operation listing = Operation.of(HttpMethod.GET, "/pets");
        Operation adding = Operation.of(HttpMethod.POST, "/pets");
        ApiModel pets = ApiModel.of("Pets", "1.0", List.of(listing, adding));
        Campaign safeOnly = new Campaign(
                List.of(new Campaign.PlannedStrategy("nominal", 100,
                        List.of(step(Campaign.Builtin.RANDOM)))),
                WhichOperations.of(java.util.Set.of(HttpMethod.GET), List.of()));

        RandomTestCaseGenerator generator =
                new RandomTestCaseGenerator(pets, 1L, List.of(), safeOnly);

        assertThat(generator.testableOperations()).containsExactly(listing);
        assertThat(generator.campaignExcludedOperations())
                .describedAs("somebody asked for this one to be left alone, which is not the same "
                        + "as the document making it impossible, and a run that confused the two "
                        + "would report a plan working exactly as intended as a fault in the API")
                .containsExactly(adding.id());
        assertThat(generator.untestableOperations()).isEmpty();
    }

    @Test
    void the_fuzzing_strategy_is_dropped_with_no_fuzzing_dictionary_and_one_missing_a_dictionary_is_kept() {
        io.restest.core.schema.CanonicalSchema onlyThese = new StringSchema(
                SchemaMetadata.none().withEnumeration(List.of(
                        JsonValue.of("available"), JsonValue.of("sold"))),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
        Operation search = Operation.of(HttpMethod.GET, "/pets", List.of(
                Parameter.of("status", ParameterLocation.QUERY, true, onlyThese)));
        ApiModel pets = ApiModel.of("Pets", "1.0", List.of(search));
        // A plan of the shape anybody writes for a list of their own, beside one that pushes.
        Campaign plan = new Campaign(List.of(
                new Campaign.PlannedStrategy("nominal", 50,
                        List.of(theList("my-good-values"), step(Campaign.Builtin.ENUM))),
                new Campaign.PlannedStrategy("pushing", 50,
                        List.of(theList("fuzzing"), step(Campaign.Builtin.RANDOM)))),
                WhichOperations.everything());

        RandomTestCaseGenerator withAListToPushWith = new RandomTestCaseGenerator(pets, 1L,
                List.of(Dictionaries.fuzzing().orElseThrow()), plan);
        assertThat(withAListToPushWith.fuzzingDictionaryNames())
                .describedAs("'my-good-values' was not handed over either, and that must not cost "
                        + "the nominal strategy its place")
                .containsExactly("fuzzing");
        assertThat(sentOften(withAListToPushWith, search))
                .describedAs("half the run is still the nominal strategy, which still has the "
                        + "document's closed list to ask")
                .contains("available");

        RandomTestCaseGenerator withNothingToPushWith =
                new RandomTestCaseGenerator(pets, 1L, List.of(), plan);
        assertThat(withNothingToPushWith.fuzzingDictionaryNames())
                .describedAs("nothing awkward to send, so the strategy that would have sent it is "
                        + "left out rather than spending half the run on invented values under "
                        + "another name")
                .isEmpty();
        assertThat(sentOften(withNothingToPushWith, search))
                .describedAs("and every request now comes from the nominal strategy, so the "
                        + "document's closed list is honoured every time - which is the thing "
                        + "the dropped strategy had no step for")
                .containsExactlyInAnyOrder("available", "sold");
    }

    @Test
    void a_strategy_whose_every_source_is_missing_is_refused() {
        ApiModel pets = ApiModel.of("Pets", "1.0",
                List.of(Operation.of(HttpMethod.GET, "/pets")));
        Campaign namesOnlyWhatIsMissing = new Campaign(
                List.of(new Campaign.PlannedStrategy("mine", 100, List.of(theList("nowhere")))),
                WhichOperations.everything());

        org.assertj.core.api.Assertions
                .assertThatThrownBy(() -> new RandomTestCaseGenerator(pets, 1L, List.of(),
                        namesOnlyWhatIsMissing))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("could not fill in a single value");
    }

    @Test
    void a_campaign_that_can_do_nothing_is_refused() {
        ApiModel pets = ApiModel.of("Pets", "1.0",
                List.of(Operation.of(HttpMethod.GET, "/pets")));
        Campaign everythingPushes = new Campaign(
                List.of(new Campaign.PlannedStrategy("pushing", 100,
                        List.of(theList("fuzzing"), step(Campaign.Builtin.RANDOM)))),
                WhichOperations.everything());

        org.assertj.core.api.Assertions
                .assertThatThrownBy(() -> new RandomTestCaseGenerator(pets, 1L, List.of(),
                        everythingPushes))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nothing for the run to do");
    }

    private static java.util.Set<String> sentOften(RandomTestCaseGenerator generator,
            Operation operation) {
        java.util.Set<String> seen = new java.util.LinkedHashSet<>();
        for (int draw = 0; draw < 60; draw++) {
            generator.generate(operation)
                    .flatMap(testCase -> testCase.parameterValue("status",
                            ParameterLocation.QUERY))
                    .ifPresent(value -> seen.add(value.value()
                            instanceof io.restest.core.json.JsonValue.JsonString text
                            ? text.value() : String.valueOf(value.value())));
        }
        return seen;
    }

    private static Campaign chaining() {
        return planOf(step(Campaign.Builtin.ENUM), everyListGiven(),
                step(Campaign.Builtin.EXAMPLE), step(Campaign.Builtin.DEFAULT),
                step(Campaign.Builtin.RANDOM));
    }

    private static Campaign planOf(Campaign.Entry... sources) {
        return new Campaign(
                List.of(new Campaign.PlannedStrategy("nominal", 100, List.of(sources))),
                WhichOperations.everything());
    }

    private static Campaign.Entry step(Campaign.Builtin source) {
        return new Campaign.Entry.Single(new Campaign.Source.Builtin(source));
    }

    private static Campaign.Entry everyListGiven() {
        return new Campaign.Entry.Single(new Campaign.Source.EveryListGiven());
    }

    private static Campaign.Entry theList(String named) {
        return new Campaign.Entry.Single(new Campaign.Source.OneList(named));
    }

    private static String sent(RandomTestCaseGenerator generator, Operation operation) {
        return sent(generator, operation, "name");
    }

    private static String sent(RandomTestCaseGenerator generator, Operation operation,
            String parameter) {
        return ((io.restest.core.json.JsonValue.JsonString) generator.generate(operation)
                .orElseThrow().parameterValue(parameter, ParameterLocation.QUERY).orElseThrow()
                .value()).value();
    }

    private static Dictionary ours(String operation, String place, String value) {
        return DictionaryDocument.read("""
                {"version": 1, "name": "ours", "keyedBy": "operationAndParameter",
                 "values": {"%s": {"%s": ["%s"]}}}""".formatted(operation, place, value), "ours");
    }

    @Test
    void without_a_fuzzing_dictionary_no_request_pushes_at_the_api() {
        Operation search = Operation.of(HttpMethod.GET, "/pets", List.of(
                Parameter.of("name", ParameterLocation.QUERY, true, StringSchema.of())));
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(
                ApiModel.of("Pets", "1.0", List.of(search)), 4242L, List.of());

        assertThat(generator.fuzzingDictionaryNames()).isEmpty();
        for (int draw = 0; draw < 50; draw++) {
            assertThat(generator.generate(search).orElseThrow().parameterValues())
                    .allSatisfy(value -> assertThat(value.origin())
                            .isNotEqualTo(new io.restest.core.execution.ValueOrigin
                                    .Generated("awkward")));
        }
    }

    private static Dictionary awkward(String forText, long forWholeNumbers) {
        return awkward(forText, forWholeNumbers, "fuzzing");
    }

    private static Dictionary awkward(String forText, long forWholeNumbers, String called) {
        return new Dictionary() {
            @Override
            public List<io.restest.core.json.JsonValue> valuesFor(
                    io.restest.core.gen.ValueRequest request) {
                return request.schema() instanceof StringSchema
                        ? List.of(io.restest.core.json.JsonValue.of(forText))
                        : List.of(io.restest.core.json.JsonValue.of(forWholeNumbers));
            }

            @Override
            public String name() {
                return called;
            }
        };
    }

    @Test
    void a_body_pushes_at_the_api_as_often_as_any_other_value() {
        RandomTestCaseGenerator generator = generatorFor(CREATE_PET);

        List<Boolean> anObjectWithAName = IntStream.range(0, 60)
                .mapToObj(draw -> generator.generate(CREATE_PET).orElseThrow().body().orElseThrow()
                        .value())
                .map(body -> body instanceof JsonValue.JsonObject object
                        && object.members().containsKey("name"))
                .distinct()
                .toList();

        assertThat(anObjectWithAName)
                .describedAs("a run spends part of its time pushing at the API, and a whole body "
                        + "drawn from the list of awkward values - a null, an empty object - is "
                        + "what that looks like for an operation that takes one")
                .containsExactlyInAnyOrder(true, false);
    }

    @Test
    void a_run_listens_to_its_responses_only_when_the_campaign_asks() {
        RandomTestCaseGenerator asksForIt = new RandomTestCaseGenerator(model(LIST_PETS), 20260922L,
                List.of(), planOf(step(Campaign.Builtin.OBSERVED), step(Campaign.Builtin.RANDOM)));
        RandomTestCaseGenerator doesNot = new RandomTestCaseGenerator(model(LIST_PETS), 20260922L,
                List.of(), planOf(step(Campaign.Builtin.RANDOM)));

        assertThat(asksForIt.runListeners()).isNotEmpty();
        assertThat(doesNot.runListeners())
                .describedAs("a run that does not watch its own replies is one the same starting "
                        + "number repeats exactly, and most runs should stay that way")
                .isEmpty();
    }

    @Test
    void a_value_the_api_returned_is_sent_next_once_heard() {
        Operation getPet = Operation.of(HttpMethod.GET, "/pets/{petId}", List.of(
                        Parameter.of("petId", ParameterLocation.PATH, true, StringSchema.of())))
                .withId(OperationId.of("getPet"))
                .withResponses(List.of(io.restest.core.model.ResponseModel.json("200",
                        ObjectSchema.of(Map.of("petId", StringSchema.of())))));
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(model(getPet), 20260922L,
                List.of(), planOf(step(Campaign.Builtin.OBSERVED), step(Campaign.Builtin.RANDOM)));

        generator.runListeners().get(0).on(
                new io.restest.core.event.RunEvent.InteractionCompleted(java.time.Instant.EPOCH,
                        io.restest.core.execution.Interaction.answered(
                                TestCase.of(OperationId.of("getPet"), List.of()),
                                io.restest.core.execution.HttpRequestRecord.of(HttpMethod.GET,
                                        "https://api.example/pets/1"),
                                new io.restest.core.execution.HttpResponseRecord(
                                        io.restest.core.execution.StatusLine.of(200),
                                        List.of(io.restest.core.execution.Header.of("Content-Type",
                                                "application/json")),
                                        Optional.of(io.restest.core.execution.Payload.text(
                                                "{\"petId\": \"real-one\"}", "application/json"))),
                                java.time.Instant.EPOCH, java.time.Duration.ofMillis(3))));

        ParameterValue sent = generator.generate(getPet).orElseThrow()
                .parameterValue("petId", ParameterLocation.PATH).orElseThrow();

        assertThat(((JsonValue.JsonString) sent.value()).value())
                .describedAs("an identifier that came out of the API is one that exists, where an "
                        + "invented one reaches a 404")
                .isEqualTo("real-one");
        assertThat(sent.origin())
                .describedAs("and it says which exchange it was read out of")
                .isInstanceOf(ValueOrigin.Derived.class);
    }

    @Test
    void a_value_changed_inside_a_returned_thing_is_one_the_document_allows() {
        StringSchema onlyThree = new StringSchema(
                SchemaMetadata.none().withEnumeration(List.of(JsonValue.of("available"),
                        JsonValue.of("pending"), JsonValue.of("sold"))),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
        ObjectSchema pet = ObjectSchema.of(Map.of("status", onlyThree));
        Operation updatePet = Operation.of(HttpMethod.PUT, "/pets")
                .withId(OperationId.of("updatePet"))
                .withRequestBody(RequestBodyModel.json(SchemaReference.to("Pet"), true))
                .withResponses(List.of(
                        io.restest.core.model.ResponseModel.json("200",
                                SchemaReference.to("Pet"))));
        ApiModel api = ApiModel.of("Test API", "1.0", List.of(updatePet))
                .withSchemas(Map.of("Pet", pet));
        // Arranged the way the plan RESTest ships arranges it: the closed list of values a
        // document states is asked first and answers for a value that has one. Without a step like
        // that, the only thing that can supply a replacement for a value inside a remembered thing
        // is this same memory, which holds the value already there and nothing else - so the thing
        // is offered unchanged, correctly and uselessly.
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(api, 20260922L, List.of(),
                planOf(step(Campaign.Builtin.ENUM), step(Campaign.Builtin.OBSERVED),
                        step(Campaign.Builtin.RANDOM)));
        generator.runListeners().get(0).on(
                new io.restest.core.event.RunEvent.InteractionCompleted(java.time.Instant.EPOCH,
                        io.restest.core.execution.Interaction.answered(
                                TestCase.of(OperationId.of("updatePet"), List.of()),
                                io.restest.core.execution.HttpRequestRecord.of(HttpMethod.PUT,
                                        "https://api.example/pets"),
                                new io.restest.core.execution.HttpResponseRecord(
                                        io.restest.core.execution.StatusLine.of(200),
                                        List.of(io.restest.core.execution.Header.of("Content-Type",
                                                "application/json")),
                                        Optional.of(io.restest.core.execution.Payload.text(
                                                "{\"status\": \"sold\"}", "application/json"))),
                                java.time.Instant.EPOCH, java.time.Duration.ofMillis(3))));

        List<String> sent = IntStream.range(0, 40)
                .mapToObj(draw -> generator.generate(updatePet).orElseThrow().body().orElseThrow())
                .map(body -> ((JsonValue.JsonString) ((JsonValue.JsonObject) body.value())
                        .members().get("status")).value())
                .distinct()
                .toList();

        assertThat(sent)
                .describedAs("the one value in a returned thing that gets replaced is filled by "
                        + "the whole strategy, not by invention alone: fitting the shape and "
                        + "being on the list the document says it accepts are different things")
                .isNotEmpty()
                .allSatisfy(status -> assertThat(status)
                        .isIn("available", "pending", "sold"));
        assertThat(sent)
                .describedAs("and what goes out is not an echo of what came back: a copy of "
                        + "something that already exists asks the API to make a duplicate, which "
                        + "is the one outcome changing a value exists to avoid")
                .contains("available", "pending");
    }

    private static RandomTestCaseGenerator generatorFor(Operation... operations) {
        return new RandomTestCaseGenerator(model(operations), 20260912L);
    }

    private static ApiModel model(Operation... operations) {
        return ApiModel.of("Test API", "1.0", List.of(operations));
    }
}
