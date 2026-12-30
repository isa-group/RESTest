package io.restest.core.auth;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class EncodingTest {

    @Test
    void percent_keeps_the_unreserved_characters() {
        assertThat(Encoding.percent("09azAZ-._~")).isEqualTo("09azAZ-._~");
    }

    // The ASCII neighbours of each unreserved range: / and : around 0-9, @ and [ around A-Z,
    // ` and { around a-z.
    @ParameterizedTest
    @CsvSource({
            "/, %2F",
            ":, %3A",
            "@, %40",
            "[, %5B",
            "`, %60",
            "{, %7B"
    })
    void percent_escapes_the_neighbours_of_the_unreserved_ranges(String text, String written) {
        assertThat(Encoding.percent(text)).isEqualTo(written);
    }

    @Test
    void percent_escapes_each_utf8_byte_of_a_character_and_a_space() {
        assertThat(Encoding.percent("é")).isEqualTo("%C3%A9");
        assertThat(Encoding.percent(" ")).isEqualTo("%20");
    }
}
