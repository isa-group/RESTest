package io.restest.core.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class LengthOfTimeTest {

    @ParameterizedTest
    @CsvSource({
            "500ms, PT0.5S",
            "30s, PT30S",
            "5m, PT5M",
            "2h, PT2H",
            "90, PT1M30S",
            "0s, PT0S",
            "PT1M30S, PT1M30S",
    })
    void parse_reads_every_spelling_of_a_length_of_time(String typed, String expected) {
        assertThat(LengthOfTime.parse(typed)).isEqualTo(Duration.parse(expected));
    }

    @Test
    void parse_accepts_a_unit_in_capitals_and_spaces_around_it() {
        assertThat(LengthOfTime.parse("30S")).isEqualTo(Duration.ofSeconds(30));
        assertThat(LengthOfTime.parse(" 5 M ")).isEqualTo(Duration.ofMinutes(5));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  ", "soon", "30 seconds", "-5s", "1.5s", "PTX", "s"})
    void parse_refuses_what_is_not_a_length_of_time_with_a_spelling_that_works(String typed) {
        assertThatThrownBy(() -> LengthOfTime.parse(typed))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("is not a length of time")
                .describedAs("somebody who mistyped a length wants the spelling, not the grammar")
                .hasMessageContaining("30s");
    }

    @Test
    void parse_refuses_null_as_not_a_length_of_time() {
        assertThatThrownBy(() -> LengthOfTime.parse(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("is not a length of time");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "9223372036854775807h",
            "9223372036854775807m",
            "9223372036854775807",
            "99999999999999999999",
    })
    void parse_refuses_a_length_of_time_too_long_to_write_down(String typed) {
        assertThatThrownBy(() -> LengthOfTime.parse(typed))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("longer than any length of time RESTest can write down");
    }

    @ParameterizedTest
    @ValueSource(strings = {"PT2562047788015216H", "PT153722867280912931M"})
    void parse_refuses_a_too_long_formal_length_as_too_long(String typed) {
        assertThatThrownBy(() -> LengthOfTime.parse(typed))
                .isInstanceOf(IllegalArgumentException.class)
                .describedAs("this is a length of time, just one too long to count - so telling "
                        + "somebody to check their spelling would send them hunting for a mistake "
                        + "that is not there")
                .hasMessageContaining("longer than any length of time RESTest can write down");
    }

    @ParameterizedTest
    @ValueSource(strings = {"PTX", "P", "PT", "PT1X"})
    void parse_refuses_wrong_formal_text_as_not_a_length_of_time(String typed) {
        assertThatThrownBy(() -> LengthOfTime.parse(typed))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("is not a length of time");
    }

    @ParameterizedTest
    @ValueSource(strings = {"PT0.0005S", "PT0.0000001S", "PT1.5001S"})
    void parse_refuses_a_length_finer_than_a_millisecond(String typed) {
        assertThatThrownBy(() -> LengthOfTime.parse(typed))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("finer than a millisecond");
    }

    @Test
    void the_longest_length_of_time_is_written_and_parsed_back() {
        Duration longest = Duration.ofMillis(Long.MAX_VALUE);

        assertThat(LengthOfTime.parse(LengthOfTime.written(longest))).isEqualTo(longest);
    }

    @ParameterizedTest
    @CsvSource({
            "PT0S, 0s",
            "PT0.5S, 500ms",
            "PT30S, 30s",
            "PT5M, 5m",
            "PT2H, 2h",
            "PT1M30S, 90s",
            "PT0.001S, 1ms",
    })
    void written_uses_the_largest_unit_that_divides_exactly(String length, String expected) {
        assertThat(LengthOfTime.written(Duration.parse(length))).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PT0S", "PT0.5S", "PT30S", "PT5M", "PT2H", "PT1M30S", "PT0.001S"})
    void parse_reads_back_what_written_writes(String length) {
        Duration original = Duration.parse(length);
        assertThat(LengthOfTime.parse(LengthOfTime.written(original))).isEqualTo(original);
    }
}
