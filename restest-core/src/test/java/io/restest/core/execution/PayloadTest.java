package io.restest.core.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PayloadTest {

    @Test
    void a_payload_copies_what_it_is_given() {
        byte[] source = {1, 2, 3};

        Payload payload = new Payload(source, "application/octet-stream", Optional.empty());
        source[0] = 99;

        assertThat(payload.content()).containsExactly(1, 2, 3);
    }

    @Test
    void a_payload_hands_back_a_copy() {
        Payload payload = new Payload(new byte[] {1, 2, 3}, "application/octet-stream",
                Optional.empty());

        payload.content()[0] = 99;

        assertThat(payload.content()).containsExactly(1, 2, 3);
    }

    @Test
    void equality_is_by_content_not_by_reference() {
        Payload first = new Payload(new byte[] {1, 2, 3}, "application/json", Optional.empty());
        Payload second = new Payload(new byte[] {1, 2, 3}, "application/json", Optional.empty());

        assertThat(first).isEqualTo(second).hasSameHashCodeAs(second);
    }

    @Test
    void payloads_differing_in_content_media_type_or_wire_length_are_not_equal() {
        Payload reference = new Payload(new byte[] {1, 2, 3}, "application/json", Optional.empty());

        assertThat(reference).isNotEqualTo(
                new Payload(new byte[] {1, 2, 4}, "application/json", Optional.empty()));
        assertThat(reference).isNotEqualTo(
                new Payload(new byte[] {1, 2, 3}, "text/plain", Optional.empty()));
        assertThat(reference).isNotEqualTo(
                new Payload(new byte[] {1, 2, 3}, "application/json", Optional.of(10L)));
        assertThat(reference).isNotEqualTo("not a payload");
    }

    @Test
    void an_empty_payload_holds_nothing() {
        Payload empty = Payload.empty("application/json");

        assertThat(empty.content()).isEmpty();
        assertThat(empty.size()).isZero();
        assertThat(empty.truncated()).isFalse();
    }

    @Test
    void a_text_payload_is_utf8() {
        Payload payload = Payload.text("café", "text/plain");

        assertThat(payload.content()).isEqualTo("café".getBytes(StandardCharsets.UTF_8));
        assertThat(payload.size()).isEqualTo("café".getBytes(StandardCharsets.UTF_8).length);
    }

    @Test
    void of_empty_and_text_build_payloads_not_truncated() {
        assertThat(Payload.of(new byte[] {1}, "application/json").truncated()).isFalse();
        assertThat(Payload.empty("application/json").truncated()).isFalse();
        assertThat(Payload.text("x", "text/plain").truncated()).isFalse();
    }

    @Test
    void a_partial_payload_is_truncated_and_keeps_its_wire_length() {
        Payload partial = Payload.partial(new byte[] {1, 2, 3}, "application/json", 10L);

        assertThat(partial.truncated()).isTrue();
        assertThat(partial.wireLength()).contains(10L);
        assertThat(partial).hasToString("Payload[3 of 10 bytes (truncated), application/json]");
    }

    @Test
    void a_partial_payload_with_a_wire_length_not_above_its_size_is_refused() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Payload.partial(new byte[] {1, 2, 3}, "application/json", 3L))
                .withMessageContaining("must exceed the retained bytes");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Payload.partial(new byte[] {1, 2, 3}, "application/json", 2L));
    }

    @Test
    void a_wire_length_below_the_size_is_refused() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Payload(new byte[] {1, 2, 3}, "application/json",
                        Optional.of(2L)))
                .withMessageContaining("cannot be less than the retained content");
    }

    @Test
    void a_wire_length_equal_to_the_size_is_not_truncated() {
        Payload confirmed = new Payload(new byte[] {1, 2, 3}, "application/json",
                Optional.of(3L));

        assertThat(confirmed.truncated()).isFalse();
        assertThat(confirmed.wireLength()).contains(3L);
    }

    @Test
    void to_string_does_not_dump_the_bytes() {
        Payload payload = new Payload(new byte[] {1, 2, 3}, "application/json", Optional.empty());

        assertThat(payload).hasToString("Payload[3 bytes, application/json]");
    }

    @Test
    void a_null_or_blank_media_type_is_refused() {
        assertThatNullPointerException()
                .isThrownBy(() -> new Payload(new byte[0], null, Optional.empty()));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Payload(new byte[0], " ", Optional.empty()));
    }

    @Test
    void a_null_wire_length_is_refused() {
        assertThatNullPointerException()
                .isThrownBy(() -> new Payload(new byte[0], "application/json", null));
    }

    @Test
    void unknown_media_type_is_application_octet_stream() {
        assertThat(Payload.UNKNOWN_MEDIA_TYPE).isEqualTo("application/octet-stream");
    }

    @Test
    void delivered_length_defaults_to_the_retained_size() {
        Payload payload = Payload.of(new byte[] {1, 2, 3}, "application/json");

        assertThat(payload.deliveredLength()).isEqualTo(3L);
    }

    @Test
    void delivered_length_of_a_partial_payload_is_its_wire_length_not_its_size() {
        // The API genuinely delivered all 900 bytes it declared via Content-Length - nothing is
        // wrong with this response - but our own store only retained the first 100. size()
        // would understate delivery and make an oracle blame the API for our retention policy;
        // deliveredLength() reports the confirmed original length instead.
        Payload storeTruncated = Payload.partial(new byte[100], Payload.UNKNOWN_MEDIA_TYPE, 900L);

        assertThat(storeTruncated.size()).isEqualTo(100);
        assertThat(storeTruncated.deliveredLength()).isEqualTo(900L);
    }

    @ParameterizedTest
    @CsvSource({
            "application/json, true",
            "APPLICATION/JSON, true",
            "application/json; charset=utf-8, true",
            "' application/json ;x', true",
            "application/problem+json, true",
            "application/vnd.api+json;v=1, true",
            "text/plain, false",
            "application/jsonp, false",
            "application/json-seq, false",
            "*/*, false",
            "application/*, false"
    })
    void is_json_for_application_json_or_plus_json_in_any_case(String mediaType, boolean json) {
        assertThat(Payload.isJson(mediaType)).isEqualTo(json);
    }
}
