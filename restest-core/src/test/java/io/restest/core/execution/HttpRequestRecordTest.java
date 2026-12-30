package io.restest.core.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.restest.core.model.HttpMethod;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class HttpRequestRecordTest {

    @Test
    void of_builds_a_request_with_no_headers_and_no_body() {
        HttpRequestRecord request = HttpRequestRecord.of(HttpMethod.GET,
                "https://api.example.com/pets/42");

        assertThat(request.method()).isEqualTo(HttpMethod.GET);
        assertThat(request.headers()).isEmpty();
        assertThat(request.body()).isEmpty();
    }

    @Test
    void repeated_headers_are_kept_in_order() {
        HttpRequestRecord request = new HttpRequestRecord(HttpMethod.GET,
                "https://api.example.com/pets", List.of(
                        Header.of("X-Trace", "a"),
                        Header.of("X-Trace", "b")), Optional.empty());

        assertThat(request.headerValues("X-Trace")).containsExactly("a", "b");
    }

    @Test
    void headers_are_found_case_insensitively() {
        HttpRequestRecord request = new HttpRequestRecord(HttpMethod.GET,
                "https://api.example.com/pets",
                List.of(Header.of("Authorization", "Bearer x")), Optional.empty());

        assertThat(request.headerValues("authorization")).containsExactly("Bearer x");
        assertThat(request.headerValues("AUTHORIZATION")).containsExactly("Bearer x");
    }

    @Test
    void to_string_does_not_leak_header_values() {
        HttpRequestRecord request = new HttpRequestRecord(HttpMethod.POST,
                "https://api.example.com/pets",
                List.of(Header.of("Authorization", "Bearer super-secret")),
                Optional.of(Payload.text("{}", "application/json")));

        assertThat(request).hasToString("HttpRequestRecord[POST https://api.example.com/pets, "
                + "headers=[Authorization], body=Payload[2 bytes, application/json]]");
    }

    @Test
    void to_string_says_body_none_when_the_request_has_no_body() {
        HttpRequestRecord request = HttpRequestRecord.of(HttpMethod.GET,
                "https://api.example.com/pets");

        assertThat(request).hasToString(
                "HttpRequestRecord[GET https://api.example.com/pets, headers=[], body=none]");
    }

    @Test
    void a_blank_url_is_refused() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> HttpRequestRecord.of(HttpMethod.GET, " "));
    }

    @Test
    void headers_are_copied() {
        List<Header> headers = new ArrayList<>(List.of(Header.of("X-Trace", "a")));

        HttpRequestRecord request = new HttpRequestRecord(HttpMethod.GET,
                "https://api.example.com/pets", headers, Optional.empty());
        headers.clear();

        assertThat(request.headers()).hasSize(1);
    }
}
