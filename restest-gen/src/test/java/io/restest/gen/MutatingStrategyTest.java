package io.restest.gen;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.event.RunEvent;
import io.restest.core.event.RunListener;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.HttpResponseRecord;
import io.restest.core.execution.Intent;
import io.restest.core.execution.Interaction;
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
import io.restest.core.schema.StringSchema;
import io.restest.core.settings.SequenceSettings;
import io.restest.core.settings.Settings;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class MutatingStrategyTest {

    private static final long SEED = 20260927L;

    private static final Operation LIST_PETS = Operation.of(HttpMethod.GET, "/pets", List.of(
                    Parameter.of("status", ParameterLocation.QUERY, true, StringSchema.of()),
                    Parameter.of("limit", ParameterLocation.QUERY, false,
                            NumberSchema.of(NumberKind.INTEGER))))
            .withId(OperationId.of("listPets"));

    private static final Operation ADD_PET = Operation.of(HttpMethod.POST, "/pets")
            .withRequestBody(RequestBodyModel.json(ObjectSchema.of(Map.of("name",
                    StringSchema.of(), "tag", StringSchema.of()), Set.of("name")), true))
            .withId(OperationId.of("addPet"));

    private static final ApiModel API = ApiModel.of("Pets", "1.0", List.of(LIST_PETS, ADD_PET));

    private static final Campaign ONLY_CHANGES = new Campaign(List.of(new Campaign.PlannedStrategy(
            "mutation", 100, List.of(new Campaign.Entry.Single(
                    new Campaign.Source.Builtin(Campaign.Builtin.RANDOM))), true)),
            WhichOperations.everything());

    @Test
    void with_nothing_accepted_requests_are_built_from_the_sources_of_the_strategy() {
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(API, SEED, List.of(),
                ONLY_CHANGES, Settings.defaults());

        for (int draw = 0; draw < 50; draw++) {
            TestCase built = generator.generate(LIST_PETS).orElseThrow();
            assertThat(built.mutation()).isEmpty();
            assertThat(built.intent()).isEqualTo(Intent.UNKNOWN);
        }
        assertThat(generator.runListeners())
                .describedAs("the memory of accepted requests is listening")
                .hasSize(1).first().isInstanceOf(AcceptedRequests.class);
    }

    @Test
    void once_a_request_is_accepted_the_next_ones_change_one_thing_in_it_and_say_so() {
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(API, SEED, List.of(),
                ONLY_CHANGES, Settings.defaults());
        Interaction accepted = accepted(generator.generate(LIST_PETS).orElseThrow());
        tell(generator, accepted);

        for (int draw = 0; draw < 50; draw++) {
            TestCase changed = generator.generate(LIST_PETS).orElseThrow();
            assertThat(changed.mutation()).isPresent();
            assertThat(changed.mutation().orElseThrow().of()).isEqualTo(accepted.id());
            assertThat(changed.intent()).isEqualTo(Intent.REFUSAL_EXPECTED);
        }
        assertThat(generator.generate(ADD_PET).orElseThrow().mutation())
                .describedAs("an operation the API has accepted nothing for is built the "
                        + "ordinary way")
                .isEmpty();
    }

    @Test
    void with_every_mutation_off_nothing_listens_for_accepted_requests_and_nothing_is_changed() {
        Settings off = Settings.defaults().withMutation(
                Settings.defaults().mutation().withNothingChanged());
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(API, SEED, List.of(),
                ONLY_CHANGES, off);

        assertThat(generator.runListeners()).isEmpty();
        for (int draw = 0; draw < 50; draw++) {
            assertThat(generator.generate(LIST_PETS).orElseThrow().mutation()).isEmpty();
        }
    }

    @Test
    void every_kind_switched_off_is_the_same_as_every_mutation_off() {
        Map<String, String> everyKindOff = new java.util.HashMap<>();
        for (Mutations.Operator operator : Mutations.Operator.values()) {
            everyKindOff.put("mutation." + operator.written(), "false");
        }
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(API, SEED, List.of(),
                ONLY_CHANGES, Settings.from(everyKindOff));

        assertThat(generator.runListeners())
                .describedAs("nothing is listening, so nothing is drawn for a change that cannot "
                        + "be made, and the seed repeats the run")
                .isEmpty();
    }

    @Test
    void with_its_switches_off_the_shipped_campaign_sends_what_it_sent_before_mutations() throws IOException {
        Campaign shipped = Campaigns.shipped();
        // The plan before there was a strategy that changes accepted requests: nominal with every
        // share that is not pushing, and fuzzing. The series a creation may start are switched
        // off throughout, so that what is compared is the changes and nothing else.
        Campaign before = Plans.pushing(strategy(shipped, "fuzzing").share());
        Settings noSequences = Settings.defaults().withSequences(SequenceSettings.noneSent());
        Settings off = noSequences.withMutation(noSequences.mutation().withNothingChanged());
        List<Dictionary> fuzzing = Dictionaries.fuzzing().map(List::of).orElse(List.of());

        assertThat(drawn(new RandomTestCaseGenerator(API, SEED, fuzzing, shipped, off)))
                .isEqualTo(drawn(new RandomTestCaseGenerator(API, SEED, fuzzing, before,
                        noSequences)));
        assertThat(drawn(new RandomTestCaseGenerator(API, SEED, fuzzing, shipped, noSequences)))
                .describedAs("and so does it with them on, for as long as the API has accepted "
                        + "nothing, since there is nothing to change and nothing is drawn")
                .isEqualTo(drawn(new RandomTestCaseGenerator(API, SEED, fuzzing, before,
                        noSequences)));
    }

    private static Campaign.PlannedStrategy strategy(Campaign plan, String name) {
        return plan.strategies().stream().filter(way -> way.name().equals(name)).findFirst()
                .orElseThrow();
    }

    @Test
    void a_request_pushing_at_the_api_has_the_intent_pushing_and_a_nominal_one_unknown() throws IOException {
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(API, SEED,
                Dictionaries.fuzzing().map(List::of).orElse(List.of()), Campaigns.shipped(),
                Settings.defaults());
        List<Intent> intents = new ArrayList<>();

        for (int draw = 0; draw < 200; draw++) {
            generator.generate().ifPresent(built -> intents.add(built.intent()));
        }

        assertThat(intents).containsOnly(Intent.UNKNOWN, Intent.PUSHING)
                .contains(Intent.UNKNOWN, Intent.PUSHING);
    }

    @Test
    void a_fuzzing_request_with_no_awkward_value_does_not_claim_to_push() throws IOException {
        Operation ping = Operation.of(HttpMethod.GET, "/ping").withId(OperationId.of("ping"));
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(
                ApiModel.of("Ping", "1.0", List.of(ping)), SEED,
                Dictionaries.fuzzing().map(List::of).orElse(List.of()), Campaigns.shipped(),
                Settings.defaults());

        for (int draw = 0; draw < 100; draw++) {
            assertThat(generator.generate(ping).orElseThrow().intent())
                    .describedAs("an operation with nothing to fill in gets the same request "
                            + "whichever way it is built")
                    .isEqualTo(Intent.UNKNOWN);
        }
    }

    @Test
    void a_campaign_listing_its_mutating_strategy_first_still_opens_with_the_likeliest_request() {
        Campaign changesFirst = new Campaign(List.of(
                new Campaign.PlannedStrategy("mutation", 50, List.of(new Campaign.Entry.Single(
                        new Campaign.Source.Builtin(Campaign.Builtin.RANDOM))), true),
                new Campaign.PlannedStrategy("nominal", 50, List.of(new Campaign.Entry.Single(
                        new Campaign.Source.Builtin(Campaign.Builtin.RANDOM))))),
                WhichOperations.everything());
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(API, SEED, List.of(),
                changesFirst, Settings.defaults());

        assertThat(generator.hasLikeliestStrategy()).isTrue();
        assertThat(generator.likeliestRequest(LIST_PETS).orElseThrow().mutation()).isEmpty();
        assertThat(generator.testableOperations()).containsExactly(LIST_PETS, ADD_PET);
    }

    private static List<Object> drawn(RandomTestCaseGenerator generator) {
        List<Object> carried = new ArrayList<>();
        for (int draw = 0; draw < 200; draw++) {
            generator.generate().ifPresent(built -> {
                carried.add(built.operation());
                carried.add(built.parameterValues());
                carried.add(built.body());
            });
        }
        return carried;
    }

    private static Interaction accepted(TestCase testCase) {
        return Interaction.answered(testCase,
                HttpRequestRecord.of(HttpMethod.GET, "https://api.example/pets"),
                HttpResponseRecord.of(200), Instant.EPOCH, Duration.ofMillis(1));
    }

    private static void tell(RandomTestCaseGenerator generator, Interaction interaction) {
        for (RunListener listener : generator.runListeners()) {
            listener.on(new RunEvent.InteractionCompleted(Instant.EPOCH, interaction));
        }
    }
}
