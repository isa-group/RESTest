package io.restest.gen;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.event.RunEvent;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.HttpResponseRecord;
import io.restest.core.execution.Intent;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.InteractionId;
import io.restest.core.execution.Mutation;
import io.restest.core.execution.TestCase;
import io.restest.core.model.ApiModel;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.ParameterLocation;
import io.restest.core.settings.MutationSettings;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

class AcceptedRequestsTest {

    private static final OperationId LIST_PETS = OperationId.of("listPets");
    private static final OperationId DELETE_PET = OperationId.of("deletePet");
    private static final ApiModel API = ApiModel.of("Pets", "1.0", List.of(
            Operation.of(HttpMethod.GET, "/pets").withId(LIST_PETS),
            Operation.of(HttpMethod.DELETE, "/pets").withId(DELETE_PET)));

    @Test
    void an_accepted_request_is_kept_under_its_operation_with_its_interaction() {
        AcceptedRequests memory = new AcceptedRequests(API, MutationSettings.defaults());
        Interaction accepted = answered(TestCase.of(LIST_PETS, List.of()), 200);

        memory.on(new RunEvent.InteractionCompleted(Instant.EPOCH, accepted));

        assertThat(memory.of(LIST_PETS)).containsExactly(
                new AcceptedRequests.Accepted(accepted.testCase(), accepted.id()));
        assertThat(memory.oneOf(LIST_PETS, new SplittableRandom(1)))
                .map(AcceptedRequests.Accepted::from).contains(accepted.id());
    }

    @Test
    void a_refusal_a_failure_and_no_response_are_not_kept() {
        AcceptedRequests memory = new AcceptedRequests(API, MutationSettings.defaults());

        for (int status : List.of(199, 300, 400, 404, 500)) {
            memory.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                    answered(TestCase.of(LIST_PETS, List.of()), status)));
        }
        memory.on(new RunEvent.InteractionCompleted(Instant.EPOCH, Interaction.transportFailure(
                TestCase.of(LIST_PETS, List.of()), request(), "refused", Instant.EPOCH,
                Duration.ZERO)));

        assertThat(memory.of(LIST_PETS)).isEmpty();
        assertThat(memory.oneOf(LIST_PETS, new SplittableRandom(1))).isEmpty();
    }

    @Test
    void a_mutation_or_a_request_pushing_at_the_api_is_not_kept() {
        AcceptedRequests memory = new AcceptedRequests(API, MutationSettings.defaults());
        TestCase changed = TestCase.changed(LIST_PETS, List.of(), Optional.empty(),
                Intent.REFUSAL_EXPECTED, new Mutation(InteractionId.generate(), "dropRequired",
                        ParameterLocation.QUERY, "limit", "left out 'limit'"));
        TestCase pushing = TestCase.of(LIST_PETS, List.of(), Optional.empty(), Intent.PUSHING);

        memory.on(new RunEvent.InteractionCompleted(Instant.EPOCH, answered(changed, 200)));
        memory.on(new RunEvent.InteractionCompleted(Instant.EPOCH, answered(pushing, 200)));

        assertThat(memory.of(LIST_PETS))
                .describedAs("changing a change would be two changes, and a request made of "
                        + "awkward values throughout is not one anybody believes in")
                .isEmpty();
    }

    @Test
    void a_step_of_a_sequence_is_not_kept() {
        AcceptedRequests memory = new AcceptedRequests(API, MutationSettings.defaults());
        TestCase step = TestCase.stepOf(LIST_PETS, List.of(), Optional.empty(), Intent.UNKNOWN,
                io.restest.core.execution.SequenceStep.first("createTwice", "create a thing"));

        memory.on(new RunEvent.InteractionCompleted(Instant.EPOCH, answered(step, 200)));

        assertThat(memory.of(LIST_PETS)).isEmpty();
    }

    @Test
    void a_deletion_is_not_kept() {
        AcceptedRequests memory = new AcceptedRequests(API, MutationSettings.defaults());

        memory.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                answered(TestCase.of(DELETE_PET, List.of()), 204)));

        assertThat(memory.of(DELETE_PET)).isEmpty();
    }

    @Test
    void only_the_most_recent_are_kept_the_oldest_dropped_first() {
        MutationSettings three = new MutationSettings(true, true, true, true, true, true, true,
                true, true, true, true, true, true, true, true, true, 3, 10, 10);
        AcceptedRequests memory = new AcceptedRequests(API, three);
        List<Interaction> sent = List.of(answered(TestCase.of(LIST_PETS, List.of()), 200),
                answered(TestCase.of(LIST_PETS, List.of()), 200),
                answered(TestCase.of(LIST_PETS, List.of()), 201),
                answered(TestCase.of(LIST_PETS, List.of()), 200));

        sent.forEach(each -> memory.on(new RunEvent.InteractionCompleted(Instant.EPOCH, each)));

        assertThat(memory.of(LIST_PETS)).extracting(AcceptedRequests.Accepted::from)
                .containsExactly(sent.get(1).id(), sent.get(2).id(), sent.get(3).id());
    }

    @Test
    void any_event_but_a_finished_interaction_is_ignored() {
        AcceptedRequests memory = new AcceptedRequests(API, MutationSettings.defaults());

        memory.on(new RunEvent.TestCasePlanned(Instant.EPOCH, TestCase.of(LIST_PETS, List.of())));

        assertThat(memory.of(LIST_PETS)).isEmpty();
    }

    private static Interaction answered(TestCase testCase, int status) {
        return Interaction.answered(testCase, request(), HttpResponseRecord.of(status),
                Instant.EPOCH, Duration.ofMillis(1));
    }

    private static HttpRequestRecord request() {
        return HttpRequestRecord.of(HttpMethod.GET, "https://api.example/pets");
    }
}
