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

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * The requests of a run started from a fixed number, kept in a file, and the comparison of a new
 * run with them.
 *
 * <p>The same starting number must give the same requests, so that a run that found a fault in an
 * API can be repeated. A test that pins a run writes one line per request it sent and compares the
 * lines with the file kept beside it. When they differ, what the run produced is written beside
 * the other output of the build. A change made on purpose is then accepted by copying that file
 * over the kept one, and the difference is reviewed with it. {@link RunOrderTest} and
 * {@link SeededRunsTest} pin runs this way.
 *
 * <p>There are two ways to compare. A new test uses {@link #assertSameAsKept}, which names the
 * first line that differs. {@link #expected} stays for {@link RunOrderTest}, which compares the
 * whole text and keeps the failure message it always had.
 */
final class PinnedRuns {

    /** Where the kept files are, from the folder of this module. */
    private static final String KEPT_IN = "src/test/resources/io/restest/gen/";

    private PinnedRuns() {
    }

    /**
     * What the kept file holds. When the run produced something else, what it produced is written
     * under {@code target/} first.
     *
     * @param file the name of the kept file, beside the tests of this package
     * @param produced what the run produced, one line per request
     * @return the text of the kept file, or a sentence saying there is none and where the
     *     requests of this run are
     */
    static String expected(String file, List<String> produced) throws IOException {
        String text = String.join("\n", produced) + "\n";
        String kept = kept(file);
        if (!text.equals(kept)) {
            writtenUnderTarget(file, text);
        }
        return kept == null
                ? "(no pinned file; this run's is in " + underTarget(file).toAbsolutePath() + ")"
                : kept;
    }

    /**
     * Fails unless the run produced exactly what the kept file holds, naming the first line that
     * differs and where what the run produced was written.
     *
     * @param file the name of the kept file, beside the tests of this package
     * @param produced what the run produced, one line per request
     */
    static void assertSameAsKept(String file, List<String> produced) throws IOException {
        String kept = kept(file);
        String text = String.join("\n", produced) + "\n";
        if (text.equals(kept)) {
            return;
        }
        Path written = writtenUnderTarget(file, text).toAbsolutePath();
        if (kept == null) {
            throw new AssertionError("There is no pinned file " + file + ". The requests of this "
                    + "run are in " + written + "; copy it to " + KEPT_IN + " to pin them.");
        }
        List<String> lines = kept.lines().toList();
        int line = 0;
        while (line < lines.size() && line < produced.size()
                && lines.get(line).equals(produced.get(line))) {
            line++;
        }
        if (blankFrom(lines, line) && blankFrom(produced, line)) {
            throw new AssertionError(String.join(System.lineSeparator(),
                    file + " holds every line the run sent, and differs only at its end: a final "
                            + "newline or blank lines.",
                    "The whole run is in " + written + ". Copy it to " + KEPT_IN + "."));
        }
        throw new AssertionError(String.join(System.lineSeparator(),
                "Line " + (line + 1) + " of " + file + " differs from what the run sent.",
                "  pinned: " + lineOrEnd(lines, line, "the file ends before this line"),
                "  sent:   " + lineOrEnd(produced, line, "the run ended before this line"),
                "The whole run is in " + written + ". If the change is meant, copy it to "
                        + KEPT_IN + " and review the difference."));
    }

    /** Whether every line from this one on is blank, or there is none. */
    private static boolean blankFrom(List<String> lines, int from) {
        return lines.subList(Math.min(from, lines.size()), lines.size()).stream()
                .allMatch(String::isBlank);
    }

    private static String lineOrEnd(List<String> lines, int at, String nothing) {
        return at < lines.size() ? lines.get(at) : "(nothing: " + nothing + ")";
    }

    /** The text of the kept file, or {@code null} when there is none. */
    private static String kept(String file) throws IOException {
        try (InputStream in = PinnedRuns.class.getResourceAsStream(file)) {
            return in == null
                    ? null
                    : new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
    }

    private static Path writtenUnderTarget(String file, String text) throws IOException {
        Path written = underTarget(file);
        Files.createDirectories(written.getParent());
        Files.writeString(written, text, StandardCharsets.UTF_8);
        return written;
    }

    private static Path underTarget(String file) {
        return Path.of("target", file);
    }
}
