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

import io.restest.core.auth.KeyFinder.Stretch;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class KeyFinderTest {

    private static final String KEY = "abcdefghijkl";
    private static final String MASK = "REDACTED-AUTH.key";

    private final KeyFinder one = new KeyFinder(List.of(new Secret(KEY, MASK)));

    @Nested
    @DisplayName("nothing to find")
    class Nothing {

        @Test
        @DisplayName("a finder handed no key is empty and finds nothing")
        void no_key() {
            KeyFinder none = new KeyFinder(List.of());

            assertThat(none.isEmpty()).isTrue();
            assertThat(none.in("abcdefghijkl", true)).isEmpty();
            assertThat(one.isEmpty()).isFalse();
        }

        @Test
        @DisplayName("an empty text, a short one and one without a key hold no stretch")
        void no_stretch() {
            assertThat(one.in("", true)).isEmpty();
            assertThat(one.in("abc", true)).isEmpty();
            assertThat(one.in("nothing of the sort in here", true)).isEmpty();
            assertThat(new KeyFinder(List.of(new Secret("ab12", MASK))).in("nothing", false))
                    .isEmpty();
        }
    }

    @Nested
    @DisplayName("whole keys")
    class WholeKeys {

        @Test
        @DisplayName("a key found twice is two stretches, each with its mask")
        void every_appearance() {
            String text = "k=" + KEY + "&again=" + KEY;

            assertThat(one.in(text, false)).containsExactly(new Stretch(2, 14, MASK),
                    new Stretch(21, 33, MASK));
        }

        @Test
        @DisplayName("of two keys, one the beginning of the other, each is found as itself, in order and apart")
        void a_key_that_begins_another() {
            KeyFinder two = new KeyFinder(List.of(new Secret("abcd1234", "REDACTED-AUTH.short"),
                    new Secret("abcd1234xyz", "REDACTED-AUTH.long")));

            List<Stretch> stretches = two.in("abcd1234xyz and abcd1234", false);

            assertThat(stretches).containsExactly(new Stretch(0, 11, "REDACTED-AUTH.long"),
                    new Stretch(16, 24, "REDACTED-AUTH.short"));
            assertApart(stretches);
        }

        @Test
        @DisplayName("keys shorter than a piece are found whole, the longer where both are")
        void short_keys() {
            KeyFinder two = new KeyFinder(List.of(new Secret("ab12", "REDACTED-AUTH.short"),
                    new Secret("ab12cd", "REDACTED-AUTH.long")));

            List<Stretch> stretches = two.in("ab12cd ab12 ab1", false);

            assertThat(stretches).containsExactly(new Stretch(0, 6, "REDACTED-AUTH.long"),
                    new Stretch(7, 11, "REDACTED-AUTH.short"));
        }

        @Test
        @DisplayName("two keys that overlap are one stretch, under the mask of the first")
        void overlapping_keys() {
            KeyFinder two = new KeyFinder(List.of(new Secret("abcdef", "REDACTED-AUTH.one"),
                    new Secret("defghi", "REDACTED-AUTH.two")));

            assertThat(two.in("[abcdefghi]", false))
                    .containsExactly(new Stretch(1, 10, "REDACTED-AUTH.one"));
        }

        @Test
        @DisplayName("a key is found however it was written, each way under the key's own mask")
        void every_spelling() {
            String awkward = "a\"b\\c<d&e'f g/h+i";
            KeyFinder finder = new KeyFinder(List.of(new Secret(awkward, MASK)));

            for (String written : List.of(Encoding.percent(awkward), Encoding.formStyle(awkward),
                    Encoding.json(awkward, true), Encoding.html(awkward, false))) {
                assertThat(finder.in("<" + written + ">", false)).describedAs(written)
                        .containsExactly(new Stretch(1, 1 + written.length(), MASK));
            }
        }

        @Test
        @DisplayName("a key at the very end of a long text is found")
        void at_the_end_of_a_long_text() {
            String text = "x".repeat(10_000) + KEY;

            assertThat(one.in(text, false)).containsExactly(new Stretch(10_000, 10_012, MASK));
        }
    }

    @Nested
    @DisplayName("pieces of a key")
    class Pieces {

        @Test
        @DisplayName("a key broken in two pieces of eight or more is two stretches")
        void a_key_broken_in_two() {
            String key = "0123456789abcdefghijklmn";
            KeyFinder finder = new KeyFinder(List.of(new Secret(key, MASK)));
            String text = "?key=" + key.substring(0, 12) + "\n  > " + key.substring(12) + " |";

            List<Stretch> stretches = finder.in(text, false);

            assertThat(stretches).containsExactly(new Stretch(5, 17, MASK), new Stretch(22, 34, MASK));
            assertApart(stretches);
        }

        @Test
        @DisplayName("a piece of seven is not taken for a key")
        void seven_are_not_enough() {
            assertThat(one.in("only " + KEY.substring(3, 10) + " of it", false)).isEmpty();
        }

        @Test
        @DisplayName("a text exactly as long as a piece is searched")
        void a_text_one_piece_long() {
            assertThat(one.in(KEY.substring(0, 8), false)).containsExactly(new Stretch(0, 8, MASK));
            assertThat(new KeyFinder(List.of(new Secret("abcd1234", MASK))).in("abcd1234", false))
                    .containsExactly(new Stretch(0, 8, MASK));
        }

        @Test
        @DisplayName("a piece at the start of a text and one that runs to its end are found")
        void pieces_at_either_end() {
            assertThat(one.in(KEY.substring(2) + " then " + KEY.substring(0, 9), false))
                    .containsExactly(new Stretch(0, 10, MASK), new Stretch(16, 25, MASK));
        }
    }

    @Nested
    @DisplayName("a text that may end halfway through a key")
    class Halfway {

        @Test
        @DisplayName("the beginning of a key at the end is found only when the text may end halfway")
        void only_when_it_may_end_halfway() {
            String text = "reply ends " + KEY.substring(0, 4);

            assertThat(one.in(text, true)).containsExactly(new Stretch(11, 15, MASK));
            assertThat(one.in(text, false)).isEmpty();
        }

        @Test
        @DisplayName("three characters left of a key are not taken for it")
        void three_are_not_enough() {
            assertThat(one.in("reply ends " + KEY.substring(0, 3), true)).isEmpty();
        }

        @Test
        @DisplayName("after a whole key, what is left of the next is a stretch of its own")
        void after_a_whole_key() {
            assertThat(one.in(KEY + KEY.substring(0, 5), true))
                    .containsExactly(new Stretch(0, 12, MASK), new Stretch(12, 17, MASK));
            assertThat(one.in(KEY + "xx" + KEY.substring(0, 3), true))
                    .containsExactly(new Stretch(0, 12, MASK));
        }

        @Test
        @DisplayName("of the keys a text ends with the beginning of, the longest beginning is taken")
        void the_longest_beginning() {
            KeyFinder three = new KeyFinder(List.of(
                    new Secret("abcdeXXXXXXXXXXXXXXX", "REDACTED-AUTH.five"),
                    new Secret("12abcdeYYY", "REDACTED-AUTH.seven"),
                    new Secret("bcdeZZZ", "REDACTED-AUTH.four")));

            assertThat(three.in("reply 12abcde", true))
                    .containsExactly(new Stretch(6, 13, "REDACTED-AUTH.seven"));
        }
    }

    private static void assertApart(List<Stretch> stretches) {
        for (int next = 1; next < stretches.size(); next++) {
            assertThat(stretches.get(next).start())
                    .isGreaterThanOrEqualTo(stretches.get(next - 1).end());
        }
    }
}
