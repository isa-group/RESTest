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
package io.restest.core.oracle;

/**
 * How sure RESTest is that the API itself needs fixing, for a kind of fault: an error or a warning.
 * {@link FaultReading} decides it for each kind, a report writes it beside every fault, and how a
 * run ends depends on it.
 */
public enum Severity {

    /**
     * The API failed at its job, such as by falling over, never answering, or accepting what its
     * document forbids. A run that finds one fails.
     */
    ERROR("error"),

    /**
     * The API answered something its document does not describe, and the document may be what is
     * out of date. A run that finds only these succeeds, unless {@code checks.failOnWarnings} is
     * on.
     */
    WARNING("warning");

    private final String word;

    Severity(String word) {
        this.word = word;
    }

    /** The word the screen and the report file write for it: {@code error} or {@code warning}. */
    public String word() {
        return word;
    }
}
