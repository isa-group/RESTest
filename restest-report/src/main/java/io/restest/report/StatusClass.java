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

import io.restest.core.execution.Interaction;

/**
 * The class of a status code, such as {@code 2xx}, or {@link #NO_REPLY} for an attempt with no
 * status code: the key of every count by class in the reports.
 */
final class StatusClass {

    static final String NO_REPLY = "noReply";

    private StatusClass() {
    }

    /** The class of a status code: {@code 2xx} for 201, {@code 9xx} for 999. */
    static String of(int status) {
        return (status / 100) + "xx";
    }

    /** The class of an attempt's status code, or {@link #NO_REPLY} when it got none. */
    static String of(Interaction interaction) {
        return interaction.statusCode().map(StatusClass::of).orElse(NO_REPLY);
    }
}
