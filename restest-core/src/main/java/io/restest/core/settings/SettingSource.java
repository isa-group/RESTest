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

/**
 * Where the value of a setting came from. The constants go from the weakest source to the
 * strongest, and a caller may compare them by that order.
 */
public enum SettingSource {

    DEFAULT("default"),

    /**
     * Nobody gave the value, and it is not the default, because it follows one that somebody gave.
     */
    WORKED_OUT("worked out"),

    FILE("file"),

    ENVIRONMENT("environment"),

    COMMAND_LINE("command line");

    private final String written;

    SettingSource(String written) {
        this.written = written;
    }

    /** The word that {@code --print-settings} and {@code report.json} write for it. */
    public String written() {
        return written;
    }
}
