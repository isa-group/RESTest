package io.restest.gen;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.event.RunEvent;
import io.restest.core.execution.Header;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.HttpResponseRecord;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.ParameterValue;
import io.restest.core.execution.Payload;
import io.restest.core.execution.StatusLine;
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
import io.restest.core.model.ResponseModel;
import io.restest.core.schema.ObjectSchema;
import io.restest.core.schema.SchemaMetadata;
import io.restest.core.schema.StringSchema;
import io.restest.core.settings.Settings;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LikeliestRequestTest {

    private static final long SEED = 20260923L;

    private static final Operation SEARCH = GeneratorOperations.SEARCH_WITH_ONE_REQUIRED_AND_FOUR_OPTIONAL;

    private static final Operation ADD_PET = Operation.of(HttpMethod.POST, "/pets")
            .withRequestBody(RequestBodyModel.json(
                    ObjectSchema.of(Map.of("name", sampled("Leo")), Set.of("name")), false));

    // Of a sample and a stated default, each of these has only one to give for its required
    // value. Which of them can be attempted shows the strategy that answered.
    private static final Operation SAMPLED = Operation.of(HttpMethod.GET, "/sampled", List.of(
            Parameter.of("s", ParameterLocation.QUERY, true, StringSchema.of())
                    .withExamples(List.of(JsonValue.of("a sample")))));

    private static final Operation DEFAULTED = Operation.of(HttpMethod.GET, "/defaulted", List.of(
            Parameter.of("d", ParameterLocation.QUERY, true, defaulted("the default"))));

    // It has both to give, so its likeliest request is built whichever strategy answers, and the
    // origin of the value names that strategy.
    private static final Operation EITHER = Operation.of(HttpMethod.GET, "/either", List.of(
            Parameter.of("e", ParameterLocation.QUERY, true, defaulted("the default"))
                    .withExamples(List.of(JsonValue.of("a sample")))));

    private static final List<Campaign.Entry> SAMPLES = List.of(
            new Campaign.Entry.Single(new Campaign.Source.Builtin(Campaign.Builtin.EXAMPLE)));

    private static final List<Campaign.Entry> DEFAULTS = List.of(
            new Campaign.Entry.Single(new Campaign.Source.Builtin(Campaign.Builtin.DEFAULT)));

    private static final List<Campaign.Entry> AWKWARD = List.of(
            new Campaign.Entry.Single(new Campaign.Source.OneList(FuzzingList.NAME)));

    @Test
    void the_likeliest_request_carries_every_required_parameter_and_no_optional_one() {
        RandomTestCaseGenerator generator = generatorFor(SEARCH);

        for (int draw = 0; draw < 200; draw++) {
            assertThat(generator.likeliestRequest(SEARCH).orElseThrow().parameterValues())
                    .extracting(ParameterValue::name)
                    .containsExactly("q");
        }
    }

    @Test
    void the_likeliest_request_carries_every_described_body_required_or_not() {
        RandomTestCaseGenerator generator = generatorFor(ADD_PET);
        int ordinaryWithoutABody = 0;

        for (int draw = 0; draw < 200; draw++) {
            assertThat(generator.likeliestRequest(ADD_PET).orElseThrow().body()).isPresent();
            if (generator.generate(ADD_PET).orElseThrow().body().isEmpty()) {
                ordinaryWithoutABody++;
            }
        }
        assertThat(ordinaryWithoutABody)
                .describedAs("the ordinary requests beside it still leave the body out sometimes")
                .isPositive();
    }

    @Test
    void a_get_leaves_out_a_body_it_accepts_and_has_no_likeliest_request_if_it_insists() {
        Operation searchWithABody = Operation.of(HttpMethod.GET, "/pets/search")
                .withRequestBody(RequestBodyModel.json(ObjectSchema.of(Map.of()), false));
        Operation searchThatInsists = Operation.of(HttpMethod.GET, "/pets/query")
                .withRequestBody(RequestBodyModel.json(ObjectSchema.of(Map.of()), true));
        RandomTestCaseGenerator generator = generatorFor(searchWithABody, searchThatInsists);

        for (int draw = 0; draw < 20; draw++) {
            assertThat(generator.likeliestRequest(searchWithABody).orElseThrow().body()).isEmpty();
        }
        assertThat(generator.likeliestRequest(searchThatInsists))
                .describedAs("RESTest cannot send a body with a GET, so the operation is named "
                        + "among those that cannot be tested rather than given a request that "
                        + "could not go out")
                .isEmpty();
        assertThat(generator.untestableOperations()).containsKey(searchThatInsists.id());
    }

    @Test
    void an_example_inside_a_body_is_what_the_body_carries() {
        RandomTestCaseGenerator generator = generatorFor(ADD_PET);

        for (int draw = 0; draw < 50; draw++) {
            assertThat(generator.likeliestRequest(ADD_PET).orElseThrow().body().orElseThrow()
                    .value()).isEqualTo(JsonValue.object(Map.of("name", JsonValue.of("Leo"))));
        }
    }

    @Test
    void the_example_of_the_document_comes_before_a_random_value() {
        Operation listOwners = Operation.of(HttpMethod.GET, "/owners", List.of(
                Parameter.of("lastName", ParameterLocation.QUERY, true, StringSchema.of())
                        .withExamples(List.of(JsonValue.of("Davis")))));
        RandomTestCaseGenerator generator = generatorFor(listOwners);
        Set<JsonValue> ordinary = new HashSet<>();

        for (int draw = 0; draw < 100; draw++) {
            assertThat(valueOf(generator.likeliestRequest(listOwners), "lastName"))
                    .isEqualTo(JsonValue.of("Davis"));
            ordinary.add(valueOf(generator.generate(listOwners), "lastName"));
        }
        assertThat(ordinary)
                .describedAs("an ordinary request, choosing among sources, sends other values too")
                .hasSizeGreaterThan(1);
    }

    @Test
    void a_value_the_api_returned_comes_before_the_example_of_the_document() {
        // The case this ranking is for: a document whose sample identifier was never real, and an
        // API that generated the real one when it started and has just said what it is.
        Operation getCluster = Operation.of(HttpMethod.GET, "/v3/clusters/{cluster_id}",
                        List.of(Parameter.of("cluster_id", ParameterLocation.PATH, true,
                                StringSchema.of()).withExamples(List.of(JsonValue.of("cluster-1")))))
                .withId(OperationId.of("getKafkaCluster"))
                .withResponses(List.of(ResponseModel.json("200",
                        ObjectSchema.of(Map.of("cluster_id", StringSchema.of())))));
        RandomTestCaseGenerator generator = generatorFor(getCluster);
        assertThat(valueOf(generator.likeliestRequest(getCluster), "cluster_id"))
                .describedAs("before the API has said anything, the sample is the best there is")
                .isEqualTo(JsonValue.of("cluster-1"));

        generator.runListeners().get(0).on(new RunEvent.InteractionCompleted(
                Instant.EPOCH, answered("getKafkaCluster", "{\"cluster_id\": \"Xk3p9\"}")));

        ParameterValue sent = generator.likeliestRequest(getCluster).orElseThrow()
                .parameterValue("cluster_id", ParameterLocation.PATH).orElseThrow();
        assertThat(sent.value()).isEqualTo(JsonValue.of("Xk3p9"));
        assertThat(sent.origin()).isInstanceOf(ValueOrigin.Derived.class);
    }

    @Test
    void an_enum_comes_before_anything_else() {
        StringSchema threeStatuses = new StringSchema(SchemaMetadata.none()
                .withEnumeration(List.of(JsonValue.of("available"), JsonValue.of("pending"),
                        JsonValue.of("sold"))),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
        Operation byStatus = Operation.of(HttpMethod.GET, "/pets/findByStatus", List.of(
                Parameter.of("status", ParameterLocation.QUERY, true, threeStatuses)));
        RandomTestCaseGenerator generator = generatorFor(byStatus);

        for (int draw = 0; draw < 50; draw++) {
            assertThat(valueOf(generator.likeliestRequest(byStatus), "status"))
                    .isIn(JsonValue.of("available"), JsonValue.of("pending"), JsonValue.of("sold"));
        }
    }

    @Test
    void a_campaign_without_observed_never_uses_what_the_api_returned() {
        Operation listOwners = Operation.of(HttpMethod.GET, "/owners", List.of(
                Parameter.of("lastName", ParameterLocation.QUERY, true, StringSchema.of())
                        .withExamples(List.of(JsonValue.of("Davis")))));
        Campaign documentOnly = new Campaign(List.of(new Campaign.PlannedStrategy("nominal", 100,
                List.of(new Campaign.Entry.Group(List.of(
                        new Campaign.Share(new Campaign.Source.Builtin(Campaign.Builtin.RANDOM), 90),
                        new Campaign.Share(new Campaign.Source.Builtin(Campaign.Builtin.EXAMPLE),
                                10)))))),
                WhichOperations.everything());
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(model(listOwners), SEED,
                List.of(), documentOnly);

        assertThat(generator.runListeners()).isEmpty();
        assertThat(generator.hasLikeliestStrategy()).isTrue();
        for (int draw = 0; draw < 50; draw++) {
            assertThat(valueOf(generator.likeliestRequest(listOwners), "lastName"))
                    .describedAs("the plan weights invention far above the sample, and one request "
                            + "with one chance still carries the sample")
                    .isEqualTo(JsonValue.of("Davis"));
        }
    }

    @ParameterizedTest(name = "generation.optionalParametersBySize={0}")
    @ValueSource(booleans = {true, false})
    void asking_for_the_likeliest_request_changes_nothing_in_the_requests_that_follow(boolean bySize) {
        Settings settings = Settings.from(Map.of("generation.optionalParametersBySize",
                String.valueOf(bySize)));
        RandomTestCaseGenerator asked = generatorFor(settings, SEARCH, ADD_PET);
        RandomTestCaseGenerator notAsked = generatorFor(settings, SEARCH, ADD_PET);
        List<String> withIt = new ArrayList<>();
        List<String> without = new ArrayList<>();

        for (int draw = 0; draw < 40; draw++) {
            Operation operation = draw % 2 == 0 ? SEARCH : ADD_PET;
            asked.likeliestRequest(operation);
            withIt.add(RunOrderTest.written(asked.generate(operation)));
            without.add(RunOrderTest.written(notAsked.generate(operation)));
        }

        assertThat(withIt).isEqualTo(without);
    }

    @Test
    void the_nominal_strategy_is_asked_even_after_a_mutating_one() {
        assertTheDefaultsAnswer(new Campaign.PlannedStrategy("mutation", 50, SAMPLES, true),
                new Campaign.PlannedStrategy("nominal", 50, DEFAULTS));
    }

    @Test
    void the_nominal_strategy_is_asked_even_after_one_sending_sequences() {
        assertTheDefaultsAnswer(new Campaign.PlannedStrategy("sequences", 50, SAMPLES, false, true),
                new Campaign.PlannedStrategy("nominal", 50, DEFAULTS));
    }

    @Test
    void with_no_nominal_strategy_the_first_that_does_not_push_is_asked() {
        assertTheDefaultsAnswer(new Campaign.PlannedStrategy("fuzzing", 50, AWKWARD),
                new Campaign.PlannedStrategy("mutation", 50, DEFAULTS, true));
    }

    @Test
    void a_campaign_that_only_pushes_has_no_likeliest_request() {
        RandomTestCaseGenerator onlyPushes = new RandomTestCaseGenerator(model(SEARCH), SEED,
                Dictionaries.fuzzing().map(List::of).orElse(List.of()), Plans.onlyPushing());

        assertThat(onlyPushes.hasLikeliestStrategy()).isFalse();
        assertThat(onlyPushes.likeliestRequest(SEARCH)).isEmpty();
    }

    @Test
    void an_untestable_operation_has_no_likeliest_request() {
        Operation upload = Operation.of(HttpMethod.POST, "/pets/photo")
                .withRequestBody(RequestBodyModel.ofShapes(true,
                        Map.of("multipart/form-data", ObjectSchema.of(Map.of()))));
        RandomTestCaseGenerator generator = generatorFor(upload, SEARCH);

        assertThat(generator.untestableOperations()).containsKey(upload.id());
        assertThat(generator.likeliestRequest(upload)).isEmpty();
    }

    // The strategy that asks only the stated defaults is the one that answers: the operation only
    // a sample can fill cannot be attempted, and the likeliest request carries a default.
    private static void assertTheDefaultsAnswer(Campaign.PlannedStrategy... strategies) {
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(
                model(SAMPLED, DEFAULTED, EITHER), SEED,
                Dictionaries.fuzzing().map(List::of).orElse(List.of()),
                new Campaign(List.of(strategies), WhichOperations.everything()));

        assertThat(generator.untestableOperations())
                .describedAs("the operations that cannot be attempted")
                .containsOnlyKeys(SAMPLED.id());
        assertThat(generator.likeliestRequest(EITHER).orElseThrow()
                        .parameterValue("e", ParameterLocation.QUERY).orElseThrow().origin())
                .describedAs("where the value of the likeliest request comes from")
                .isEqualTo(ValueOrigin.declared(ValueOrigin.Declared.Statement.DEFAULT));
    }

    private static JsonValue valueOf(Optional<TestCase> testCase, String name) {
        return testCase.orElseThrow().parameterValues().stream()
                .filter(value -> value.name().equals(name))
                .findFirst()
                .orElseThrow()
                .value();
    }

    private static Interaction answered(String operation, String body) {
        return Interaction.answered(TestCase.of(OperationId.of(operation), List.of()),
                HttpRequestRecord.of(HttpMethod.GET, "https://api.example/v3/clusters/x"),
                new HttpResponseRecord(StatusLine.of(200),
                        List.of(Header.of("Content-Type", "application/json")),
                        Optional.of(Payload.text(body, "application/json"))),
                Instant.EPOCH, Duration.ofMillis(3));
    }

    private static StringSchema sampled(String sample) {
        return new StringSchema(SchemaMetadata.none().withExamples(List.of(JsonValue.of(sample))),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    private static StringSchema defaulted(String value) {
        return new StringSchema(SchemaMetadata.none().withDefault(JsonValue.of(value)),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    private static RandomTestCaseGenerator generatorFor(Operation... operations) {
        return new RandomTestCaseGenerator(model(operations), SEED);
    }

    private static RandomTestCaseGenerator generatorFor(Settings settings,
            Operation... operations) {
        return new RandomTestCaseGenerator(model(operations), SEED,
                Dictionaries.fuzzing().map(List::of).orElse(List.of()), Campaigns.carried(),
                settings);
    }

    private static ApiModel model(Operation... operations) {
        return ApiModel.of("Test API", "1.0", List.of(operations));
    }
}
