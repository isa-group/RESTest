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
package io.restest.report;

import io.restest.core.event.RunEvent;
import io.restest.core.event.RunListener;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Writes the HTML report to the file it is given when the run finishes: the page RESTest carries,
 * with the text of the {@link JsonReport} it wraps inside. It passes every event to that report.
 */
public final class HtmlReport implements RunListener {

    private static final String RUN_PLACEHOLDER = "REPORT_JSON_GOES_HERE";

    private static final char LINE_SEPARATOR = 0x2028;
    private static final char PARAGRAPH_SEPARATOR = 0x2029;

    // The page, split where the run's text goes.
    private record Page(String before, String after) {
    }

    private final JsonReport json;
    private final Path file;
    private final Page page;

    private HtmlReport(JsonReport json, Path file, Page page) {
        this.json = json;
        this.file = file;
        this.page = page;
    }

    /**
     * A report that writes the page to this file when the run finishes.
     *
     * @param json the report the page shows; it hears every event through this one, so subscribed
     *     as well it would hear each twice
     */
    public static HtmlReport around(JsonReport json, Path file) {
        return new HtmlReport(Objects.requireNonNull(json, "json"),
                Objects.requireNonNull(file, "file"), splitTemplate());
    }

    @Override
    public void on(RunEvent event) {
        json.on(event);
        if (event instanceof RunEvent.RunFinished) {
            String run = json.asText().orElseThrow(() -> new IllegalStateException(
                    "the JSON report heard the run finish and wrote nothing"));
            WholeFile.write(file, "the page", out -> {
                out.write(page.before());
                writeForAScript(run, out);
                out.write(page.after());
            });
        }
    }

    /**
     * Writes JSON text for a {@code <script>} element to hold unchanged as JSON. Each {@code <},
     * which JSON allows only inside strings, is written as its JSON escape, so that no
     * {@code </script} quoted from a reply ends the element and no {@code <!--} changes where it
     * ends; so are the line and paragraph separators, which some JavaScript parsers take for line
     * ends.
     */
    static void writeForAScript(String text, Writer out) throws IOException {
        int from = 0;
        for (int at = 0; at < text.length(); at++) {
            String instead = switch (text.charAt(at)) {
                case '<' -> "\\u003c";
                case LINE_SEPARATOR -> "\\u2028";
                case PARAGRAPH_SEPARATOR -> "\\u2029";
                default -> null;
            };
            if (instead != null) {
                out.write(text, from, at - from);
                out.write(instead);
                from = at + 1;
            }
        }
        out.write(text, from, text.length() - from);
    }

    private static Page splitTemplate() {
        String text = template();
        int at = text.indexOf(RUN_PLACEHOLDER);
        if (at < 0 || text.indexOf(RUN_PLACEHOLDER, at + 1) >= 0) {
            throw new IllegalStateException("the page RESTest writes has to say once, and only "
                    + "once, where the run goes");
        }
        return new Page(text.substring(0, at), text.substring(at + RUN_PLACEHOLDER.length()));
    }

    /** The page RESTest carries, read from beside this class, with no run in it. */
    static String template() {
        try (InputStream in = HtmlReport.class.getResourceAsStream("report.html")) {
            if (in == null) {
                throw new IllegalStateException("this RESTest was built without the page it writes");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("the page RESTest writes could not be read", e);
        }
    }
}
