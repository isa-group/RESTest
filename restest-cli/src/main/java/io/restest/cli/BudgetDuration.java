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

import io.restest.core.settings.LengthOfTime;
import java.time.Duration;
import picocli.CommandLine.ITypeConverter;

/**
 * Reads what was typed after {@code --budget}: a length of time as {@link LengthOfTime} reads every
 * one RESTest accepts, such as {@code 30s}, {@code 5m} or {@code 500ms}, and greater than zero.
 */
final class BudgetDuration implements ITypeConverter<Duration> {

    @Override
    public Duration convert(String value) {
        return parse(value);
    }

    /**
     * The length of time {@code value} describes.
     *
     * @throws IllegalArgumentException if it is not a length of time, or not one greater than zero
     */
    static Duration parse(String value) {
        Duration parsed = LengthOfTime.parse(value);
        if (parsed.isZero() || parsed.isNegative()) {
            throw new IllegalArgumentException("a budget of '" + value + "' would end the run "
                    + "before it sent anything; give a length of time greater than zero, such as "
                    + "30s");
        }
        return parsed;
    }
}
