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
 * Which checks a run makes on the outcome of each request. {@link SettingKey} says what each one
 * reports. A check switched off is not made at all.
 *
 * <p>{@code failOnWarnings} is not a check: with it, a run that found warnings exits with 1, as one
 * that found errors does.
 */
public record CheckSettings(boolean internalServerError, boolean otherServerError,
        boolean replyOffSchema, boolean notImplemented, boolean invalidDataAccepted,
        boolean noReplyInTime, boolean undeclaredStatusCode, boolean undeclaredContentType,
        boolean failOnWarnings) {

    private static final CheckSettings DEFAULTS =
            new CheckSettings(true, true, true, true, true, true, true, true, false);

    public static CheckSettings defaults() {
        return DEFAULTS;
    }
}
