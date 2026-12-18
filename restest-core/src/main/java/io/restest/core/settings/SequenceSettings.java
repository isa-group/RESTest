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
 * Which series of requests a run may send around a thing it creates. {@link SettingKey} says what
 * each one does.
 *
 * <p>A run sends series only if its plan has a strategy for them. With every switch off, that
 * strategy builds ordinary requests.
 */
public record SequenceSettings(
        boolean readAfterDelete,
        boolean deleteTwice,
        boolean writeUnderDeleted,
        boolean putTwice,
        boolean safeGet,
        boolean createTwice) {

    private static final SequenceSettings DEFAULTS =
            new SequenceSettings(true, true, true, true, true, true);

    public static SequenceSettings defaults() {
        return DEFAULTS;
    }

    public boolean anyOn() {
        return readAfterDelete || deleteTwice || writeUnderDeleted || putTwice || safeGet
                || createTwice;
    }

    public static SequenceSettings noneSent() {
        return new SequenceSettings(false, false, false, false, false, false);
    }
}
