package io.restest.core.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class StatusLineTest {

    @Test
    @DisplayName("of() builds a status line with only the code known")
    void of_builds_a_bare_status_line() {
        StatusLine statusLine = StatusLine.of(404);

        assertThat(statusLine.statusCode()).isEqualTo(404);
        assertThat(statusLine.reasonPhrase()).isEmpty();
        assertThat(statusLine.protocolVersion()).isEmpty();
    }

    @Test
    @DisplayName("a status line can carry the reason phrase and protocol version too")
    void a_status_line_carries_every_fact_it_is_given() {
        StatusLine statusLine = new StatusLine(200, Optional.of("OK"), Optional.of("HTTP/1.1"));

        assertThat(statusLine.reasonPhrase()).contains("OK");
        assertThat(statusLine.protocolVersion()).contains("HTTP/1.1");
    }

    @Test
    @DisplayName("a reason phrase or protocol version cannot be null - use Optional.empty() instead")
    void optional_components_cannot_be_null() {
        assertThatNullPointerException()
                .isThrownBy(() -> new StatusLine(200, null, Optional.empty()));
        assertThatNullPointerException()
                .isThrownBy(() -> new StatusLine(200, Optional.empty(), null));
    }
}
