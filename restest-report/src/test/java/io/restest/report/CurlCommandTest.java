package io.restest.report;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.execution.Header;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.Payload;
import io.restest.core.model.HttpMethod;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CurlCommandTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '"', value = {
            "https://api.example/pets?limit=10 | curl -i -X GET 'https://api.example/pets?limit=10'",
            "https://api.example/pets?name=it's | curl -i -X GET 'https://api.example/pets?name=it'\\''s'"})
    void a_request_is_written_out_with_its_url_quoted_for_a_shell(String url, String command) {
        assertThat(CurlCommand.of(HttpRequestRecord.of(HttpMethod.GET, url))).isEqualTo(command);
    }

    @Test
    void headers_are_carried() {
        String command = CurlCommand.of(new HttpRequestRecord(HttpMethod.GET,
                "https://api.example/pets",
                List.of(Header.of("Accept", "application/json"),
                        Header.of("X-Api-Key", "abc123")),
                Optional.empty()));

        assertThat(command)
                .contains("-H 'Accept: application/json'")
                .contains("-H 'X-Api-Key: abc123'");
    }

    @Test
    void content_length_is_left_out() {
        String command = CurlCommand.of(new HttpRequestRecord(HttpMethod.POST,
                "https://api.example/pets",
                List.of(Header.of("Content-Length", "9"), Header.of("Content-Type", "text/plain")),
                Optional.of(Payload.text("some body", "text/plain"))));

        assertThat(command).doesNotContain("Content-Length");
        assertThat(command).contains("-H 'Content-Type: text/plain'");
        assertThat(command).contains("--data-binary 'some body'");
    }

    @Test
    void a_body_that_is_not_text_is_written_as_letters_and_digits() {
        byte[] notText = {(byte) 0xFF, (byte) 0xFE, 0x00, 0x01};

        String command = CurlCommand.of(new HttpRequestRecord(HttpMethod.PUT,
                "https://api.example/pictures/1", List.of(),
                Optional.of(Payload.of(notText, "image/png"))));

        assertThat(command).contains("base64 -d").contains("//4AAQ==");
    }

    @Test
    void the_method_is_always_written() {
        assertThat(CurlCommand.of(HttpRequestRecord.of(HttpMethod.DELETE,
                "https://api.example/pets/1"))).startsWith("curl -i -X DELETE ");
    }

    @Test
    void a_head_request_uses_the_flag_curl_has_for_it() {
        // -X HEAD leaves curl waiting for a body the server will never send, so the command hangs
        // until it gives up. --head is how curl is told to expect headers and nothing else.
        String command = CurlCommand.of(
                HttpRequestRecord.of(HttpMethod.HEAD, "https://api.example/pets"));

        assertThat(command).isEqualTo("curl --head 'https://api.example/pets'");
        assertThat(command).doesNotContain("-X HEAD");
    }
}
