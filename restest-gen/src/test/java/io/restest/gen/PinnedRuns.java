package io.restest.gen;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

final class PinnedRuns {

    private static final String KEPT_IN = "src/test/resources/io/restest/gen/";

    private PinnedRuns() {
    }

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

    private static boolean blankFrom(List<String> lines, int from) {
        return lines.subList(Math.min(from, lines.size()), lines.size()).stream()
                .allMatch(String::isBlank);
    }

    private static String lineOrEnd(List<String> lines, int at, String reason) {
        return at < lines.size() ? lines.get(at) : "(nothing: " + reason + ")";
    }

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
