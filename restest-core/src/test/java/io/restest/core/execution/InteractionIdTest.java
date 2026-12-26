package io.restest.core.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class InteractionIdTest {

    @Test
    @DisplayName("two generated identifiers are different")
    void generated_identifiers_are_not_shared() {
        assertThat(InteractionId.generate()).isNotEqualTo(InteractionId.generate());
    }

    @Test
    @DisplayName("a specific identifier can be built for a value read back from storage")
    void a_specific_identifier_is_buildable() {
        assertThat(InteractionId.of("i-1").value()).isEqualTo("i-1");
    }

    @Test
    @DisplayName("an identifier prints as itself")
    void an_identifier_prints_as_its_value() {
        assertThat(InteractionId.of("i-1")).hasToString("i-1");
    }

    @Test
    @DisplayName("a blank identifier is refused")
    void a_blank_identifier_is_refused() {
        assertThatIllegalArgumentException().isThrownBy(() -> InteractionId.of(" "));
    }
}
