package io.restest.core.execution;

import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

class InteractionIdTest {

    @Test
    void a_blank_identifier_is_refused() {
        assertThatIllegalArgumentException().isThrownBy(() -> InteractionId.of(" "));
    }
}
