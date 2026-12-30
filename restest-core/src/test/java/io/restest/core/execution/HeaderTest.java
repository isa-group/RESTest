package io.restest.core.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

class HeaderTest {

    @Test
    void a_header_keeps_its_name_and_value() {
        Header header = Header.of("X-Trace", "abc");

        assertThat(header.name()).isEqualTo("X-Trace");
        assertThat(header.value()).isEqualTo("abc");
    }

    @Test
    void a_header_with_a_blank_name_is_refused() {
        assertThatIllegalArgumentException().isThrownBy(() -> Header.of(" ", "abc"));
    }
}
