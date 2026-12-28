package io.restest.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.restest.core.execution.Intent;
import io.restest.core.execution.InteractionId;
import io.restest.core.execution.Mutation;
import io.restest.core.execution.SequenceStep;
import io.restest.core.execution.TestCase;
import io.restest.core.model.OperationId;
import io.restest.core.model.ParameterLocation;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ReplyTallyTest {

    private final ReplyTally tally = new ReplyTally();

    @Test
    void a_tally_that_noted_nothing_counts_nothing() {
        assertThat(tally.requests()).isZero();
        assertThat(tally.operations()).isZero();
        assertThat(tally.byStatusClass()).isEmpty();
        assertThat(tally.refusals()).isZero();
        assertThat(tally.pushing()).isZero();
        assertThat(tally.changed()).isZero();
        assertThat(tally.stepsByShape()).isEmpty();
        assertThat(tally.sequencesBegun()).isZero();
        assertThat(tally.sequencesNotBegun()).isZero();
    }

    @Test
    void each_request_and_each_operation_is_counted_once() {
        tally.note(Runs.attempt("listPets", "/pets", 200));
        tally.note(Runs.attempt("listPets", "/pets", 500));
        tally.note(Runs.neverAnswering(TestCase.of(OperationId.of("getPet"), List.of())));

        assertThat(tally.requests()).isEqualTo(3);
        assertThat(tally.operations()).isEqualTo(2);
    }

    @Test
    void replies_are_counted_by_status_class_with_no_reply_last() {
        tally.note(Runs.neverAnswering(TestCase.of(OperationId.of("getPet"), List.of())));
        tally.note(Runs.attempt("listPets", "/pets", 503));
        tally.note(Runs.attempt("listPets", "/pets", 404));
        tally.note(Runs.attempt("listPets", "/pets", 200));
        tally.note(Runs.attempt("listPets", "/pets", 400));

        assertThat(tally.byStatusClass()).containsExactly(Map.entry("2xx", 1L), Map.entry("4xx", 2L),
                Map.entry("5xx", 1L), Map.entry(StatusClass.NO_REPLY, 1L));
        assertThat(tally.refusals()).isEqualTo(2);
    }

    @Test
    void what_is_read_back_is_read_only() {
        tally.note(Runs.attempt("listPets", "/pets", 200));

        assertThatThrownBy(() -> tally.byStatusClass().clear())
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> tally.stepsByShape().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void pushing_and_changed_requests_are_counted_apart() {
        tally.note(Runs.answering(TestCase.of(OperationId.of("listPets"), List.of()), 200));
        tally.note(Runs.answering(TestCase.of(OperationId.of("listPets"), List.of(),
                Optional.empty(), Intent.PUSHING), 400));
        tally.note(Runs.answering(TestCase.changed(OperationId.of("listPets"), List.of(),
                Optional.empty(), Intent.REFUSAL_EXPECTED, change()), 400));
        tally.note(Runs.answering(TestCase.changed(OperationId.of("listPets"), List.of(),
                Optional.empty(), Intent.UNKNOWN, change()), 200));

        assertThat(tally.pushing()).isEqualTo(1);
        assertThat(tally.changed()).isEqualTo(2);
    }

    @Test
    void an_accepted_creation_begins_a_sequence_and_every_later_step_counts() {
        tally.note(Runs.answering(step(SequenceStep.first("readAfterDelete", "create a thing")),
                201));
        tally.note(Runs.answering(step(later("readAfterDelete", 2)), 204));
        tally.note(Runs.answering(step(later("readAfterDelete", 3)), 404));
        tally.note(Runs.neverAnswering(step(later("readAfterDelete", 3))));
        tally.note(Runs.answering(step(SequenceStep.first("createTwice", "create a thing")), 200));

        assertThat(tally.stepsByShape()).containsExactly(Map.entry("readAfterDelete", 4L),
                Map.entry("createTwice", 1L));
        assertThat(tally.sequencesBegun()).isEqualTo(2);
        assertThat(tally.sequencesNotBegun()).isZero();
    }

    @Test
    void a_creation_not_accepted_begins_nothing() {
        tally.note(Runs.answering(step(SequenceStep.first("deleteTwice", "create a thing")), 400));
        tally.note(Runs.neverAnswering(step(SequenceStep.first("deleteTwice", "create a thing"))));

        assertThat(tally.stepsByShape()).isEmpty();
        assertThat(tally.sequencesBegun()).isZero();
        assertThat(tally.sequencesNotBegun()).isEqualTo(2);
        assertThat(tally.requests())
                .describedAs("still requests, counted with every other")
                .isEqualTo(2);
    }

    private static Mutation change() {
        return new Mutation(InteractionId.of("accepted"), "dropRequired", ParameterLocation.QUERY,
                "limit", "left out 'limit'");
    }

    private static SequenceStep later(String series, int step) {
        return new SequenceStep(series, step, List.of(InteractionId.of("creation")),
                "step " + step);
    }

    private static TestCase step(SequenceStep step) {
        return TestCase.stepOf(OperationId.of("addPet"), List.of(), Optional.empty(),
                Intent.UNKNOWN, step);
    }
}
