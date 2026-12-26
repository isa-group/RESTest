package io.restest.core.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.restest.core.json.JsonValue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class BodyValueTest {

    @Test
    @DisplayName("a body value carries its media type, value and origin")
    void a_body_value_is_a_plain_tuple() {
        BodyValue body = new BodyValue("application/json", JsonValue.of("x"),
                ValueOrigin.DECLARED);

        assertThat(body.mediaType()).isEqualTo("application/json");
        assertThat(body.value()).isEqualTo(JsonValue.of("x"));
        assertThat(body.origin()).isEqualTo(ValueOrigin.DECLARED);
    }

    @Test
    @DisplayName("a body is sent as its value written out unless it says otherwise")
    void a_body_is_sent_as_its_value_by_default() {
        assertThat(new BodyValue("application/json", JsonValue.of("x"), ValueOrigin.DECLARED)
                .sentAs()).isEmpty();
    }

    @Test
    @DisplayName("a body sent as exact text keeps the content it was made from, and may be sent "
            + "under another media type")
    void a_body_can_be_sent_as_exact_text() {
        BodyValue made = new BodyValue("application/json", JsonValue.of("x"),
                ValueOrigin.DECLARED);

        BodyValue sent = made.withTextSent("text/plain", "");

        assertThat(sent.sentAs()).contains("");
        assertThat(sent.mediaType()).isEqualTo("text/plain");
        assertThat(sent.value()).isEqualTo(made.value());
        assertThat(sent.origin()).isEqualTo(made.origin());
    }

    @Test
    @DisplayName("a body value must have a media type")
    void a_media_type_is_required() {
        assertThatIllegalArgumentException().isThrownBy(
                () -> new BodyValue(" ", JsonValue.of("x"), ValueOrigin.DECLARED));
    }
}
