package io.restest.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class FaultTallyTest {

    private final FaultTally tally = new FaultTally();

    @Test
    void a_code_never_found_has_no_kind() {
        tally.note(Runs.fellOver("listPets"));

        assertThatThrownBy(() -> tally.kind(200))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("200");
    }

    @Test
    void the_kinds_read_back_are_read_only() {
        tally.note(Runs.fellOver("listPets"));

        assertThatThrownBy(() -> tally.kinds().clear())
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(tally.kinds()).hasSize(1);
    }
}
