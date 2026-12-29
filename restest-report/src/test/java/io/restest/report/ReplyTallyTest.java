package io.restest.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.restest.core.execution.InteractionId;
import io.restest.core.execution.SequenceStep;
import java.util.List;
import org.junit.jupiter.api.Test;

class ReplyTallyTest {

    private final ReplyTally tally = new ReplyTally();

    @Test
    void what_is_read_back_is_read_only() {
        tally.note(Runs.attempt("listPets", "/pets", 200));

        assertThatThrownBy(() -> tally.byStatusClass().clear())
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> tally.stepsByShape().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void a_creation_not_accepted_begins_nothing() {
        tally.note(Runs.answering(Runs.stepOf("addPet", SequenceStep.first("deleteTwice", "create a thing")), 400));
        tally.note(Runs.neverAnswering(Runs.stepOf("addPet", SequenceStep.first("deleteTwice", "create a thing"))));

        assertThat(tally.stepsByShape()).isEmpty();
        assertThat(tally.sequencesBegun()).isZero();
        assertThat(tally.sequencesNotBegun()).isEqualTo(2);
        assertThat(tally.requests())
                .describedAs("still requests, counted with every other")
                .isEqualTo(2);
    }

    private static SequenceStep later(String shape, int step) {
        return new SequenceStep(shape, step, List.of(InteractionId.of("creation")),
                "step " + step);
    }

}
