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

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Refuses a number too long to write out. {@code 1e999999999} takes eleven characters to type and a
 * thousand million to write in a report or a request.
 */
public final class WrittenNumber {

    /** The most that {@link #tooLongToWrite} allows. */
    public static final int LONGEST = 1_000;

    private WrittenNumber() {
    }

    /**
     * Whether the digits of a number, plus the places its decimal point moves, are more than
     * {@link #LONGEST}. Answered without writing it out, which could fill the memory.
     */
    public static boolean tooLongToWrite(BigDecimal value) {
        Objects.requireNonNull(value, "value");
        return (long) value.precision() + Math.abs((long) value.scale()) > LONGEST;
    }

    /**
     * The number without an exponent.
     *
     * @param what names the number in the refusal
     * @throws SettingsException if {@link #tooLongToWrite} is true
     */
    public static String written(BigDecimal value, String what) {
        if (tooLongToWrite(value)) {
            throw new SettingsException(what + " takes more than " + LONGEST + " characters to "
                    + "write down, which is longer than anything a request could carry");
        }
        return value.toPlainString();
    }
}
