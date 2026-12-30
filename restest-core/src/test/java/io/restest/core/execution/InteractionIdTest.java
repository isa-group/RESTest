package io.restest.core.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

class InteractionIdTest {

    @Test
    void two_generated_identifiers_differ() {
        assertThat(InteractionId.generate()).isNotEqualTo(InteractionId.generate());
    }

    @Test
    void a_blank_identifier_is_refused() {
        assertThatIllegalArgumentException().isThrownBy(() -> InteractionId.of(" "));
    }
}
