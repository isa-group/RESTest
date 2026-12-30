package io.restest.core.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class YamlTextTest {

    @Nested
    class WhatItReads {

        @Test
        void the_six_kinds_of_json_value_are_read() {
            JsonValue read = YamlText.read("""
                    text: a word
                    number: 1.5
                    whole: 42
                    yes: true
                    nothing: null
                    list: [1, 2]
                    thing:
                      inside: here
                    """, "a file");

            JsonValue.JsonObject held = (JsonValue.JsonObject) read;
            assertThat(held.members().get("text")).isEqualTo(JsonValue.of("a word"));
            assertThat(held.members().get("number")).isEqualTo(JsonValue.of(new BigDecimal("1.5")));
            assertThat(held.members().get("whole")).isEqualTo(JsonValue.of(42L));
            assertThat(held.members().get("yes")).isEqualTo(JsonValue.of(true));
            assertThat(held.members().get("nothing")).isEqualTo(JsonValue.NULL);
            assertThat(held.members().get("list")).isInstanceOf(JsonValue.JsonArray.class);
            assertThat(held.members().get("thing")).isInstanceOf(JsonValue.JsonObject.class);
        }

        @Test
        void a_file_written_as_json_reads_the_same() {
            assertThat(YamlText.read("{\"a\": [1, \"two\"]}", "a file"))
                    .isEqualTo(YamlText.read("a:\n  - 1\n  - two\n", "a file"));
        }

        @Test
        void an_empty_file_reads_as_null() {
            assertThat(YamlText.read("", "a file")).isEqualTo(JsonValue.NULL);
        }

        @ParameterizedTest
        @ValueSource(strings = {"NO", "no", "off", "y", "ON", "yes", "n"})
        void yes_no_on_and_off_words_stay_text(String word) {
            JsonValue read = YamlText.read("country: " + word, "a file");

            assertThat(((JsonValue.JsonObject) read).members().get("country"))
                    .describedAs("a list of country codes holding NO would otherwise send false, "
                            + "and nothing would warn anybody")
                    .isEqualTo(JsonValue.of(word));
        }

        @Test
        void numbers_are_kept_exactly() {
            JsonValue read = YamlText.read("big: 123456789012345678901234567890.5", "a file");

            assertThat(((JsonValue.JsonObject) read).members().get("big"))
                    .describedAs("a list of values to push at an API with is precisely where "
                            + "somebody writes a number too long for sixty-four bits on purpose")
                    .isEqualTo(JsonValue.of(new BigDecimal("123456789012345678901234567890.5")));
        }
    }

    @Nested
    class WhatItRefuses {

        @Test
        void a_key_written_twice() {
            assertThatThrownBy(() -> YamlText.read("a: 1\na: 2\n", "my file"))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining("my file");
        }

        @Test
        void text_that_is_not_yaml_is_refused_naming_the_file() {
            assertThatThrownBy(() -> YamlText.read("a: [1, 2\n", "my file"))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining("my file")
                    .hasMessageContaining("could not be read");
        }

        @Test
        void a_kind_no_request_could_carry() {
            assertThatThrownBy(() -> YamlText.read("when: !!timestamp 2026-09-22", "my file"))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining("not something that can be sent");
        }

        @Test
        void a_value_that_contains_itself_is_refused() {
            assertThatThrownBy(() -> YamlText.read("a: &x [1, *x]\n", "my file"))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining("my file")
                    .hasMessageContaining("contains itself");
            assertThatThrownBy(() -> YamlText.read("a: &x {b: *x}\n", "my file"))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining("contains itself");
        }

        @Test
        void an_alias_used_twice_is_read_as_two_copies() {
            JsonValue read = YamlText.read("a: &x [1, 2]\nb: [*x, *x]\n", "my file");

            assertThat(((JsonValue.JsonObject) read).members().get("b"))
                    .isEqualTo(JsonValue.array(List.of(
                            JsonValue.array(List.of(JsonValue.of(1), JsonValue.of(2))),
                            JsonValue.array(List.of(JsonValue.of(1), JsonValue.of(2))))));
        }

        @Test
        void a_file_longer_than_most_characters_is_refused() {
            String tooLong = "a: " + "x".repeat(YamlText.MOST_CHARACTERS);

            assertThatThrownBy(() -> YamlText.read(tooLong, "my file"))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining("my file")
                    .hasMessageContaining("at most " + YamlText.MOST_CHARACTERS);
        }

        @Test
        void a_value_deeper_than_deepest_is_refused() {
            int deeper = YamlText.DEEPEST + 1;
            String tooDeep = "a: " + "[".repeat(deeper) + "]".repeat(deeper);

            assertThatThrownBy(() -> YamlText.read(tooDeep, "my file"))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining("my file");
        }

        @Test
        void a_plain_date_is_text() {
            assertThat(((JsonValue.JsonObject) YamlText.read("when: 2026-09-22", "my file"))
                    .members().get("when")).isEqualTo(JsonValue.of("2026-09-22"));
        }

        @Test
        void a_number_that_is_not_one() {
            assertThatThrownBy(() -> YamlText.read("odd: !!float .inf", "my file"))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining("not a number a request could carry");
        }

        @Test
        void a_tag_naming_a_java_class_is_refused() {
            assertThatThrownBy(() -> YamlText.read(
                    "held: !!java.io.File [/etc/passwd]", "my file"))
                    .isInstanceOf(JsonException.class);
        }
    }

    @Nested
    class AskingWhatAValueIs {

        @Test
        void as_object_list_text_and_whole_number_answer_a_value_of_their_kind() {
            JsonValue.JsonObject thing = YamlText.asObject(
                    YamlText.read("a: 1", "f"), "the file", "f");
            assertThat(thing.members()).containsKey("a");

            assertThat(YamlText.asList(JsonValue.array(List.of(JsonValue.of(1L))), "it", "f"))
                    .hasSize(1);
            assertThat(YamlText.asText(JsonValue.of("word"), "it", "f")).isEqualTo("word");
            assertThat(YamlText.asWholeNumber(JsonValue.of(7L), "it", "f")).isEqualTo(7L);
        }

        @Test
        void as_object_list_text_and_whole_number_refuse_another_kind() {
            assertThatThrownBy(() -> YamlText.asObject(JsonValue.of("word"), "the plan", "f"))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining("the plan is not an object");
            assertThatThrownBy(() -> YamlText.asList(JsonValue.of("word"), "the sources", "f"))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining("the sources is not a list");
            assertThatThrownBy(() -> YamlText.asText(JsonValue.of(1L), "the name", "f"))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining("the name is not text");
            assertThatThrownBy(() -> YamlText.asWholeNumber(JsonValue.of("word"), "version", "f"))
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining("version is not a number");
        }

        @Test
        void as_whole_number_refuses_a_fraction() {
            assertThatThrownBy(() -> YamlText.asWholeNumber(
                    JsonValue.of(new BigDecimal("1.9")), "version", "f"))
                    .describedAs("a file declaring version 1.9 is not a version 1 file")
                    .isInstanceOf(JsonException.class)
                    .hasMessageContaining("a whole number belongs there");
        }
    }

    @Test
    void read_refuses_a_null_text_or_described_as() {
        assertThatThrownBy(() -> YamlText.read(null, "a file"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> YamlText.read("a: 1", null))
                .isInstanceOf(NullPointerException.class);
        assertThatCode(() -> YamlText.read("a: 1", "a file")).doesNotThrowAnyException();
    }
}
