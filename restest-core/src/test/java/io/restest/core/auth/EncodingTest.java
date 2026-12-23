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

class EncodingTest {

    @Test
    @DisplayName("percent-encoding keeps the edges of each unreserved range and escapes what is next to them")
    void percent_keeps_the_unreserved_characters_and_escapes_their_neighbours() {
        assertThat(Encoding.percent("09azAZ-._~")).isEqualTo("09azAZ-._~");
        assertThat(Encoding.percent("/")).isEqualTo("%2F");
        assertThat(Encoding.percent(":")).isEqualTo("%3A");
        assertThat(Encoding.percent("@")).isEqualTo("%40");
        assertThat(Encoding.percent("[")).isEqualTo("%5B");
        assertThat(Encoding.percent("`")).isEqualTo("%60");
        assertThat(Encoding.percent("{")).isEqualTo("%7B");
        assertThat(Encoding.percent("é")).isEqualTo("%C3%A9");
        assertThat(Encoding.percent(" ")).isEqualTo("%20");
    }
}
