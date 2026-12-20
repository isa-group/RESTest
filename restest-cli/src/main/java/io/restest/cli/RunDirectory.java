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

import io.restest.core.settings.Settings;
import io.restest.report.JsonReport;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * The output directory of a run, once prepared for it, and the names of the files a run writes
 * there.
 *
 * @param path the directory, as it was given with {@code --out}
 * @param replacedAKeptRun whether preparing it removed a run kept there by an earlier command
 */
record RunDirectory(Path path, boolean replacedAKeptRun) {

    /**
     * A file one of the reports writes into the run's directory, and the word the run calls it by
     * when it says where it went: "report written to", "page written to".
     */
    record ReportFile(String word, String name) {
    }

    static final ReportFile THE_REPORT = new ReportFile("report", "report.json");
    static final ReportFile THE_PAGE = new ReportFile("page", "report.html");

    private static final String RUN_FILE = "run.sqlite";
    private static final String RUN_FILE_WAL = RUN_FILE + "-wal";

    // Removed before every run, the kept run included: one run's store beside another's report
    // reads as one run. Nothing else in the directory is touched. A new kind of report joins this
    // list, or an earlier run's file would be read as part of the next.
    private static final List<String> FILES_A_RUN_WRITES = Stream.concat(
            // A fresh store beside an earlier run's working files may not open.
            Stream.of(RUN_FILE, RUN_FILE_WAL, RUN_FILE + "-shm"),
            Stream.of(THE_REPORT, THE_PAGE).flatMap(report -> Stream.of(report.name(),
                    JsonReport.whileBeingWritten(Path.of(report.name())).toString())))
            .toList();

    RunDirectory {
        Objects.requireNonNull(path, "path");
    }

    /**
     * Makes the directory and removes from it the files an earlier run wrote, and nothing else.
     *
     * @throws IOException when the directory cannot be made, written to or cleared, with a message
     *     that names it and says to choose another with {@code --out}, and what failed as its cause
     */
    static RunDirectory prepare(Path directory) throws IOException {
        boolean replacedAKeptRun = false;
        try {
            Files.createDirectories(directory);
            if (!Files.isWritable(directory)) {
                // Asked now: found later, it would surface as RESTest failing (exit code 4) with a
                // stack trace, rather than as a run that cannot start (exit code 3).
                throw new IOException("the directory is there but cannot be written to");
            }
            for (String leftOver : FILES_A_RUN_WRITES) {
                if (Files.deleteIfExists(directory.resolve(leftOver))
                        && leftOver.equals(RUN_FILE)) {
                    replacedAKeptRun = true;
                }
            }
        } catch (IOException cannotBeUsed) {
            throw new IOException("nothing can be written to " + directory + " ("
                    + cannotBeUsed.getMessage() + "); choose somewhere else with --out",
                    cannotBeUsed);
        }
        return new RunDirectory(directory, replacedAKeptRun);
    }

    /** The files this run's reports write: report.json, and the page unless it was turned off. */
    static List<ReportFile> reportsOf(Settings settings) {
        return settings.report().html() ? List.of(THE_REPORT, THE_PAGE) : List.of(THE_REPORT);
    }

    /**
     * What a run stopped from outside has not finished in {@code directory}, one clause each: every
     * report not yet given its name, which it is given only once written whole, and, for a run
     * being kept, a store that was not closed. Takes the path, not a {@code RunDirectory}: the stop
     * is heard on another thread, possibly while the directory is still being prepared.
     */
    static List<String> unfinishedOutputs(Path directory, List<ReportFile> reports, boolean kept) {
        List<String> missing = new ArrayList<>();
        for (ReportFile report : reports) {
            if (!Files.exists(directory.resolve(report.name()))) {
                missing.add(report.name() + " was not written");
            }
        }
        if (kept && Files.exists(directory.resolve(RUN_FILE_WAL))) {
            missing.add(RUN_FILE + " was not closed, so the last interactions it had not yet "
                    + "saved are lost, and some of what it did save is in " + RUN_FILE_WAL
                    + " beside it: keep the three files together");
        }
        return missing;
    }

    Path fileOf(ReportFile report) {
        return path.resolve(report.name());
    }

    Path runFile() {
        return path.resolve(RUN_FILE);
    }
}
