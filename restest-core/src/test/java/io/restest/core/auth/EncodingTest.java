/*
 * Copyright 2026 ISA Research Group, Universidad de Sevilla.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.restest.core.auth;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class EncodingTest {

    @Test
    @DisplayName("percent-encoding keeps the edges of each unreserved range")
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
    @DisplayName("percent-encoding escapes the characters next to each unreserved range")
    void percent_escapes_the_neighbours_of_the_unreserved_ranges(String text, String written) {
        assertThat(Encoding.percent(text)).isEqualTo(written);
    }

    @Test
    @DisplayName("percent-encoding writes each UTF-8 byte of a character, and a space")
    void percent_escapes_every_byte_of_a_character() {
        assertThat(Encoding.percent("é")).isEqualTo("%C3%A9");
        assertThat(Encoding.percent(" ")).isEqualTo("%20");
    }
}
