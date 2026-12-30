package io.restest.core.execution;

import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class StatusLineTest {

    @Test
    void a_null_reason_phrase_or_protocol_version_is_refused() {
        assertThatNullPointerException()
                .isThrownBy(() -> new StatusLine(200, null, Optional.empty()));
        assertThatNullPointerException()
                .isThrownBy(() -> new StatusLine(200, Optional.empty(), null));
    }
}
