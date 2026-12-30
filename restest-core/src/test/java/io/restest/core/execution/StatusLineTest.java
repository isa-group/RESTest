package io.restest.core.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class StatusLineTest {

    @Test
    void of_builds_a_status_line_with_only_the_status_code() {
        StatusLine statusLine = StatusLine.of(404);

        assertThat(statusLine.statusCode()).isEqualTo(404);
        assertThat(statusLine.reasonPhrase()).isEmpty();
        assertThat(statusLine.protocolVersion()).isEmpty();
    }

    @Test
    void a_status_line_keeps_its_reason_phrase_and_protocol_version() {
        StatusLine statusLine = new StatusLine(200, Optional.of("OK"), Optional.of("HTTP/1.1"));

        assertThat(statusLine.reasonPhrase()).contains("OK");
        assertThat(statusLine.protocolVersion()).contains("HTTP/1.1");
    }

    @Test
    void a_null_reason_phrase_or_protocol_version_is_refused() {
        assertThatNullPointerException()
                .isThrownBy(() -> new StatusLine(200, null, Optional.empty()));
        assertThatNullPointerException()
                .isThrownBy(() -> new StatusLine(200, Optional.empty(), null));
    }
}
