package io.restest.core.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.restest.core.json.JsonValue;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.OperationId;
import io.restest.core.model.ParameterLocation;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class TestCaseTest {

    private static final OperationId GET_PET = OperationId.synthesised(HttpMethod.GET,
            "/pets/{petId}");

    @Test
    void a_test_case_finds_each_parameter_value_by_name_and_location() {
        ParameterValue petId = ParameterValue.of("petId", ParameterLocation.PATH,
                JsonValue.of(42L), ValueOrigin.DECLARED);

        TestCase testCase = TestCase.of(GET_PET, List.of(petId));

        assertThat(testCase.operation()).isEqualTo(GET_PET);
        assertThat(testCase.parameterValue("petId", ParameterLocation.PATH)).contains(petId);
        assertThat(testCase.parameterValue("petId", ParameterLocation.QUERY)).isEmpty();
        assertThat(testCase.parameterValue("other", ParameterLocation.PATH)).isEmpty();
        assertThat(testCase.body()).isEmpty();
    }

    @Test
    void a_test_case_can_carry_a_body() {
        BodyValue body = new BodyValue("application/json", JsonValue.of("payload"),
                new ValueOrigin.Generated("random"));

        TestCase testCase = TestCase.of(GET_PET, List.of(), body);

        assertThat(testCase.body()).contains(body);
    }

    @Test
    void each_test_case_gets_its_own_identifier() {
        TestCase first = TestCase.of(GET_PET, List.of());
        TestCase second = TestCase.of(GET_PET, List.of());

        assertThat(first.id()).isNotEqualTo(second.id());
    }

    @Test
    void a_parameter_given_two_values_in_one_location_is_refused() {
        List<ParameterValue> twice = List.of(
                ParameterValue.of("limit", ParameterLocation.QUERY, JsonValue.of(1L),
                        ValueOrigin.DECLARED),
                ParameterValue.of("limit", ParameterLocation.QUERY, JsonValue.of(2L),
                        new ValueOrigin.Generated("random")));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> TestCase.of(GET_PET, twice))
                .withMessageContaining("limit")
                .withMessageContaining("QUERY");
    }

    @Test
    void a_name_can_repeat_across_locations() {
        List<ParameterValue> values = List.of(
                ParameterValue.of("id", ParameterLocation.PATH, JsonValue.of(1L),
                        ValueOrigin.DECLARED),
                ParameterValue.of("id", ParameterLocation.QUERY, JsonValue.of(2L),
                        ValueOrigin.DECLARED));

        TestCase testCase = TestCase.of(GET_PET, values);

        assertThat(testCase.parameterValue("id", ParameterLocation.PATH).orElseThrow().value())
                .isEqualTo(JsonValue.of(1L));
        assertThat(testCase.parameterValue("id", ParameterLocation.QUERY).orElseThrow().value())
                .isEqualTo(JsonValue.of(2L));
    }

    @Test
    void a_derived_parameter_value_names_the_interaction_it_was_read_from() {
        InteractionId createdPet = InteractionId.generate();
        ParameterValue petId = ParameterValue.of("petId", ParameterLocation.PATH,
                JsonValue.of(7L), new ValueOrigin.Derived(createdPet,
                        "response body field 'id'"));

        TestCase deletePet = TestCase.of(
                OperationId.synthesised(HttpMethod.DELETE, "/pets/{petId}"), List.of(petId));

        ValueOrigin origin = deletePet.parameterValue("petId", ParameterLocation.PATH)
                .orElseThrow().origin();
        assertThat(origin).isInstanceOf(ValueOrigin.Derived.class);
        assertThat(((ValueOrigin.Derived) origin).from()).isEqualTo(createdPet);
    }

    @Test
    void parameter_values_are_copied_and_unmodifiable() {
        List<ParameterValue> values = new ArrayList<>(List.of(
                ParameterValue.of("limit", ParameterLocation.QUERY, JsonValue.of(1L),
                        ValueOrigin.DECLARED)));

        TestCase testCase = TestCase.of(GET_PET, values);
        values.clear();

        assertThat(testCase.parameterValues()).hasSize(1);
        assertThatExceptionOfType(UnsupportedOperationException.class)
                .isThrownBy(() -> testCase.parameterValues().clear());
    }

    @Test
    void a_test_case_has_intent_unknown_and_no_mutation_unless_given() {
        TestCase testCase = TestCase.of(GET_PET, List.of());

        assertThat(testCase.intent()).isEqualTo(Intent.UNKNOWN);
        assertThat(testCase.mutation()).isEmpty();
        assertThat(TestCase.of(GET_PET, List.of(), Optional.empty(), Intent.PUSHING).intent())
                .isEqualTo(Intent.PUSHING);
    }

    @Test
    void a_changed_test_case_keeps_its_mutation_and_intent() {
        Mutation change = new Mutation(InteractionId.generate(), "outsideABound",
                ParameterLocation.PATH, "petId", "sent -1, one below the smallest allowed");

        TestCase changed = TestCase.changed(GET_PET, List.of(ParameterValue.of("petId",
                ParameterLocation.PATH, JsonValue.of(-1L), new ValueOrigin.Generated(
                        "outsideABound"))), Optional.empty(), Intent.REFUSAL_EXPECTED, change);

        assertThat(changed.intent()).isEqualTo(Intent.REFUSAL_EXPECTED);
        assertThat(changed.mutation()).contains(change);
        assertThat(TestCase.changed(GET_PET, List.of(), Optional.empty(), Intent.UNKNOWN, change)
                .intent())
                .describedAs("a change may still be recorded as expecting nothing in particular")
                .isEqualTo(Intent.UNKNOWN);
    }

    @Test
    void refusal_expected_with_neither_mutation_nor_sequence_is_refused() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> TestCase.of(GET_PET, List.of(), Optional.empty(),
                        Intent.REFUSAL_EXPECTED))
                .withMessageContaining("says what it broke");
    }

    @Test
    void a_first_step_cannot_expect_a_refusal() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> TestCase.stepOf(GET_PET, List.of(), Optional.empty(),
                        Intent.REFUSAL_EXPECTED, SequenceStep.first("readAfterDelete",
                                "create a pet to read after deleting it")))
                .withMessageContaining("names neither");
    }

    @Test
    void a_changed_test_case_with_intent_acceptable_or_pushing_is_refused() {
        Mutation change = new Mutation(InteractionId.generate(), "dropRequired",
                ParameterLocation.QUERY, "limit", "left out 'limit'");

        for (Intent claimed : List.of(Intent.ACCEPTABLE, Intent.PUSHING)) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> TestCase.changed(GET_PET, List.of(), Optional.empty(),
                            claimed, change))
                    .withMessageContaining(claimed.name());
        }
    }

    @Test
    void step_of_keeps_the_sequence_step_and_may_expect_a_refusal() {
        InteractionId creation = InteractionId.generate();
        InteractionId deletion = InteractionId.generate();
        SequenceStep afterTheDeletion = new SequenceStep("readAfterDelete", 4,
                List.of(creation, deletion), "read the pet the API said it deleted");

        TestCase read = TestCase.stepOf(GET_PET, List.of(ParameterValue.of("petId",
                ParameterLocation.PATH, JsonValue.of(12L), new ValueOrigin.Derived(creation,
                        "the 'id' of what POST /pets created, earlier in this series"))),
                Optional.empty(), Intent.REFUSAL_EXPECTED, afterTheDeletion);

        assertThat(read.sequence()).contains(afterTheDeletion);
        assertThat(read.mutation()).isEmpty();
        assertThat(read.intent())
                .describedAs("the deletion the step follows is the reason a refusal is expected")
                .isEqualTo(Intent.REFUSAL_EXPECTED);
        assertThat(TestCase.of(GET_PET, List.of()).sequence())
                .describedAs("a request built on its own stands alone")
                .isEmpty();
    }

    @Test
    void a_step_with_intent_acceptable_or_pushing_is_refused() {
        SequenceStep first = SequenceStep.first("createTwice", "create a pet");

        for (Intent claimed : List.of(Intent.ACCEPTABLE, Intent.PUSHING)) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> TestCase.stepOf(GET_PET, List.of(), Optional.empty(),
                            claimed, first))
                    .withMessageContaining(claimed.name());
        }
    }

    @Test
    void a_test_case_with_both_a_mutation_and_a_sequence_is_refused() {
        Mutation change = new Mutation(InteractionId.generate(), "dropRequired",
                ParameterLocation.QUERY, "limit", "left out 'limit'");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new TestCase(TestCaseId.generate(), GET_PET, List.of(),
                        Optional.empty(), Intent.REFUSAL_EXPECTED, Optional.of(change),
                        Optional.of(SequenceStep.first("createTwice", "create a pet"))))
                .withMessageContaining("not both");
    }

    @Test
    void a_mutation_with_a_blank_operator_path_or_description_is_refused() {
        InteractionId accepted = InteractionId.generate();

        assertThatIllegalArgumentException().isThrownBy(() -> new Mutation(accepted, " ",
                ParameterLocation.QUERY, "limit", "left out 'limit'"));
        assertThatIllegalArgumentException().isThrownBy(() -> new Mutation(accepted,
                "dropRequired", ParameterLocation.QUERY, "", "left out 'limit'"));
        assertThatIllegalArgumentException().isThrownBy(() -> new Mutation(accepted,
                "dropRequired", ParameterLocation.QUERY, "limit", " "));
    }
}
