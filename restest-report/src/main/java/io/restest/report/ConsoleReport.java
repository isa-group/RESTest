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

import io.restest.core.event.RunEvent;
import io.restest.core.event.Waited;
import io.restest.core.event.RunListener;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.InteractionOutcome;
import io.restest.core.oracle.FaultCategory;
import io.restest.core.oracle.FaultReading;
import io.restest.core.oracle.Finding;
import io.restest.core.oracle.Severity;
import io.restest.core.settings.CheckSettings;
import io.restest.core.settings.ReportSettings;
import java.io.Flushable;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Locale;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Prints a run on the console: its first line with the introduction it is given, each fault as it
 * is found, and a summary when the run finishes.
 *
 * <p>A fault is printed as its severity, title and code; the operation, request and answer; what is
 * wrong, with its details; for a later step of a series, that the command sends it alone; and the
 * {@code curl} command. The summary counts the requests, how they ended and how many pushed,
 * changed an accepted request or were steps of series; then the errors and the warnings, the
 * replies not checked, the operations not tested and the dictionaries not read. It writes only to
 * the {@link Appendable} it is given, and flushes it, when it is {@link Flushable}, after the first
 * lines, each fault and the summary.
 */
public final class ConsoleReport implements RunListener {

    // The width of the severity word, so that every title starts in one column.
    private static final int SEVERITY_COLUMN = 9;

    private static final String INDENT = " ".repeat(SEVERITY_COLUMN);

    private final Appendable out;
    private final ServerErrors serverErrors = new ServerErrors();
    private final Phases phases = new Phases();
    private final NotChecked notChecked = new NotChecked();
    private final ReplyTally replies = new ReplyTally();
    private final FaultTally faults = new FaultTally();
    private int faultsPrinted;
    private int warningsPrinted;
    private final Set<String> stoppedPrinting = new LinkedHashSet<>();
    private final int faultsShown;
    private final int warningsShown;
    private final boolean warningsFail;
    private final List<RunEvent.OperationSkipped> skipped = new ArrayList<>();
    private final List<RunEvent.DictionaryRefused> refusedDictionaries = new ArrayList<>();
    private final int skippedShown;
    private final int detailsShown;
    private final String introduction;

    private ConsoleReport(Appendable out, ReportSettings settings, CheckSettings checks,
            String introduction) {
        this.out = Objects.requireNonNull(out, "out");
        this.introduction = Objects.requireNonNull(introduction, "introduction");
        this.faultsShown = settings.faultsShownOnTheConsole();
        this.warningsShown = settings.warningsShownOnTheConsole();
        this.warningsFail = checks.failOnWarnings();
        this.skippedShown = settings.skippedOperationsShownOnTheConsole();
        this.detailsShown = settings.detailsShownPerFault();
    }

    /** A report with the settings RESTest ships. */
    public static ConsoleReport to(Appendable out) {
        return new ConsoleReport(out, ReportSettings.defaults(), CheckSettings.defaults(), "");
    }

    /**
     * A report that prints at most {@link ReportSettings#faultsShownOnTheConsole()} faults, of
     * which at most {@link ReportSettings#warningsShownOnTheConsole()} warnings, and says once when
     * it stops printing each; the summary counts every fault. The settings also limit the details
     * printed under a fault and the operations not tested named in the summary.
     */
    public static ConsoleReport to(Appendable out, ReportSettings settings) {
        return to(out, settings, CheckSettings.defaults(), "");
    }

    /**
     * The same, with the checks of the run and the lines the command prints before it begins.
     *
     * <p>The introduction is printed as given under the run's first line, ending in a line break if
     * it has none: the command hands it over, since lines it printed itself could land among this
     * report's in either order. Whether warnings fail the run decides what the summary says of the
     * warnings.
     *
     * @param introduction the lines to print under the first one; empty for none
     */
    public static ConsoleReport to(Appendable out, ReportSettings settings, CheckSettings checks,
            String introduction) {
        return new ConsoleReport(out, Objects.requireNonNull(settings, "settings"),
                Objects.requireNonNull(checks, "checks"), introduction);
    }

    /** How many errors the run found, printed or not. */
    public int errors() {
        return faults.count(Severity.ERROR);
    }

    /** How many warnings the run found, printed or not. */
    public int warnings() {
        return faults.count(Severity.WARNING);
    }

    @Override
    public void on(RunEvent event) {
        phases.on(event);
        switch (event) {
            case RunEvent.RunStarted started -> {
                printHeading(started);
                flushOutput();
            }
            case RunEvent.OperationSkipped skip -> {
                // Named in the summary, after the faults found, which it qualifies.
                skipped.add(skip);
            }
            case RunEvent.DictionaryRead ignored -> {
            }
            case RunEvent.DocumentRead ignored -> {
                // The command's introduction says what the document holds.
            }
            case RunEvent.OperationSetAside ignored -> {
                // The command's introduction counts these.
            }
            case RunEvent.DictionaryRefused refused -> {
                // Named again in the summary: the command's warning at the start is easy to miss.
                refusedDictionaries.add(refused);
            }
            case RunEvent.InteractionCompleted completed -> {
                replies.note(completed.interaction());
                serverErrors.note(completed.interaction());
            }
            case RunEvent.FaultFound found -> {
                // Counted whether or not the console still has room to print it.
                FaultTally.KindFound kind = faults.note(found.finding());
                printFault(found.finding(), kind);
                flushOutput();
            }
            case RunEvent.ReplyNotJudged notJudged -> {
                // Counted for the summary: a line per reply would bury the faults.
                notChecked.note(notJudged);
            }
            case RunEvent.RunFinished finished -> {
                summarise(finished);
                flushOutput();
            }
            case RunEvent.TestCasePlanned ignored -> {
                // Counted by phases, above, for the summary.
            }
            case RunEvent.PhaseStarted ignored -> {
                // Counted by phases, above, for the summary.
            }
            case RunEvent.PhaseFinished ignored -> {
                // Counted by phases, above, for the summary.
            }
        }
    }

    private void printHeading(RunEvent.RunStarted started) {
        write("RESTest testing " + started.api() + " at " + started.baseUrl());
        write("");
        try {
            out.append(introduction);
            // Ends an open last line, so that the next one starts on a line of its own.
            if (!introduction.isEmpty() && !introduction.endsWith("\n")) {
                out.append(System.lineSeparator());
            }
        } catch (IOException e) {
            throw new UncheckedIOException("the report could not be written", e);
        }
    }

    private void printFault(Finding finding, FaultTally.KindFound kind) {
        FaultReading reading = kind.reading();
        boolean warning = reading.severity() == Severity.WARNING;
        // Each limit is said once, when it first stops a fault. Warnings have a limit of their
        // own, so that errors found after many warnings still have room.
        if (faultsPrinted >= faultsShown) {
            stopPrinting("faults");
            return;
        }
        if (warning && warningsPrinted >= warningsShown) {
            stopPrinting("warnings");
            return;
        }
        faultsPrinted++;
        if (warning) {
            warningsPrinted++;
        }
        write(severityColumn(reading.severity()) + reading.title() + "  ("
                + label(kind.category()) + ")");
        write(INDENT + finding.operation() + " - " + finding.interaction().request().method()
                + " " + finding.interaction().request().url()
                + "  ->  " + answerTo(finding.interaction()));
        write(INDENT + finding.summary());
        List<String> details = finding.details();
        for (String detail : details.subList(0, Math.min(details.size(), detailsShown))) {
            write(INDENT + "  " + detail);
        }
        if (details.size() > detailsShown) {
            write(INDENT + "  ... and " + (details.size() - detailsShown) + " more");
        }
        // A later step may fail only because of the steps before it, which the command below does
        // not send; the creation that begins a series has none.
        finding.interaction().testCase().sequence().filter(step -> step.step() > 1)
                .ifPresent(step -> write(INDENT + "step " + step.step() + " of a " + step.shape()
                        + " series: " + step.description() + ". The command below sends this "
                        + "step alone, without the ones before it"));
        write(INDENT + CurlCommand.of(finding.interaction().request()));
        write("");
    }

    private void stopPrinting(String what) {
        if (stoppedPrinting.add(what)) {
            write("... more " + what + " are being found; every one of them is counted in the "
                    + "run's report and in the total below");
            write("");
        }
    }

    private static String severityColumn(Severity severity) {
        String word = severity.word();
        return word + " ".repeat(Math.max(2, SEVERITY_COLUMN - word.length()));
    }

    private static String answerTo(Interaction interaction) {
        return switch (interaction.outcome()) {
            case InteractionOutcome.Answered answered ->
                    String.valueOf(answered.response().statusCode());
            case InteractionOutcome.MalformedResponse malformed -> malformed.statusLine()
                    .map(line -> line.statusCode() + ", and the reply could not be read")
                    .orElse("a reply that could not be read");
            case InteractionOutcome.TransportFailure ignored -> "no reply";
        };
    }

    private void summarise(RunEvent.RunFinished finished) {
        printRequestsAndFaults(finished);
        // After the requests and the faults found, which they qualify, whether or not anything
        // was sent.
        printNotChecked();
        printSkipped();
        printRefusedDictionaries();
    }

    private void printNotChecked() {
        if (notChecked.none()) {
            return;
        }
        write("some replies could not be checked; report.json names their operations:");
        notChecked.lines().forEach(line -> write("  " + line.check().what() + " of "
                + counted(line.replies(), "reply", "replies") + ", on "
                + counted(line.operations().size(), "operation", "operations") + ": "
                + line.check().why().inWords()));
    }

    private static String counted(long count, String one, String many) {
        return count + " " + (count == 1 ? one : many);
    }

    private void printRefusedDictionaries() {
        if (refusedDictionaries.isEmpty()) {
            return;
        }
        write(refusedDictionaries.size() + (refusedDictionaries.size() == 1
                ? " list of values could not be read, so none of its values were sent:"
                : " lists of values could not be read, so none of their values were sent:"));
        // Each line indented: a reason from the YAML reader can run to several lines, with a marker
        // under the column where it stopped.
        refusedDictionaries.forEach(refused -> refused.reason().lines()
                .forEach(line -> write("  " + line)));
    }

    private void printSkipped() {
        if (skipped.isEmpty()) {
            return;
        }
        write(skipped.size() + (skipped.size() == 1 ? " operation" : " operations")
                + " could not be tested:");
        int named = Math.min(skipped.size(), skippedShown);
        skipped.subList(0, named)
                .forEach(skip -> write("  " + skip.operation() + ": " + skip.reason()));
        if (named < skipped.size()) {
            write("  " + (named == 0 ? "" : "... and " + (skipped.size() - named) + " more; ")
                    + "the run's report names every one");
        }
    }

    private void printRequestsAndFaults(RunEvent.RunFinished finished) {
        // A run cut short or stopped by the API says so on the first line: every count under it
        // ends there.
        write(replies.requests() + " requests to " + replies.operations() + " operations in "
                + readable(finished.elapsed()) + ", "
                + Math.round(finished.engine().idleFraction() * 100) + "% of it idle"
                + idleShares(finished)
                + (finished.cutShort() ? ", cut short" : "")
                + (finished.unauthorized().isPresent()
                        ? ", stopped: the API answered 401 to every request of the opening lap"
                        : ""));
        if (replies.requests() == 0) {
            // Not "no faults found": a run that sent nothing has no evidence either way.
            write("nothing was tested");
            return;
        }
        phases.all().forEach(phase -> write("  " + phase.name()
                + (phase.cutShort() ? ", cut short" : "") + ": "
                + phase.requests() + (phase.requests() == 1 ? " request" : " requests") + " in "
                + readable(phase.elapsed()) + ", " + phase.operationsAnswering2xx() + " of "
                + phase.operations() + " operations answered 2xx"));
        write("  " + replies.byStatusClass().entrySet().stream()
                .map(entry -> entry.getValue() + " " + inWords(entry.getKey()))
                .collect(Collectors.joining(", ")));
        if (replies.pushing() > 0) {
            // Not a claim that they should have been refused: many APIs accept an empty string or
            // a zero.
            long refusals = replies.refusals();
            write("  " + replies.pushing() + " of them were pushing at the API with values nobody "
                    + "sensible would send" + (refusals > 0
                            ? ", which accounts for some of the " + refusals + " refusals above"
                            : ""));
        }
        if (replies.changed() > 0) {
            write("  " + replies.changed() + " of them changed one thing in a request the API had "
                    + "accepted");
        }
        printSequences();
        finished.waited().ifPresent(this::printWaited);
        if (!serverErrors.none()) {
            write("  " + serverErrors.operationsAnswering500() + " operation(s) answered 500, "
                    + serverErrors.operationsAnsweringAny5xx() + " answered some 5xx");
        }
        if (faults.isEmpty()) {
            write("no faults found");
            return;
        }
        printSection(Severity.ERROR, ":");
        boolean oneWarning = faults.count(Severity.WARNING) == 1;
        printSection(Severity.WARNING, warningsFail
                ? ", which " + (oneWarning ? "fails" : "fail") + " the run, as "
                        + "checks.failOnWarnings asks:"
                : ", which " + (oneWarning ? "does" : "do") + " not fail the run "
                        + "(checks.failOnWarnings):");
    }

    private void printSequences() {
        long begun = replies.sequencesBegun();
        long notBegun = replies.sequencesNotBegun();
        if (begun > 0) {
            Map<String, Long> steps = replies.stepsByShape();
            write("  " + steps.values().stream().mapToLong(Long::longValue).sum() + " of them were "
                    + "steps of " + begun + " series about a thing the run created: "
                    + steps.entrySet().stream()
                            .map(kind -> kind.getKey() + " " + kind.getValue())
                            .collect(Collectors.joining(", "))
                    + (notBegun > 0 ? "; " + notBegun + " creation(s) meant to begin one were not "
                            + "accepted" : ""));
        } else if (notBegun > 0) {
            write("  " + notBegun + " creation(s) meant to begin a series about a thing the run "
                    + "created were not accepted, so no series began");
        }
    }

    private static String inWords(String statusClass) {
        return StatusClass.NO_REPLY.equals(statusClass) ? "no reply" : statusClass;
    }

    private void printSection(Severity severity, String ending) {
        int count = faults.count(severity);
        if (count == 0) {
            return;
        }
        write(counted(count, severity.word(), severity.word() + "s") + ", on "
                + counted(faults.operationsWith(severity), "operation", "operations") + ending);
        faults.kinds().stream()
                .filter(kind -> kind.reading().severity() == severity)
                .forEach(kind -> {
                    write("  " + kind.count() + " x " + kind.reading().title() + "  ("
                            + label(kind.category()) + ")");
                    kind.reading().advice().ifPresent(advice -> write("        " + advice));
                });
    }

    private static String label(FaultCategory category) {
        return "F" + category.code();
    }

    private static String idleShares(RunEvent.RunFinished finished) {
        long wall = finished.engine().wallClock().toNanos();
        if (wall == 0) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        finished.waited().ifPresent(said ->
                addShare(parts, said.idle(), wall, "waiting as the API asked"));
        addShare(parts, finished.engine().idleKeepingToTheRate(), wall,
                "keeping to the rate it was given");
        return parts.isEmpty() ? "" : " (" + String.join(", ", parts) + ")";
    }

    private static void addShare(List<String> parts, Duration part, long wallNanos, String what) {
        long percent = Math.round(part.toNanos() * 100.0 / wallNanos);
        if (percent > 0) {
            parts.add(percent + "% " + what);
        }
    }

    private void printWaited(Waited said) {
        List<String> who = new ArrayList<>();
        if (said.wholeApi().times() > 0) {
            who.add("the whole API " + times(said.wholeApi().times()) + ", "
                    + readable(said.wholeApi().waited()) + " in all");
        }
        int named = Math.min(said.operations().size(), 3);
        said.operations().subList(0, named).forEach(each -> who.add(each.operation().value() + " "
                + times(each.times()) + ", " + readable(each.waited()) + " in all, "
                + each.turnsSkipped() + (each.turnsSkipped() == 1 ? " turn" : " turns")
                + " skipped"));
        if (named < said.operations().size()) {
            who.add("and " + (said.operations().size() - named) + " more; the run's report names "
                    + "every one");
        }
        if (!who.isEmpty()) {
            write("  told to wait: " + String.join("; ", who));
        }
    }

    private static String times(long times) {
        return times + (times == 1 ? " time" : " times");
    }

    /** A duration as {@code 412ms}, {@code 6.4s} or {@code 2m 4s}, in any locale. */
    static String readable(Duration elapsed) {
        long millis = elapsed.toMillis();
        if (millis < 1000) {
            return millis + "ms";
        }
        if (millis < 60_000) {
            return String.format(Locale.ROOT, "%.1fs", millis / 1000.0);
        }
        return elapsed.toMinutes() + "m " + (elapsed.toSecondsPart()) + "s";
    }

    // A PrintWriter flushes by itself only in println, printf and format, which this class does not
    // call. Flushed once per fault, not per line, so that a fault appears whole.
    private void flushOutput() {
        if (out instanceof Flushable flushable) {
            try {
                flushable.flush();
            } catch (IOException e) {
                throw new UncheckedIOException("the report could not be written", e);
            }
        }
    }

    // Throws on a failure to write, rather than swallow it: the event stream counts the failure.
    private void write(String line) {
        try {
            out.append(line).append(System.lineSeparator());
        } catch (IOException e) {
            throw new UncheckedIOException("the report could not be written", e);
        }
    }
}
