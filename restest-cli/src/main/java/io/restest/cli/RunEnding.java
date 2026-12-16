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

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * How a run ended, and the lines that say so under its summary.
 *
 * @param exitCode what {@code ExitCode.of} answered for {@code outcome} and {@code ours}; only with
 *     {@link ExitCode#NOTHING_TO_TEST} do the lines say why nothing was tested
 * @param runKept whether {@code --store} kept the run in its directory
 * @param repliesRepeatingAKey how many replies held a key the run was handed
 * @param hidingKeys gives a text with every key the run was handed hidden
 * @param stoppedAfter how far into the run it was stopped from outside, when it was
 * @param refusedLap the line about an opening lap the API refused, when it did
 */
record RunEnding(int exitCode, RunLoop.Outcome outcome, String address, RunDirectory directory,
        List<RunDirectory.ReportFile> reports, Duration budget, Duration interruptGrace,
        boolean runKept, OurOwnFailures ours, long repliesRepeatingAKey,
        UnaryOperator<String> hidingKeys, Optional<Duration> stoppedAfter,
        Optional<String> refusedLap) {

    RunEnding {
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(address, "address");
        Objects.requireNonNull(directory, "directory");
        reports = List.copyOf(reports);
        Objects.requireNonNull(budget, "budget");
        Objects.requireNonNull(interruptGrace, "interruptGrace");
        Objects.requireNonNull(ours, "ours");
        Objects.requireNonNull(hidingKeys, "hidingKeys");
        Objects.requireNonNull(stoppedAfter, "stoppedAfter");
        Objects.requireNonNull(refusedLap, "refusedLap");
    }

    /**
     * What failed in RESTest while it judged the replies and reported them. A listener that failed
     * may have left its file unwritten; a rule that failed leaves the files complete.
     *
     * @param listenerFailures how many times a listener threw
     * @param ruleFailures how many times a rule threw: one that throws on every reply counts once
     *     per reply
     * @param rulesThatFailed how many rules {@code ruleFailures} counts
     * @param eventsNeverHeard how many events never reached the listeners
     */
    record OurOwnFailures(long listenerFailures, long ruleFailures, long rulesThatFailed,
            long eventsNeverHeard) {

        boolean theFilesAreSound() {
            return listenerFailures == 0 && eventsNeverHeard == 0;
        }

        /** Adds up the failures of listeners and of rules, which the exit code treats alike. */
        ExitCode.OurSide forTheExitCode(long keptWithoutTheirDetails) {
            return new ExitCode.OurSide(listenerFailures + ruleFailures, eventsNeverHeard,
                    keptWithoutTheirDetails);
        }
    }

    /** Prints the lines; the caller flushes {@code terminal}. */
    void print(Terminal terminal) {
        // First: the rest is what the run found until it was stopped.
        stoppedAfter.ifPresent(after -> terminal.err().println("restest: the run was stopped from "
                + "outside after " + DurationText.secondsWithOneDecimal(after) + " of its "
                + DurationText.wholeSecondsOrMillis(budget) + " budget; what is reported above, "
                + "and in report.json, is what it found until then"));
        refusedLap.ifPresent(terminal.err()::println);
        sayWhatIsMissing(terminal);
        sayWhatToDoubt(terminal);
        if (!ours.theFilesAreSound()) {
            return;
        }
        sayWhatWasWritten(terminal.out());
        if (exitCode == ExitCode.NOTHING_TO_TEST) {
            sayWhyNothingWasTested(terminal.err());
        }
    }

    private void sayWhatIsMissing(Terminal terminal) {
        PrintWriter err = terminal.err();
        long notBuilt = outcome.notGenerated() + outcome.notAssembled();
        if (notBuilt > 0) {
            terminal.out().println(notBuilt + " test case(s) could not be built and were skipped");
        }
        if (outcome.stillOwed() > 0 && stoppedAfter.isPresent()) {
            err.println("restest: " + outcome.stillOwed() + " request(s) were still unanswered "
                    + "when the run stopped waiting for them, at most "
                    + DurationText.wholeSecondsOrMillis(interruptGrace)
                    + " after it was stopped (schedule.interruptGrace), so they are missing "
                    + "from what is reported above");
        } else if (outcome.stillOwed() > 0) {
            err.println("restest: " + outcome.stillOwed() + " request(s) were never answered "
                    + "and the run stopped waiting for them, so they are missing from what is "
                    + "reported above");
        }
        if (outcome.lost() > 0) {
            // Refused, reset, timed out or never sent. When nothing at all was answered, these say
            // something about the address, beside what RESTest did wrong.
            long unansweredByTheApi = outcome.sent() - outcome.answered() - outcome.lost()
                    - outcome.stillOwed();
            err.println("restest: " + outcome.lost() + " request(s) were lost by RESTest "
                    + "itself, on their way to the API or back, and are missing from what is "
                    + "reported above; this is a fault of RESTest rather than of the API"
                    + (outcome.nothingAnswered() ? ". Not one request was answered, and a run "
                            + "stops sending, at the end of the round it is in, once as many "
                            + "as can be in flight have gone unanswered" : "")
                    + (outcome.nothingAnswered() && unansweredByTheApi > 0
                            ? "; the other " + unansweredByTheApi + " ended without an answer "
                                    + "- refused, reset, timed out, or never sent at all - so "
                                    + "check " + address + " as well"
                            : "")
                    + (outcome.firstLoss().isPresent() ? ". The first went wrong like this:"
                            : ""));
            outcome.firstLoss().ifPresent(failure -> printFailure(failure, err));
        }
    }

    private void sayWhatToDoubt(Terminal terminal) {
        if (repliesRepeatingAKey > 0) {
            terminal.out().println(repliesRepeatingAKey
                    + (repliesRepeatingAKey == 1 ? " reply" : " replies")
                    + " repeated a key back; it is hidden there too, and the check of replies "
                    + "against the document passes over whatever the hiding changed");
        }
        // Said whatever the listeners did: a run can break both ways at once.
        if (ours.rulesThatFailed() > 0) {
            terminal.err().println("restest: " + ours.rulesThatFailed() + " rule(s) failed, "
                    + ours.ruleFailures() + " time(s) in all, so some replies were judged by fewer "
                    + "rules than the rest and finding nothing wrong with them means less than it "
                    + "should");
        }
        if (!ours.theFilesAreSound()) {
            terminal.err().println("restest: " + ours.listenerFailures() + " listener(s) failed "
                    + "and " + ours.eventsNeverHeard() + " event(s) never arrived, so what is "
                    + "printed above may be incomplete and the files may not have been written");
        }
    }

    private void sayWhatWasWritten(PrintWriter out) {
        for (RunDirectory.ReportFile report : reports) {
            Path file = directory.fileOf(report);
            out.println(report.word() + " written to " + file + sizeOf(file));
        }
        if (runKept) {
            out.println("run stored in " + directory.runFile() + sizeOf(directory.runFile()));
        } else {
            out.println("the run itself was not kept; pass --store to keep every request and "
                    + "reply");
        }
        if (directory.replacedAKeptRun()) {
            out.println("a run kept in " + directory.path() + " by an earlier command was "
                    + "replaced");
        }
    }

    private void sayWhyNothingWasTested(PrintWriter err) {
        if (outcome.nothingCouldBeBuilt()) {
            err.println("restest: none of the " + outcome.notGenerated() + " + "
                    + outcome.notAssembled() + " test case(s) this document produced could be "
                    + "turned into a request that could be sent, so nothing was tested");
        } else if (outcome.sent() == 0) {
            err.println("restest: the budget of " + DurationText.wholeSecondsOrMillis(budget)
                    + " ran out before a single request could be sent - reading the document and "
                    + "starting up takes a moment, and it is paid out of the budget. Give the run "
                    + "more time.");
        } else {
            // An API that waits on something that does not answer, and a listener that does not
            // speak HTTP, both take a request and never reply: said beside the address.
            long satOn = outcome.noReplyInTime();
            err.println("restest: nothing at " + address + " answered any of the " + outcome.sent()
                    + " requests, so the API was never actually tested"
                    + (satOn == 0 ? ". Check the address, and that it is running."
                            : "; " + satOn + " of them were sent on an open connection that never "
                                    + "got a reply, which is what an API does that waits on "
                                    + "something that does not answer, and also what something "
                                    + "listening there that does not speak HTTP does. Check what "
                                    + "is listening at the address; an API that is only slow can "
                                    + "be given longer with --set engine.readTimeout=2m."));
        }
    }

    private void printFailure(Throwable failure, PrintWriter err) {
        try {
            StringWriter trace = new StringWriter();
            failure.printStackTrace(new PrintWriter(trace));
            err.print(hidingKeys.apply(trace.toString()));
            err.flush();
        } catch (Throwable whileSayingSo) {
            // Out of memory, for one. The caller has already introduced the failure, so its class,
            // which holds no key, is still printed.
            try {
                err.println(failure.getClass().getName() + " (the rest of it could not be "
                        + "written out)");
            } catch (Throwable stillNot) {
                // Nothing is left to say it with, and the run still has to say what it wrote.
            }
        }
    }

    private static String sizeOf(Path file) {
        long bytes;
        try {
            bytes = Files.size(file);
        } catch (IOException cannotTell) {
            // A file that cannot be measured is still named.
            return "";
        }
        if (bytes < 1024) {
            return " (" + bytes + " bytes)";
        }
        String[] units = {"KiB", "MiB", "GiB", "TiB"};
        double size = bytes / 1024.0;
        int unit = 0;
        while (size >= 1024 && unit < units.length - 1) {
            size /= 1024;
            unit++;
        }
        return String.format(Locale.ROOT, " (%.1f %s)", size, units[unit]);
    }
}
