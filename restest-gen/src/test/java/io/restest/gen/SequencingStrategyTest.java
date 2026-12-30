package io.restest.gen;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.execution.SequenceStep;
import io.restest.core.execution.TestCase;
import io.restest.core.model.ApiModel;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.Parameter;
import io.restest.core.model.ParameterLocation;
import io.restest.core.model.RequestBodyModel;
import io.restest.core.schema.NumberKind;
import io.restest.core.schema.NumberSchema;
import io.restest.core.schema.ObjectSchema;
import io.restest.core.schema.SchemaMetadata;
import io.restest.core.schema.StringSchema;
import io.restest.core.settings.SequenceSettings;
import io.restest.core.settings.Settings;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SequencingStrategyTest {

    private static final long SEED = 20261004L;

    private static final Operation ADD_THING = Operation.of(HttpMethod.POST, "/things")
            .withRequestBody(RequestBodyModel.json(ObjectSchema.of(Map.of("name",
                    new StringSchema(SchemaMetadata.none(), Optional.empty(), Optional.empty(),
                            Optional.of("^[a-z]{3,8}$"), Optional.empty())), Set.of("name")), true))
            .withId(OperationId.of("addThing"));

    private static final Operation LIST_THINGS = Operation.of(HttpMethod.GET, "/things")
            .withId(OperationId.of("listThings"));

    private static final Operation GET_THING = Operation.of(HttpMethod.GET, "/things/{thingId}",
                    List.of(Parameter.of("thingId", ParameterLocation.PATH, true,
                            NumberSchema.of(NumberKind.INTEGER))))
            .withId(OperationId.of("getThing"));

    private static final Operation DELETE_THING = Operation.of(HttpMethod.DELETE,
                    "/things/{thingId}", List.of(Parameter.of("thingId", ParameterLocation.PATH,
                            true, NumberSchema.of(NumberKind.INTEGER))))
            .withId(OperationId.of("deleteThing"));

    private static final ApiModel API = ApiModel.of("Things", "1.0",
            List.of(ADD_THING, LIST_THINGS, GET_THING, DELETE_THING));

    @Test
    void with_every_shape_off_the_shipped_campaign_sends_what_it_sent_before_sequences() throws IOException {
        Campaign shipped = Campaigns.shipped();
        Settings off = Settings.defaults().withSequences(SequenceSettings.noneSent());
        List<Dictionary> fuzzing = Dictionaries.fuzzing().map(List::of).orElse(List.of());

        assertThat(drawn(new RandomTestCaseGenerator(API, SEED, fuzzing, shipped, off)))
                .isEqualTo(drawn(new RandomTestCaseGenerator(API, SEED, fuzzing, before(shipped),
                        Settings.defaults())));
    }

    @Test
    void a_creation_with_nothing_optional_starts_its_sequence_from_the_nominal_request() throws IOException {
        Campaign shipped = Campaigns.shipped();
        List<Dictionary> fuzzing = Dictionaries.fuzzing().map(List::of).orElse(List.of());
        RandomTestCaseGenerator withSequences = new RandomTestCaseGenerator(API, SEED, fuzzing,
                shipped, Settings.defaults());

        List<TestCase> sent = sent(withSequences);

        assertThat(drawn(sent)).isEqualTo(drawn(new RandomTestCaseGenerator(API, SEED, fuzzing,
                before(shipped), Settings.defaults())));
        assertThat(sent).filteredOn(request -> request.sequence().isPresent())
                .describedAs("some of the turns, and only creations among them, start a series")
                .isNotEmpty()
                .allSatisfy(request -> {
                    assertThat(request.operation()).isEqualTo(ADD_THING.id());
                    assertThat(request.sequence().get().step()).isEqualTo(1);
                });
    }

    @Test
    void a_creation_drawn_for_the_strategy_is_the_first_step_of_a_sequence() {
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(API, SEED, List.of(),
                onlySequencesOfRandomValues(), Settings.defaults());

        SequenceStep first = generator.generate(ADD_THING).orElseThrow().sequence().orElseThrow();
        assertThat(first.step()).isEqualTo(1);
        assertThat(first.shape())
                .describedAs("the series that can be asked of a thing that can be read and "
                        + "deleted, with nothing under it and no replacement")
                .isIn("readAfterDelete", "deleteTwice", "safeGet", "createTwice");
        for (Operation other : List.of(LIST_THINGS, GET_THING, DELETE_THING)) {
            assertThat(generator.generate(other).orElseThrow().sequence())
                    .describedAs("%s creates nothing, so it is built the ordinary way", other.id())
                    .isEmpty();
        }
    }

    @Test
    void the_shape_a_creation_starts_is_drawn_among_those_it_can_start() {
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(API, SEED, List.of(),
                onlySequencesOfRandomValues(), Settings.defaults());
        List<String> shapes = new ArrayList<>();

        for (int draw = 0; draw < 200; draw++) {
            generator.generate(ADD_THING).flatMap(TestCase::sequence)
                    .ifPresent(step -> shapes.add(step.shape()));
        }

        assertThat(shapes).containsOnly("readAfterDelete", "deleteTwice", "safeGet",
                "createTwice").contains("readAfterDelete", "deleteTwice", "safeGet",
                "createTwice");
    }

    @Test
    void a_campaign_listing_its_sequences_first_still_opens_with_the_likeliest_request() {
        Campaign sequencesFirst = new Campaign(List.of(
                new Campaign.PlannedStrategy("sequences", 50, List.of(new Campaign.Entry.Single(
                        new Campaign.Source.Builtin(Campaign.Builtin.RANDOM))), false, true),
                new Campaign.PlannedStrategy("nominal", 50, List.of(new Campaign.Entry.Single(
                        new Campaign.Source.Builtin(Campaign.Builtin.RANDOM))))),
                WhichOperations.everything());
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(API, SEED, List.of(),
                sequencesFirst, Settings.defaults());

        assertThat(generator.hasLikeliestStrategy()).isTrue();
        assertThat(generator.likeliestRequest(ADD_THING).orElseThrow().sequence()).isEmpty();
        assertThat(generator.dependsOnResponses())
                .describedAs("a series builds its later steps from its earlier answers, so the "
                        + "seed alone does not repeat a run that sends one")
                .isTrue();
    }

    @Test
    void a_campaign_sending_no_sequences_has_none_and_says_the_seed_repeats_it() {
        Campaign plain = new Campaign(List.of(new Campaign.PlannedStrategy("nominal", 100,
                List.of(new Campaign.Entry.Single(new Campaign.Source.Builtin(
                        Campaign.Builtin.RANDOM))))), WhichOperations.everything());
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(API, SEED, List.of(),
                plain, Settings.defaults());

        assertThat(generator.sequences()).isEmpty();
        assertThat(generator.dependsOnResponses()).isFalse();
    }

    @Test
    void an_api_with_no_creation_has_no_sequences_and_says_the_seed_repeats_it() {
        ApiModel readsOnly = ApiModel.of("Things", "1.0", List.of(LIST_THINGS, GET_THING));
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(readsOnly, SEED,
                List.of(), onlySequencesOfRandomValues(), Settings.defaults());

        assertThat(generator.sequences()).isEmpty();
        assertThat(generator.dependsOnResponses())
                .describedAs("no creation, so no series, so nothing built from an answer")
                .isFalse();
    }

    private static Campaign before(Campaign shipped) {
        List<Campaign.PlannedStrategy> ways = new ArrayList<>();
        int returned = shipped.strategies().stream()
                .filter(Campaign.PlannedStrategy::sendsSequences)
                .mapToInt(Campaign.PlannedStrategy::share).sum();
        for (Campaign.PlannedStrategy way : shipped.strategies()) {
            if (way.sendsSequences()) {
                continue;
            }
            ways.add(way.name().equals("nominal")
                    ? new Campaign.PlannedStrategy(way.name(), way.share() + returned,
                            way.sources(), way.mutatesAccepted())
                    : way);
        }
        return new Campaign(ways, shipped.operations());
    }

    private static Campaign onlySequencesOfRandomValues() {
        return new Campaign(List.of(new Campaign.PlannedStrategy("sequences", 100, List.of(
                new Campaign.Entry.Single(new Campaign.Source.Builtin(Campaign.Builtin.RANDOM))),
                false, true)), WhichOperations.everything());
    }

    private static List<TestCase> sent(RandomTestCaseGenerator generator) {
        List<TestCase> sent = new ArrayList<>();
        List<Operation> operations = generator.testableOperations();
        for (int turn = 0; turn < 300; turn++) {
            generator.generate(operations.get(turn % operations.size())).ifPresent(sent::add);
        }
        return sent;
    }

    private static List<Object> drawn(RandomTestCaseGenerator generator) {
        return drawn(sent(generator));
    }

    private static List<Object> drawn(List<TestCase> sent) {
        List<Object> carried = new ArrayList<>();
        for (TestCase request : sent) {
            carried.add(request.operation());
            carried.add(request.parameterValues());
            carried.add(request.body());
        }
        return carried;
    }
}
