package io.restest.core.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class HeaderTest {

    @Test
    @DisplayName("a header carries its name and value")
    void a_header_is_a_plain_tuple() {
        Header header = Header.of("X-Trace", "abc");

        assertThat(header.name()).isEqualTo("X-Trace");
        assertThat(header.value()).isEqualTo("abc");
    }

    @Test
    @DisplayName("a header must have a name")
    void a_name_is_required() {
        assertThatIllegalArgumentException().isThrownBy(() -> Header.of(" ", "abc"));
    }
}
