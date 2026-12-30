package io.restest.core.execution;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class HttpResponseRecordTest {

    @Test
    void of_builds_a_response_with_no_reason_phrase_protocol_version_headers_or_body() {
        HttpResponseRecord response = HttpResponseRecord.of(204);

        assertThat(response.statusCode()).isEqualTo(204);
        assertThat(response.statusLine().reasonPhrase()).isEmpty();
        assertThat(response.statusLine().protocolVersion()).isEmpty();
        assertThat(response.headers()).isEmpty();
        assertThat(response.body()).isEmpty();
    }

    @Test
    void headers_are_found_case_insensitively() {
        HttpResponseRecord response = new HttpResponseRecord(StatusLine.of(200),
                List.of(Header.of("X-Rate-Limit", "10")), Optional.empty());

        assertThat(response.headerValues("x-rate-limit")).containsExactly("10");
    }

    @Test
    void a_status_code_outside_100_to_599_is_recorded() {
        HttpResponseRecord response = HttpResponseRecord.of(999);

        assertThat(response.statusCode()).isEqualTo(999);
    }

    @Test
    void a_body_is_kept() {
        Payload body = Payload.text("{}", "application/json");

        HttpResponseRecord response = new HttpResponseRecord(StatusLine.of(200), List.of(),
                Optional.of(body));

        assertThat(response.body()).contains(body);
    }

    @Test
    void the_reason_phrase_and_protocol_version_are_kept() {
        StatusLine statusLine = new StatusLine(404, Optional.of("Not Found"),
                Optional.of("HTTP/1.1"));

        HttpResponseRecord response = new HttpResponseRecord(statusLine, List.of(),
                Optional.empty());

        assertThat(response.statusLine().reasonPhrase()).contains("Not Found");
        assertThat(response.statusLine().protocolVersion()).contains("HTTP/1.1");
    }

    @Test
    void to_string_does_not_leak_header_values() {
        StatusLine statusLine = new StatusLine(200, Optional.of("OK"), Optional.empty());

        HttpResponseRecord response = new HttpResponseRecord(statusLine,
                List.of(Header.of("Set-Cookie", "session=secret")), Optional.empty());

        assertThat(response).hasToString(
                "HttpResponseRecord[200 OK, headers=[Set-Cookie], body=none]");
    }

    @Test
    void to_string_omits_an_absent_reason_phrase() {
        HttpResponseRecord response = HttpResponseRecord.of(204);

        assertThat(response).hasToString("HttpResponseRecord[204, headers=[], body=none]");
    }
}
