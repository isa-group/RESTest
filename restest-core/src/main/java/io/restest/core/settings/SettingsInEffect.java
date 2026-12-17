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
package io.restest.core.settings;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The settings of a run and where the value of each came from, for {@code --print-settings} and
 * {@code report.json}.
 *
 * @param sources by the name of the setting, such as {@code engine.maxConcurrency}. One that is
 *     missing counts as {@link SettingSource#DEFAULT}
 */
public record SettingsInEffect(Settings settings, Map<String, SettingSource> sources) {

    private static final int SOURCE_COLUMN = 30;

    public SettingsInEffect {
        Objects.requireNonNull(settings, "settings");
        sources = Map.copyOf(Objects.requireNonNull(sources, "sources"));
    }

    /** Reports every value as {@link SettingSource#DEFAULT}, whatever it is. */
    public static SettingsInEffect of(Settings settings) {
        return new SettingsInEffect(settings, Map.of());
    }

    public SettingSource sourceOf(SettingKey key) {
        Objects.requireNonNull(key, "key");
        return sources.getOrDefault(key.fullName(), SettingSource.DEFAULT);
    }

    /** One row for each setting, in the order of {@link SettingKey#all()}. */
    public List<Row> rows() {
        List<Row> rows = new ArrayList<>();
        SettingKey.all().forEach(key ->
                rows.add(new Row(key, settings.written(key), sourceOf(key))));
        return List.copyOf(rows);
    }

    /** One setting, as {@code --print-settings} and {@code report.json} state it. */
    public record Row(SettingKey key, String value, SettingSource source) {

        public Row {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(source, "source");
        }
    }

    /**
     * The text of a file for {@code --settings}, ending in a line break: every setting, with what
     * it does and where its value came from.
     */
    public String asAFile() {
        StringBuilder written = new StringBuilder("""
                # The settings this run uses, and where each of its values came from.
                #
                # Save this, change a line, and hand it back with --settings <file>. The same
                # values can be given as --set engine.maxConcurrency=8 on the command line, or as
                # RESTEST_ENGINE_MAX_CONCURRENCY=8 in the environment. What is typed on the command
                # line wins over the environment, which wins over a file, which wins over what
                # RESTest does when nobody has said otherwise.
                #
                # These are settings of the tool. Where a run's values come from, and which
                # operations it may touch, is a plan instead: --print-campaign writes one out.
                #
                # A setting written as a comment, such as "# callTimeout", follows others until
                # somebody gives it: change one of those and it moves with them. Take away the #
                # in front of its name to fix it at that value instead.
                """);
        Map<String, List<Row>> byGroup = new LinkedHashMap<>();
        rows().forEach(row ->
                byGroup.computeIfAbsent(row.key().group(), group -> new ArrayList<>()).add(row));
        byGroup.forEach((group, rows) -> {
            written.append('\n').append(group).append(":\n");
            rows.forEach(row -> {
                written.append("  # ").append(row.key().meaning()).append('\n');
                String stated = (isWrittenAsComment(row) ? "  # " : "  ") + row.key().name() + ": "
                        + yamlValue(row);
                written.append(stated);
                written.append(" ".repeat(Math.max(1, SOURCE_COLUMN - stated.length())));
                written.append("# ").append(row.source().written()).append('\n');
            });
        });
        return written.toString();
    }

    private boolean isWrittenAsComment(Row row) {
        if (!Settings.followsOthers(row.key()) || (row.source() != SettingSource.DEFAULT
                && row.source() != SettingSource.WORKED_OUT)) {
            return false;
        }
        // Leaving the setting out has to give its value now: a program can have given it another.
        Map<String, String> others = new LinkedHashMap<>();
        rows().stream().filter(other -> !other.key().equals(row.key()))
                .forEach(other -> others.put(other.key().fullName(), other.value()));
        try {
            return Settings.from(others).written(row.key()).equals(row.value());
        } catch (SettingsException notOnItsOwn) {
            return false;
        }
    }

    // What YAML does not count as printable, control characters apart: a reader refuses it.
    private static boolean notPrintable(int codePoint) {
        return (codePoint >= 0xD800 && codePoint <= 0xDFFF)
                || codePoint == 0xFFFE || codePoint == 0xFFFF;
    }

    private static String yamlValue(Row row) {
        return switch (row.key().kind()) {
            case TEXT, LENGTH_OF_TIME -> "\"" + escaped(row.value()) + "\"";
            case WHOLE_NUMBER, NUMBER, YES_OR_NO -> row.value();
        };
    }

    // For a YAML scalar in double quotes, where a line break as it is would be read as a space.
    private static String escaped(String value) {
        StringBuilder written = new StringBuilder(value.length() + 2);
        value.codePoints().forEach(codePoint -> {
            switch (codePoint) {
                case '\\' -> written.append("\\\\");
                case '"' -> written.append("\\\"");
                case '\n' -> written.append("\\n");
                case '\r' -> written.append("\\r");
                case '\t' -> written.append("\\t");
                default -> {
                    if (Character.isISOControl(codePoint)) {
                        written.append(String.format("\\x%02x", codePoint));
                    } else if (notPrintable(codePoint)) {
                        written.append(String.format("\\u%04x", codePoint));
                    } else {
                        written.appendCodePoint(codePoint);
                    }
                }
            }
        });
        return written.toString();
    }
}
