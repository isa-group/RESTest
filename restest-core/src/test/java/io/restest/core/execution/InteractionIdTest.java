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
    void of_keeps_the_value_it_is_given() {
        assertThat(InteractionId.of("i-1").value()).isEqualTo("i-1");
    }

    @Test
    void an_identifier_prints_as_its_value() {
        assertThat(InteractionId.of("i-1")).hasToString("i-1");
    }

    @Test
    void a_blank_identifier_is_refused() {
        assertThatIllegalArgumentException().isThrownBy(() -> InteractionId.of(" "));
    }
}
