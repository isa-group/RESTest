package io.restest.core.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class SequenceStepTest {

    @Test
    void the_first_step_follows_nothing() {
        SequenceStep first = SequenceStep.first("readAfterDelete", "create the thing to delete");

        assertThat(first.step()).isEqualTo(1);
        assertThat(first.follows()).isEmpty();
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SequenceStep("readAfterDelete", 1,
                        List.of(InteractionId.generate()), "create the thing to delete"))
                .withMessageContaining("follows nothing");
    }

    @Test
    void a_later_step_names_what_it_follows() {
        InteractionId creation = InteractionId.generate();
        InteractionId deletion = InteractionId.generate();

        SequenceStep read = new SequenceStep("readAfterDelete", 4, List.of(creation, deletion),
                "read the thing the API said it deleted; it should be gone");

        assertThat(read.follows()).containsExactly(creation, deletion);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SequenceStep("readAfterDelete", 2, List.of(),
                        "read the thing just created"))
                .withMessageContaining("names the exchange");
    }

    @Test
    void what_a_step_follows_is_copied_and_unmodifiable() {
        List<InteractionId> follows = new ArrayList<>(List.of(InteractionId.generate()));
        SequenceStep again = new SequenceStep("createTwice", 2, follows, "the same creation again");

        follows.add(InteractionId.generate());

        assertThat(again.follows()).hasSize(1);
        assertThatExceptionOfType(UnsupportedOperationException.class)
                .isThrownBy(() -> again.follows().clear());
    }

    @Test
    void a_blank_shape_or_description_or_a_step_below_one_is_refused() {
        InteractionId creation = InteractionId.generate();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> SequenceStep.first(" ", "create the thing"));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> SequenceStep.first("createTwice", ""));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SequenceStep("createTwice", 0, List.of(creation),
                        "the same creation again"))
                .withMessageContaining("counted from one");
    }
}
