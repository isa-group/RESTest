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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Finds where the keys of a run are in a text, and which mask replaces each stretch found.
 *
 * <p>A key is looked for in every way it could have been written: as it is, the way an address or
 * a web form writes it, the way a JSON document or a web page escapes it. Any piece of a key eight
 * characters or longer is found wherever it is, since an API may break a key in two with something
 * in between, and so is what is left of a key cut off at the very end of a text kept only in part,
 * from four characters. Every stretch is found in the text as given, so a key is never looked for
 * inside the mask that replaces another.
 */
final class KeyFinder {

    // The fewest characters of a key cut off at the end of a text that are taken for it, and the
    // shortest key a run accepts (Secrets.SHORTEST_KEY). A fact about how much of a key is worth
    // anything to somebody, not something a run might want to choose (ADR-0025).
    static final int SHORTEST_HALF_KEY = 4;

    // Long enough that a piece of a key turning up in ordinary text by chance is next to
    // impossible, and short enough that a key broken in two leaves little of itself behind: a
    // safeguard of the same kind as the one above.
    private static final int SHORTEST_PIECE = 8;

    // The number each character of a piece is weighed by, for the hashes of the pieces.
    private static final long BASE = 1_000_003L;

    // BASE to the length of a piece less one: what takes the first character out of a hash.
    private static final long FIRST_WEIGHT = weightOfTheFirst();

    private static final int FOLDED_BITS = 1 << 16;

    private final List<Spelling> spellings;

    private final Map<Long, List<Anchor>> pieces;

    // One bit for each folded hash of a piece, a table small enough to stay in a processor's
    // cache: a window of text whose bit is not set is no piece, and is passed over without a
    // lookup. Nearly every window of a long text is.
    private final long[] mightBeAPiece = new long[FOLDED_BITS / Long.SIZE];

    /** A stretch of a text to replace, from {@code start} to just before {@code end}. */
    record Stretch(int start, int end, String mask) {
    }

    // One way of writing a key, with the mask that replaces it.
    private record Spelling(String text, String mask) {
    }

    // Whole when it is a whole way of writing a key: of two keys, one the beginning of the other,
    // a stretch that is the whole of the shorter is named after the shorter.
    private record Span(int start, int end, String mask, boolean whole) {
    }

    // Where a piece of a key sits in one way of writing it.
    private record Anchor(int spelling, int offset) {
    }

    KeyFinder(Collection<Secret> secrets) {
        Map<String, String> written = new LinkedHashMap<>();
        for (Secret secret : secrets) {
            String value = secret.value();
            for (String spelling : List.of(value,
                    Encoding.percent(value),
                    Encoding.percentInLowerCase(value),
                    Encoding.formStyle(value),
                    Encoding.json(value, false),
                    Encoding.json(value, true),
                    Encoding.jsonEscapingAllPunctuation(value, true),
                    Encoding.jsonEscapingAllPunctuation(value, false),
                    Encoding.html(value, false),
                    Encoding.html(value, true))) {
                written.putIfAbsent(spelling, secret.mask());
            }
        }
        List<Spelling> ordered = new ArrayList<>();
        written.forEach((text, mask) -> ordered.add(new Spelling(text, mask)));
        ordered.sort(Comparator.comparingInt((Spelling spelling) -> spelling.text().length())
                .reversed());
        this.spellings = List.copyOf(ordered);
        Map<Long, List<Anchor>> anchors = new HashMap<>();
        for (int index = 0; index < spellings.size(); index++) {
            String text = spellings.get(index).text();
            for (int offset = 0; offset + SHORTEST_PIECE <= text.length(); offset++) {
                anchors.computeIfAbsent(hashOf(text, offset), ignored -> new ArrayList<>())
                        .add(new Anchor(index, offset));
            }
        }
        anchors.replaceAll((hash, list) -> List.copyOf(list));
        this.pieces = Map.copyOf(anchors);
        for (long hash : pieces.keySet()) {
            int folded = folded(hash);
            mightBeAPiece[folded >>> 6] |= 1L << folded;
        }
    }

    boolean isEmpty() {
        return spellings.isEmpty();
    }

    /**
     * The stretches of the text to replace, in order and without overlap, each with the mask of
     * the key it holds. Stretches found overlapping are one, under the mask of the one that starts
     * first or, from the same place, reaches furthest, a whole key before a piece of one. When the
     * text may end halfway, the beginning of a key it ends with is one too, from
     * {@link #SHORTEST_HALF_KEY} characters.
     */
    List<Stretch> in(String text, boolean mayEndHalfway) {
        if (text.isEmpty() || spellings.isEmpty()) {
            return List.of();
        }
        List<Span> spans = new ArrayList<>();
        for (Spelling spelling : spellings) {
            // A way of writing a key shorter than a piece can only be found whole.
            if (spelling.text().length() >= SHORTEST_PIECE) {
                continue;
            }
            int from = 0;
            int found;
            while ((found = text.indexOf(spelling.text(), from)) >= 0) {
                spans.add(new Span(found, found + spelling.text().length(), spelling.mask(),
                        true));
                from = found + 1;
            }
        }
        piecesOfAKey(text, spans);
        if (mayEndHalfway) {
            halfAKeyAtTheEnd(text, spans).ifPresent(spans::add);
        }
        if (spans.isEmpty()) {
            return List.of();
        }
        spans.sort(Comparator.comparingInt(Span::start)
                .thenComparing(Comparator.comparingInt(Span::end).reversed())
                .thenComparing(span -> !span.whole()));
        List<Stretch> stretches = new ArrayList<>();
        int next = 0;
        while (next < spans.size()) {
            Span first = spans.get(next);
            int end = first.end();
            next++;
            while (next < spans.size() && spans.get(next).start() < end) {
                end = Math.max(end, spans.get(next).end());
                next++;
            }
            stretches.add(new Stretch(first.start(), end, first.mask()));
        }
        return stretches;
    }

    private void piecesOfAKey(String text, List<Span> spans) {
        if (pieces.isEmpty() || text.length() < SHORTEST_PIECE) {
            return;
        }
        int[] lastStart = new int[spellings.size()];
        int[] lastEnd = new int[spellings.size()];
        Arrays.fill(lastStart, -1);
        long hash = hashOf(text, 0);
        for (int at = 0; ; at++) {
            int folded = folded(hash);
            List<Anchor> found = (mightBeAPiece[folded >>> 6] & (1L << folded)) == 0
                    ? null : pieces.get(hash);
            if (found != null) {
                for (Anchor anchor : found) {
                    if (!text.regionMatches(at, spellings.get(anchor.spelling()).text(),
                            anchor.offset(), SHORTEST_PIECE)) {
                        continue;
                    }
                    Span span = stretched(text, at, anchor);
                    if (span.start() != lastStart[anchor.spelling()]
                            || span.end() != lastEnd[anchor.spelling()]) {
                        lastStart[anchor.spelling()] = span.start();
                        lastEnd[anchor.spelling()] = span.end();
                        spans.add(span);
                    }
                }
            }
            if (at + SHORTEST_PIECE >= text.length()) {
                return;
            }
            hash = (hash - text.charAt(at) * FIRST_WEIGHT) * BASE + text.charAt(at + SHORTEST_PIECE);
        }
    }

    private Span stretched(String text, int at, Anchor anchor) {
        Spelling spelling = spellings.get(anchor.spelling());
        String written = spelling.text();
        int start = at;
        int from = anchor.offset();
        while (start > 0 && from > 0 && text.charAt(start - 1) == written.charAt(from - 1)) {
            start--;
            from--;
        }
        int end = at + SHORTEST_PIECE;
        int to = anchor.offset() + SHORTEST_PIECE;
        while (end < text.length() && to < written.length()
                && text.charAt(end) == written.charAt(to)) {
            end++;
            to++;
        }
        return new Span(start, end, spelling.mask(), from == 0 && to == written.length());
    }

    private static int folded(long hash) {
        return (int) (hash ^ (hash >>> 29) ^ (hash >>> 47)) & (FOLDED_BITS - 1);
    }

    private static long hashOf(String text, int from) {
        long hash = 0;
        for (int i = from; i < from + SHORTEST_PIECE; i++) {
            hash = hash * BASE + text.charAt(i);
        }
        return hash;
    }

    private static long weightOfTheFirst() {
        long weight = 1;
        for (int i = 1; i < SHORTEST_PIECE; i++) {
            weight *= BASE;
        }
        return weight;
    }

    // The longest beginning of a key, at least SHORTEST_HALF_KEY long, that the text ends with
    // after the last stretch found: what is left of a key in a text cut short in the middle of it.
    private Optional<Span> halfAKeyAtTheEnd(String text, List<Span> whole) {
        int lastWholeEnd = whole.stream().mapToInt(Span::end).max().orElse(0);
        Span longest = null;
        for (Spelling spelling : spellings) {
            int most = Math.min(spelling.text().length() - 1, text.length() - lastWholeEnd);
            for (int length = most; length >= SHORTEST_HALF_KEY; length--) {
                if (text.endsWith(spelling.text().substring(0, length))) {
                    if (longest == null || length > longest.end() - longest.start()) {
                        longest = new Span(text.length() - length, text.length(), spelling.mask(),
                                false);
                    }
                    break;
                }
            }
        }
        return Optional.ofNullable(longest);
    }
}
