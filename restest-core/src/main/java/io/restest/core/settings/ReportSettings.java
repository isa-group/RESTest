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
 * How much the reports of a run quote of what it found, and whether they include
 * {@code report.html}. {@link SettingKey} says what each setting does.
 *
 * <p>What a limit leaves out is still counted. Of the {@code faultsShownOnTheConsole} faults
 * printed, at most {@code warningsShownOnTheConsole} are warnings. A fault is written up in the
 * file only if {@code writeUpsPerOperationAndKind} and {@code writeUpsInTotal} both allow it.
 */
public record ReportSettings(
        int writeUpsPerOperationAndKind,
        int writeUpsInTotal,
        long mostBodyBytesKept,
        int faultsShownOnTheConsole,
        int warningsShownOnTheConsole,
        int skippedOperationsShownOnTheConsole,
        int detailsShownPerFault,
        int commonestStatusCodesListed,
        int timelineIntervals,
        boolean html) {

    private static final int MOST_TIMELINE_INTERVALS = 10_000;

    private static final ReportSettings DEFAULTS =
            new ReportSettings(5, 1_000, 24L * 1024, 50, 10, 5, 10, 10, 60, true);

    public ReportSettings {
        checkNotNegative(writeUpsPerOperationAndKind, "writeUpsPerOperationAndKind");
        checkNotNegative(writeUpsInTotal, "writeUpsInTotal");
        checkNotNegative(faultsShownOnTheConsole, "faultsShownOnTheConsole");
        checkNotNegative(warningsShownOnTheConsole, "warningsShownOnTheConsole");
        checkNotNegative(skippedOperationsShownOnTheConsole, "skippedOperationsShownOnTheConsole");
        checkNotNegative(detailsShownPerFault, "detailsShownPerFault");
        checkNotNegative(commonestStatusCodesListed, "commonestStatusCodesListed");
        if (timelineIntervals < 1 || timelineIntervals > MOST_TIMELINE_INTERVALS) {
            throw new IllegalArgumentException("timelineIntervals must be at least 1, since the "
                    + "run's time is always there to be shown, and at most "
                    + MOST_TIMELINE_INTERVALS + ", or the report fills with empty slices: "
                    + timelineIntervals);
        }
        if (mostBodyBytesKept < 0) {
            throw new IllegalArgumentException("mostBodyBytesKept cannot be negative; zero quotes "
                    + "no bodies at all, which is the least this can do: " + mostBodyBytesKept);
        }
    }

    private static void checkNotNegative(int value, String what) {
        if (value < 0) {
            throw new IllegalArgumentException(what + " cannot be negative; zero writes none of "
                    + "them out, which is the least this can do: " + value);
        }
    }

    public static ReportSettings defaults() {
        return DEFAULTS;
    }
}
