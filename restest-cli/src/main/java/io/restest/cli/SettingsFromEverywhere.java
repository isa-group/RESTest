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
package io.restest.cli;

import io.restest.core.json.JsonException;
import io.restest.core.json.JsonValue;
import io.restest.core.json.YamlText;
import io.restest.core.settings.SettingKey;
import io.restest.core.settings.SettingSource;
import io.restest.core.settings.Settings;
import io.restest.core.settings.SettingsException;
import io.restest.core.settings.SettingsInEffect;
import io.restest.core.settings.WrittenNumber;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Gathers a run's settings and where each value came from. Four sources, each winning over the one
 * before: what RESTest does by default; a file named with {@code --settings}, in YAML, grouped as
 * {@code --print-settings} prints it; the environment, {@code RESTEST_ENGINE_MAX_CONCURRENCY} and
 * the like; {@code --set engine.maxConcurrency=8}, repeated as often as wanted. No file is read
 * unless named, so that a run does the same in every directory. The environment is handed in, as
 * read where the command starts; {@code RESTEST_AUTH} in it holds a key, not a setting, and is
 * not read here.
 */
final class SettingsFromEverywhere {

    // A fact about the format, not a decision: a file of settings has a few dozen lines, and a
    // megabyte is a thousand times more than any real one. A wrong file, a log or a stream that
    // never ends, then costs a sentence rather than the memory.
    private static final int LONGEST_FILE = 1024 * 1024;

    private SettingsFromEverywhere() {
    }

    /**
     * The settings of a run, and where each value came from.
     *
     * @param environment the variables the tool was started with
     * @param typed what was given after {@code --set}, in the order it was typed
     * @throws SettingsException if a name is not a setting, a value is not one it can take, the
     *     file cannot be read, is too large or holds anything but settings, or a {@code --set} is
     *     not {@code group.key=value}
     */
    static SettingsInEffect gather(Optional<Path> file, Map<String, String> environment,
            List<String> typed) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(typed, "typed");

        Map<String, String> values = new LinkedHashMap<>();
        Map<String, SettingSource> sources = new LinkedHashMap<>();
        file.ifPresent(named ->
                take(fromTheFile(named), SettingSource.FILE, values, sources));
        take(fromTheEnvironment(environment), SettingSource.ENVIRONMENT, values, sources);
        take(fromTheCommandLine(typed), SettingSource.COMMAND_LINE, values, sources);
        Settings settings = Settings.from(values);
        markWorkedOut(settings, sources);
        return new SettingsInEffect(settings, sources);
    }

    // A setting nobody gave can still differ from its default, worked out from one that was given:
    // one request in flight also moves where the engine starts. Marked here, where what was given
    // is known, so that a report does not call it a default.
    private static void markWorkedOut(Settings settings, Map<String, SettingSource> sources) {
        SettingKey.all().forEach(key -> {
            if (!sources.containsKey(key.fullName())
                    && !settings.written(key).equals(Settings.defaults().written(key))) {
                sources.put(key.fullName(), SettingSource.WORKED_OUT);
            }
        });
    }

    private static void take(Map<String, String> given, SettingSource source,
            Map<String, String> values, Map<String, SettingSource> sources) {
        given.forEach((key, value) -> {
            values.put(key, value);
            sources.put(key, source);
        });
    }

    // Groups of settings, as --print-settings writes them, or one setting a line, such as
    // engine.maxConcurrency: 8, as someone who knows only --set writes it.
    private static Map<String, String> fromTheFile(Path file) {
        String text;
        try (InputStream stream = Files.newInputStream(file)) {
            // One byte past the bound, so that a file that ends there and one that goes on can be
            // told apart. Not a setting: it would be read out of the file it bounds.
            byte[] read = stream.readNBytes(LONGEST_FILE + 1);
            if (read.length > LONGEST_FILE) {
                throw new SettingsException(file + " is larger than " + LONGEST_FILE + " bytes, "
                        + "which is far larger than any file of settings: a file of settings has a "
                        + "few dozen lines in it, so this is not one");
            }
            text = new String(read, StandardCharsets.UTF_8);
        } catch (IOException cannotRead) {
            throw new SettingsException("the settings in " + file + " could not be read: "
                    + cannotRead.getMessage());
        }
        JsonValue read;
        try {
            read = YamlText.read(text, "the settings in " + file);
        } catch (JsonException notReadable) {
            throw new SettingsException(notReadable.getMessage());
        }
        if (read instanceof JsonValue.JsonNull) {
            // An empty file asks for nothing, which is a thing somebody might genuinely hand over.
            return Map.of();
        }
        if (!(read instanceof JsonValue.JsonObject groups)) {
            throw new SettingsException(file + " does not hold settings: a file of settings is a "
                    + "list of groups, each holding the settings in it, the way "
                    + "'restest run --print-settings' writes one out");
        }
        Map<String, String> values = new LinkedHashMap<>();
        groups.members().forEach((name, held) -> {
            if (held instanceof JsonValue.JsonObject inside) {
                inside.members().forEach((key, value) ->
                        values.put(name + "." + key, written(name + "." + key, value, file)));
            } else {
                values.put(name, written(name, held, file));
            }
        });
        return values;
    }

    // Back to text, which Settings.from reads alike from every source, so that 8 and "8" mean the
    // same. A number goes through WrittenNumber, which refuses one such as 1e999999999 before
    // writing out its thousand million digits.
    private static String written(String key, JsonValue value, Path file) {
        return switch (value) {
            case JsonValue.JsonString text -> text.value();
            case JsonValue.JsonNumber number -> WrittenNumber.written(number.value(),
                    file + ": " + key);
            case JsonValue.JsonBoolean yesOrNo -> String.valueOf(yesOrNo.value());
            case JsonValue.JsonNull ignored -> throw new SettingsException(file + ": " + key
                    + " has no value. Leave the line out to keep what RESTest does by default");
            case JsonValue.JsonArray ignored -> throw new SettingsException(file + ": " + key
                    + " is a list, and no setting takes one");
            case JsonValue.JsonObject ignored -> throw new SettingsException(file + ": " + key
                    + " holds a group of its own, and settings are only ever grouped once");
        };
    }

    // The variable of each setting is looked up, so another RESTEST_ variable, a wrapper's say, is
    // left alone. A blank one counts as not set: a container passes on, empty, what its machine
    // never set.
    private static Map<String, String> fromTheEnvironment(Map<String, String> environment) {
        Map<String, String> values = new LinkedHashMap<>();
        SettingKey.all().forEach(key -> {
            String said = environment.get(key.environmentName());
            if (said != null && !said.isBlank()) {
                values.put(key.fullName(), said);
            }
        });
        return values;
    }

    private static Map<String, String> fromTheCommandLine(List<String> typed) {
        Map<String, String> values = new LinkedHashMap<>();
        for (String said : typed) {
            int equals = said.indexOf('=');
            if (equals < 1) {
                throw new SettingsException("--set takes a setting and the value to give it, "
                        + "written together as engine.maxConcurrency=8, and '" + said
                        + "' is not that");
            }
            values.put(said.substring(0, equals).trim(), said.substring(equals + 1));
        }
        return values;
    }
}
