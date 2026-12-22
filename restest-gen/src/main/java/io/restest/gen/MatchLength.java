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
package io.restest.gen;

import java.util.Optional;

/**
 * The fewest and the most characters of a string rgxgen builds from a regular expression, read from
 * the expression alone.
 *
 * <p>A short expression can ask for a long string: {@code [a-z]{900000000,}} asks for at least nine
 * hundred million characters. A caller reads the longest before it builds anything. Both lengths
 * err on the safe side: the longest may be more than rgxgen builds, and the shortest less.
 *
 * <p>It counts what rgxgen builds, not what the expression matches: rgxgen may build the contents
 * of a lookaround, so {@code (?=a{5})} counts from 0 to 5.
 *
 * @param shortest the fewest characters
 * @param longest the most characters, {@link Long#MAX_VALUE} for a count beyond it
 */
record MatchLength(long shortest, long longest) {

    // Where sums and products stop, rather than wrap round to a small number.
    private static final long BEYOND_COUNTING = Long.MAX_VALUE;

    // Each group nests one more call, so a limit keeps a deeply nested expression from overflowing
    // the stack.
    private static final int DEEPEST_NESTING = 100;

    // The answer for a piece that cannot be read.
    private static final MatchLength UNREADABLE = null;

    /**
     * How long a string rgxgen builds from this expression can be.
     *
     * @param rule the expression, exactly as the specification wrote it
     * @param repetitionsWithNoEnd the most repetitions of {@code *} and {@code +}, and the most
     *     that {@code {n,}} adds to n; below 1 counts as 1
     * @return the two lengths, or nothing for an expression it does not read, such as one with a
     *     back-reference, a flag or groups nested too deep
     */
    static Optional<MatchLength> of(String rule, int repetitionsWithNoEnd) {
        Reading reading = new Reading(rule, Math.max(1, repetitionsWithNoEnd));
        MatchLength both = reading.choice();
        // Text left over starts at a ) that closes no group.
        return both != UNREADABLE && reading.at == rule.length()
                ? Optional.of(both)
                : Optional.empty();
    }

    private MatchLength plus(MatchLength next) {
        return new MatchLength(plus(shortest, next.shortest), plus(longest, next.longest));
    }

    private MatchLength or(MatchLength other) {
        return new MatchLength(Math.min(shortest, other.shortest),
                Math.max(longest, other.longest));
    }

    private MatchLength repeated(MatchLength times) {
        return new MatchLength(product(shortest, times.shortest), product(longest, times.longest));
    }

    private static long plus(long first, long second) {
        long total = first + second;
        return total < 0 ? BEYOND_COUNTING : total;
    }

    private static long product(long first, long second) {
        if (first == 0 || second == 0) {
            return 0;
        }
        if (first > BEYOND_COUNTING / second) {
            return BEYOND_COUNTING;
        }
        return first * second;
    }

    private static final class Reading {

        private static final MatchLength NOTHING = new MatchLength(0, 0);
        private static final MatchLength ONE_CHARACTER = new MatchLength(1, 1);
        // No count was read. Compared by identity: a written {1} is another instance, so a{1}? is
        // refused.
        private static final MatchLength ONCE = new MatchLength(1, 1);

        private final String rule;
        private final int repetitionsWithNoEnd;
        private int at;
        private int depth;

        private Reading(String rule, int repetitionsWithNoEnd) {
            this.rule = rule;
            this.repetitionsWithNoEnd = repetitionsWithNoEnd;
        }

        // Alternatives separated by |.
        private MatchLength choice() {
            MatchLength span = inARow();
            while (span != UNREADABLE && at < rule.length() && rule.charAt(at) == '|') {
                at++;
                MatchLength next = inARow();
                span = next == UNREADABLE ? UNREADABLE : span.or(next);
            }
            return span;
        }

        // Pieces one after another, up to a | or a ).
        private MatchLength inARow() {
            MatchLength total = NOTHING;
            while (at < rule.length() && rule.charAt(at) != '|' && rule.charAt(at) != ')') {
                MatchLength piece = repeated();
                if (piece == UNREADABLE) {
                    return UNREADABLE;
                }
                total = total.plus(piece);
            }
            return total;
        }

        // Counts one after another multiply, as rgxgen reads them: a{2}{3} is 6 characters.
        private MatchLength repeated() {
            MatchLength total = piece();
            if (total == UNREADABLE) {
                return UNREADABLE;
            }
            while (at < rule.length()) {
                int before = at;
                MatchLength times = howManyTimes();
                if (times == UNREADABLE) {
                    return UNREADABLE;
                }
                total = total.repeated(times);
                if (at == before) {
                    break;
                }
            }
            return total;
        }

        private MatchLength piece() {
            return switch (rule.charAt(at)) {
                case '(' -> group();
                case '[' -> set();
                case '\\' -> escape();
                // ^ and $ mark a position and take no character.
                case '^', '$' -> step(1, NOTHING);
                case '*', '+', '?' -> UNREADABLE;
                default -> step(1, ONE_CHARACTER);
            };
        }

        private MatchLength group() {
            if (++depth > DEEPEST_NESTING) {
                return UNREADABLE;
            }
            int opens = at;
            at++;
            boolean lookaround = false;
            if (at < rule.length() && rule.charAt(at) == '?') {
                if (at + 1 >= rule.length()) {
                    return UNREADABLE;
                }
                lookaround = isLookaround(at + 1);
                at = skipGroupIntroduction(at + 1);
                if (at < 0) {
                    at = opens;
                    return UNREADABLE;
                }
            }
            MatchLength inside = choice();
            if (inside == UNREADABLE || at >= rule.length() || rule.charAt(at) != ')') {
                return UNREADABLE;
            }
            at++;
            depth--;
            // rgxgen writes characters for a lookaround, where a match spends none, so it counts
            // from 0 to the longest it holds.
            return lookaround ? new MatchLength(0, inside.longest()) : inside;
        }

        private boolean isLookaround(int after) {
            char kind = rule.charAt(after);
            return kind == '=' || kind == '!'
                    || (kind == '<' && after + 1 < rule.length()
                        && (rule.charAt(after + 1) == '=' || rule.charAt(after + 1) == '!'));
        }

        // Where the contents start after (?: (?= (?! (?<= (?<! or (?<name>, or -1 for any other
        // group.
        private int skipGroupIntroduction(int after) {
            char kind = rule.charAt(after);
            if (kind == ':' || kind == '=' || kind == '!') {
                return after + 1;
            }
            if (kind == '<' && after + 1 < rule.length()
                    && (rule.charAt(after + 1) == '=' || rule.charAt(after + 1) == '!')) {
                return after + 2;
            }
            // A named group. Any other group, such as (?i) or (?>, gets no answer: what rgxgen
            // builds from it is not known here.
            if (kind == '<' && after + 1 < rule.length()
                    && Character.isLetter(rule.charAt(after + 1))) {
                int end = after + 1;
                while (end < rule.length() && Character.isLetterOrDigit(rule.charAt(end))) {
                    end++;
                }
                return end < rule.length() && rule.charAt(end) == '>' ? end + 1 : -1;
            }
            return -1;
        }

        private MatchLength set() {
            int walk = at + 1;
            if (walk < rule.length() && rule.charAt(walk) == '^') {
                walk++;
            }
            // A ] first in the set, or a set inside it, gets no answer: java.util.regex and rgxgen
            // read them differently.
            while (walk < rule.length() && rule.charAt(walk) != ']') {
                if (rule.charAt(walk) == '[') {
                    return UNREADABLE;
                }
                walk += rule.charAt(walk) == '\\' ? 2 : 1;
            }
            if (walk >= rule.length() || walk == at + 1
                    || (walk == at + 2 && rule.charAt(at + 1) == '^')) {
                return UNREADABLE;
            }
            at = walk + 1;
            return ONE_CHARACTER;
        }

        private MatchLength escape() {
            if (at + 1 >= rule.length()) {
                return UNREADABLE;
            }
            char named = rule.charAt(at + 1);
            // \p{...} and \P{...} are one character; their braces are no count.
            if (named == 'p' || named == 'P') {
                if (at + 2 >= rule.length() || rule.charAt(at + 2) != '{') {
                    return UNREADABLE;
                }
                int closes = rule.indexOf('}', at + 2);
                if (closes < 0) {
                    return UNREADABLE;
                }
                at = closes + 1;
                return ONE_CHARACTER;
            }
            // Any other letter or digit gets no answer, whatever rgxgen does with it: it writes \A
            // or \z as a letter and drops \b, and this reading counts no back-reference and no \Q.
            if (Character.isLetterOrDigit(named) && "dDwWsSnrtf".indexOf(named) < 0) {
                return UNREADABLE;
            }
            at += 2;
            return ONE_CHARACTER;
        }

        private MatchLength howManyTimes() {
            if (at >= rule.length()) {
                return ONCE;
            }
            MatchLength times = switch (rule.charAt(at)) {
                case '*' -> step(1, new MatchLength(0, repetitionsWithNoEnd));
                case '+' -> step(1, new MatchLength(1, repetitionsWithNoEnd));
                case '?' -> step(1, new MatchLength(0, 1));
                case '{' -> counted();
                default -> ONCE;
            };
            // A lazy or possessive quantifier gets no answer: rgxgen reads a*+ as (a*)+.
            if (times != ONCE && at < rule.length()
                    && (rule.charAt(at) == '?' || rule.charAt(at) == '+')) {
                return UNREADABLE;
            }
            return times;
        }

        private MatchLength counted() {
            int closes = rule.indexOf('}', at);
            if (closes < 0) {
                return ONCE;
            }
            String written = rule.substring(at + 1, closes);
            if (!written.matches("\\d+(,\\d*)?")) {
                // Not a count, such as {,5}: the brace is read as a character.
                return ONCE;
            }
            at = closes + 1;
            int comma = written.indexOf(',');
            if (comma < 0) {
                long exactly = number(written);
                return new MatchLength(exactly, exactly);
            }
            long fewest = number(written.substring(0, comma));
            String most = written.substring(comma + 1);
            return new MatchLength(fewest,
                    most.isEmpty() ? plus(fewest, repetitionsWithNoEnd) : number(most));
        }

        // A count longer than a long can hold is BEYOND_COUNTING, so that the expression counts as
        // too long.
        private static long number(String digits) {
            try {
                return Long.parseLong(digits);
            } catch (NumberFormatException longerThanAnyNumber) {
                return BEYOND_COUNTING;
            }
        }

        private MatchLength step(int characters, MatchLength worth) {
            at += characters;
            return worth;
        }
    }
}
