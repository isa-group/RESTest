package io.restest.core.execution;

import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

class HeaderTest {

    @Test
    void a_header_with_a_blank_name_is_refused() {
        assertThatIllegalArgumentException().isThrownBy(() -> Header.of(" ", "abc"));
    }
}
