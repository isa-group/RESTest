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

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.event.RunEvent;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.TestCase;
import io.restest.core.json.JsonValue;
import io.restest.core.model.OperationId;
import io.restest.core.oracle.FaultCategory;
import io.restest.core.oracle.FaultReading;
import io.restest.core.oracle.Finding;
import io.restest.core.oracle.RestestFault;
import io.restest.core.oracle.Severity;
import io.restest.core.oracle.WfcFault;
import io.restest.core.settings.Settings;
import io.restest.core.settings.SettingsInEffect;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Checks that what a run prints on the screen and what it writes into {@code report.json} count
 * the same errors and warnings, and so come to the same verdict.
 *
 * <p>The number the command ends with, which a build server reads to go red or stay green, is
 * worked out from the errors and warnings {@link ConsoleReport} counted; the verdict written into
 * {@code report.json} from the ones {@link JsonReport} counted, by the same rule, {@link Verdict}.
 * The two reports count apart, so if they ever drifted, a build could fail on a run whose report
 * says nothing was wrong, or pass on one whose report says errors were found. Here each run is told
 * to both reports, event by event, and what they say is compared: runs with faults of every kind,
 * on several operations and past every limit on how many are printed or written out in full; runs
 * with only warnings, with only errors, and with nothing wrong; each with warnings failing the run,
 * and not.
 */
class ReportsAgreeTest {

    private static final Instant WHEN = Instant.parse("2026-12-10T10:00:00Z");

    private static final List<String> OPERATIONS = List.of("GET /pets", "POST /pets",
            "DELETE /pets/{petId}");

    /** Small limits, so that the runs here go past each of them. */
    private static final int FAULTS_SHOWN = 5;
    private static final int WARNINGS_SHOWN = 2;
    private static final int WRITE_UPS_PER_OPERATION_AND_KIND = 1;
    private static final int WRITE_UPS_IN_TOTAL = 10;

    @ParameterizedTest(name = "{0}; warnings fail the run: {1}")
    @MethodSource("runs")
    @DisplayName("the console and report.json count the same errors and warnings, and Verdict "
            + "gives from the counts of the console the verdict report.json writes")
    void the_console_and_the_file_agree(Run run, boolean warningsFail) {
        Settings settings = Settings.from(Map.of(
                "report.faultsShownOnTheConsole", String.valueOf(FAULTS_SHOWN),
                "report.warningsShownOnTheConsole", String.valueOf(WARNINGS_SHOWN),
                "report.writeUpsPerOperationAndKind",
                String.valueOf(WRITE_UPS_PER_OPERATION_AND_KIND),
                "report.writeUpsInTotal", String.valueOf(WRITE_UPS_IN_TOTAL),
                "checks.failOnWarnings", String.valueOf(warningsFail)));
        ConsoleReport console = ConsoleReport.to(new StringBuilder(), settings.report(),
                settings.checks(), "");
        JsonReport file = JsonReport.inMemory(Clock.fixed(WHEN, ZoneOffset.UTC),
                SettingsInEffect.of(settings));

        for (RunEvent event : run.events()) {
            console.on(event);
            file.on(event);
        }

        JsonValue.JsonObject report = (JsonValue.JsonObject) file.document().orElseThrow();
        JsonValue.JsonObject totals = (JsonValue.JsonObject) report.member("totals").orElseThrow();
        if (run.faults() > 0) {
            assertThat(run.faults())
                    .describedAs("premise: more faults than the console prints")
                    .isGreaterThan(FAULTS_SHOWN);
            assertThat(number(totals, "faultsCountedOnly"))
                    .describedAs("premise: more faults than report.json writes out in full")
                    .isPositive();
        }
        if (run.warnings() > 0) {
            assertThat(run.warnings())
                    .describedAs("premise: more warnings than the console prints")
                    .isGreaterThan(WARNINGS_SHOWN);
        }
        assertThat(console.errors())
                .describedAs("the errors the console counted and the ones report.json counted")
                .isEqualTo(number(totals, "errors"));
        assertThat(console.warnings())
                .describedAs("the warnings the console counted and the ones report.json counted")
                .isEqualTo(number(totals, "warnings"));
        // The rule the exit code is worked out by, handed what the console counted and the
        // requests the run sent and had answered. Nothing stopped these runs early.
        // ExitCode takes the number of requests sent and answered from the run loop, not from the
        // events. This test counts them from the events, as JsonReport does, and so covers only
        // the part the two reports share: the errors, the warnings and the rule in Verdict.
        assertThat(Verdict.of(Verdict.Stop.NONE, run.sent(), run.answered(), console.errors(),
                console.warnings(), warningsFail).word())
                .describedAs("the verdict from what the console counted, and the one report.json "
                        + "writes")
                .isEqualTo(((JsonValue.JsonString) report.member("verdict").orElseThrow()).value());
    }

    static Stream<Arguments> runs() {
        List<FaultCategory> everyKind = Stream.concat(Arrays.stream(WfcFault.values()),
                Arrays.stream(RestestFault.values())).<FaultCategory>map(kind -> kind).toList();
        return Stream.of(
                        withFaults("faults of every kind", everyKind),
                        withFaults("only warnings", ofSeverity(everyKind, Severity.WARNING)),
                        withFaults("only errors", ofSeverity(everyKind, Severity.ERROR)),
                        nothingWrong())
                .flatMap(run -> Stream.of(Arguments.of(run, false), Arguments.of(run, true)));
    }

    /** A run as the events it told, in the order it told them. */
    record Run(String name, List<RunEvent> events) {

        /** How many requests went out: one for each attempt heard of. */
        long sent() {
            return attempts().count();
        }

        /** How many of them came back with a reply. */
        long answered() {
            return attempts().filter(Interaction::isAnswered).count();
        }

        long faults() {
            return found().count();
        }

        long warnings() {
            return found().filter(finding -> FaultReading.of(finding.category()).severity()
                    == Severity.WARNING).count();
        }

        private Stream<Interaction> attempts() {
            return events.stream()
                    .filter(RunEvent.InteractionCompleted.class::isInstance)
                    .map(event -> ((RunEvent.InteractionCompleted) event).interaction());
        }

        private Stream<Finding> found() {
            return events.stream()
                    .filter(RunEvent.FaultFound.class::isInstance)
                    .map(event -> ((RunEvent.FaultFound) event).finding());
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /**
     * A run that found each of these kinds of fault twice on every operation, once in a reply and
     * once on a request that got none, and also sent one request to each operation that nothing
     * came back from and nothing was found wrong with.
     */
    private static Run withFaults(String name, List<FaultCategory> kinds) {
        List<RunEvent> events = new ArrayList<>();
        events.add(Runs.started(WHEN));
        for (String operation : OPERATIONS) {
            for (FaultCategory kind : kinds) {
                for (Interaction attempt : List.of(Runs.attempt(operation, "/x", 500),
                        Runs.neverAnswering(TestCase.of(OperationId.of(operation), List.of())))) {
                    events.add(new RunEvent.InteractionCompleted(WHEN, attempt));
                    events.add(new RunEvent.FaultFound(WHEN, Finding.of(kind, attempt,
                            "found " + kind.label())));
                }
            }
            events.add(new RunEvent.InteractionCompleted(WHEN,
                    Runs.neverAnswering(TestCase.of(OperationId.of(operation), List.of()))));
        }
        events.add(new RunEvent.RunFinished(WHEN, Duration.ofSeconds(10), Runs.engine()));
        return new Run(name + ", on " + OPERATIONS.size() + " operations", events);
    }

    /** A run that sent a request to every operation, each answered, and found nothing wrong. */
    private static Run nothingWrong() {
        List<RunEvent> events = new ArrayList<>();
        events.add(Runs.started(WHEN));
        for (String operation : OPERATIONS) {
            events.add(new RunEvent.InteractionCompleted(WHEN,
                    Runs.attempt(operation, "/x", 200)));
        }
        events.add(new RunEvent.RunFinished(WHEN, Duration.ofSeconds(10), Runs.engine()));
        return new Run("nothing wrong", events);
    }

    private static List<FaultCategory> ofSeverity(List<FaultCategory> kinds, Severity severity) {
        return kinds.stream()
                .filter(kind -> FaultReading.of(kind).severity() == severity)
                .toList();
    }

    private static int number(JsonValue.JsonObject parent, String name) {
        return ((JsonValue.JsonNumber) parent.member(name).orElseThrow()).value().intValueExact();
    }
}
