package io.restest.core.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.restest.core.json.JsonValue;
import org.junit.jupiter.api.Test;

class BodyValueTest {

    @Test
    void a_body_value_keeps_its_media_type_value_and_origin() {
        BodyValue body = new BodyValue("application/json", JsonValue.of("x"),
                ValueOrigin.DECLARED);

        assertThat(body.mediaType()).isEqualTo("application/json");
        assertThat(body.value()).isEqualTo(JsonValue.of("x"));
        assertThat(body.origin()).isEqualTo(ValueOrigin.DECLARED);
    }

    @Test
    void a_body_is_sent_as_its_value_by_default() {
        assertThat(new BodyValue("application/json", JsonValue.of("x"), ValueOrigin.DECLARED)
                .sentAs()).isEmpty();
    }

    @Test
    void with_text_sent_keeps_the_value_and_origin_under_a_new_media_type() {
        BodyValue made = new BodyValue("application/json", JsonValue.of("x"),
                ValueOrigin.DECLARED);

        BodyValue sent = made.withTextSent("text/plain", "");

        assertThat(sent.sentAs()).contains("");
        assertThat(sent.mediaType()).isEqualTo("text/plain");
        assertThat(sent.value()).isEqualTo(made.value());
        assertThat(sent.origin()).isEqualTo(made.origin());
    }

    @Test
    void a_body_value_with_a_blank_media_type_is_refused() {
        assertThatIllegalArgumentException().isThrownBy(
                () -> new BodyValue(" ", JsonValue.of("x"), ValueOrigin.DECLARED));
    }
}
