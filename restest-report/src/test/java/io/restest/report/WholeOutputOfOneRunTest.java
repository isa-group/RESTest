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
import io.restest.core.event.Waited;
import io.restest.core.exec.EngineStatistics;
import io.restest.core.execution.Header;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.HttpResponseRecord;
import io.restest.core.execution.Intent;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.InteractionId;
import io.restest.core.execution.InteractionOutcome;
import io.restest.core.execution.Mutation;
import io.restest.core.execution.Payload;
import io.restest.core.execution.SequenceStep;
import io.restest.core.execution.StatusLine;
import io.restest.core.execution.TestCase;
import io.restest.core.execution.TestCaseId;
import io.restest.core.json.JsonText;
import io.restest.core.json.JsonValue;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.OperationId;
import io.restest.core.model.ParameterLocation;
import io.restest.core.oracle.FaultCategory;
import io.restest.core.oracle.Finding;
import io.restest.core.oracle.RestestFault;
import io.restest.core.oracle.WfcFault;
import io.restest.core.settings.Settings;
import io.restest.core.settings.SettingsInEffect;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class WholeOutputOfOneRunTest {

    private static final Instant START = Instant.parse("2026-12-10T10:00:00Z");

    private static final Settings SETTINGS = Settings.from(Map.of(
            "report.faultsShownOnTheConsole", "8",
            "report.warningsShownOnTheConsole", "2",
            "report.writeUpsPerOperationAndKind", "1",
            "report.writeUpsInTotal", "6",
            "report.mostBodyBytesKept", "16",
            "report.skippedOperationsShownOnTheConsole", "1",
            "report.detailsShownPerFault", "1",
            "report.commonestStatusCodesListed", "3",
            "report.timelineIntervals", "4"));

    private static final Endpoint LIST = new Endpoint("listPets", HttpMethod.GET, "/pets");
    private static final Endpoint ADD = new Endpoint("addPet", HttpMethod.POST, "/pets");
    private static final Endpoint GET = new Endpoint("getPet", HttpMethod.GET, "/pets/7");
    private static final Endpoint DELETE = new Endpoint("deletePet", HttpMethod.DELETE,
            "/pets/7");

    private final StringBuilder screen = new StringBuilder();
    private final ConsoleReport console = ConsoleReport.to(screen, SETTINGS.report(),
            SETTINGS.checks(), "4 of 6 operations can be tested, seed 7, budget 20s"
                    + System.lineSeparator());
    private final JsonReport file = JsonReport.inMemory(Clock.fixed(START, ZoneOffset.UTC),
            SettingsInEffect.of(SETTINGS));

    @BeforeEach
    void tell_both_reports_the_run() {
        for (RunEvent event : run()) {
            console.on(event);
            file.on(event);
        }
    }

    @Test
    @DisplayName("the console prints, character for character, what it printed for this run")
    void the_console_prints_the_same_text() {
        assertThat(screen.toString()).isEqualTo(
                expected("console.txt").replace("\n", System.lineSeparator()));
    }

    @Test
    @DisplayName("report.json is, byte for byte, what it was for this run")
    void report_json_is_the_same_text() {
        // Held indented so that a reader can follow it; written back as the report writes JSON,
        // which keeps every member, its order and the form of every number.
        assertThat(file.asText().orElseThrow())
                .isEqualTo(JsonText.write(JsonText.read(expected("report.json"))));
    }

    @Test
    @DisplayName("faults past every limit on what is printed or written out are still counted, by "
            + "the console and by report.json alike")
    void faults_past_every_limit_are_still_counted() {
        JsonValue.JsonObject totals = (JsonValue.JsonObject) ((JsonValue.JsonObject)
                file.document().orElseThrow()).member("totals").orElseThrow();
        String printed = screen.toString();

        assertThat(printed)
                .describedAs("premise: the screen stopped printing warnings, then faults")
                .containsSubsequence("... more warnings are being found",
                        "... more faults are being found");
        assertThat(printed.lines().filter(line -> line.startsWith("         curl ")).count())
                .describedAs("premise: the screen printed eight of the fourteen faults")
                .isEqualTo(8);
        assertThat(printed.lines().filter(line -> line.startsWith("warning  ")).count())
                .describedAs("premise: the screen printed two of the five warnings")
                .isEqualTo(2);
        assertThat(number(totals, "faultsWrittenInFull"))
                .describedAs("premise: report.json wrote out six of them, as many as it may")
                .isEqualTo(6);
        assertThat(console.errors()).isEqualTo(9);
        assertThat(console.warnings()).isEqualTo(5);
        assertThat(number(totals, "errors")).isEqualTo(9);
        assertThat(number(totals, "warnings")).isEqualTo(5);
        assertThat(number(totals, "faults")).isEqualTo(14);
        assertThat(number(totals, "faultsCountedOnly")).isEqualTo(8);
        assertThat(printed)
                .contains("9 errors, on 4 operations:", "  4 x Internal server error  (F100)",
                        "5 warnings, on 3 operations, which do not fail the run");
    }

    private static List<RunEvent> run() {
        List<RunEvent> events = new ArrayList<>();
        events.add(new RunEvent.RunStarted(START, "Pets", Runs.BASE, Duration.ofSeconds(20)));
        events.add(new RunEvent.DictionaryRead(START, "fuzzing", "built in"));
        events.add(new RunEvent.DictionaryRefused(START, "ids.yaml",
                "ids.yaml could not be read: while parsing\n in 'reader', line 1\n        ^"));
        events.add(new RunEvent.OperationSkipped(START, OperationId.of("uploadPhoto"),
                "its body can only be sent as multipart/form-data"));
        events.add(new RunEvent.OperationSkipped(START, OperationId.of("updatePet"),
                "its body could not be read"));

        events.add(new RunEvent.PhaseStarted(START, "opening lap"));
        List<Interaction> lap = List.of(
                answered("i01", plain(LIST, Intent.UNKNOWN), 200, 0),
                answered("i02", plain(ADD, Intent.UNKNOWN), 201, 0),
                answered("i03", plain(GET, Intent.UNKNOWN), 404, 0),
                answered("i04", plain(DELETE, Intent.UNKNOWN), 204, 0));
        lap.forEach(each -> events.add(new RunEvent.TestCasePlanned(START, each.testCase())));
        lap.forEach(each -> events.add(completed(each)));
        events.add(new RunEvent.PhaseFinished(START.plusSeconds(1), "opening lap", false));

        Interaction pushing = answered("i05", plain(LIST, Intent.PUSHING), 400, 2);
        events.add(completed(pushing));
        events.add(new RunEvent.ReplyNotJudged(pushing.sentAt(), pushing, List.of(Runs.NO_TYPE)));
        found(events, WfcFault.HTTP_STATUS_500,
                answered("i06", plain(ADD, Intent.PUSHING), 500, 3), "the API answered 500");
        found(events, WfcFault.SCHEMA_VALIDATION_BYPASS,
                answered("i07", changed(ADD, "i02", Intent.REFUSAL_EXPECTED), 201, 4),
                "the API accepted a request it should have refused: left out the required "
                        + "body.name");
        found(events, RestestFault.UNDECLARED_STATUS_CODE,
                answered("i08", changed(GET, "i03", Intent.UNKNOWN), 400, 5),
                "the API answered 400, which the document does not declare for this operation");

        events.add(completed(answered("i09", first(ADD, "createTwice"), 201, 6)));
        found(events, WfcFault.HTTP_OTHER_STATUS_5XX,
                answered("i10", later(ADD, "createTwice", 2, "send the same creation again",
                        "i09"), 503, 6),
                "the API answered 503");
        events.add(completed(answered("i11", first(ADD, "readAfterDelete"), 201, 7)));
        events.add(completed(answered("i12",
                later(DELETE, "readAfterDelete", 2, "delete it", "i11"), 204, 7)));
        events.add(completed(answered("i13", later(GET, "readAfterDelete", 3,
                "read it after deleting it", "i11", "i12"), 404, 8)));
        events.add(completed(answered("i14", first(ADD, "deleteTwice"), 400, 8)));

        Interaction offSchema = answered("i15", plain(LIST, Intent.UNKNOWN), 200, 9);
        events.add(completed(offSchema));
        events.add(new RunEvent.FaultFound(offSchema.sentAt(), Finding.of(
                        WfcFault.SCHEMA_INVALID_RESPONSE, offSchema,
                        "the body does not match the shape the document declares for it")
                .withDetails(List.of("/id: string found, integer expected",
                        "/name: required, missing", "/tag: null found, string expected"))
                .withContext("response body")));
        events.add(new RunEvent.ReplyNotJudged(offSchema.sentAt(), offSchema,
                List.of(Runs.NO_SHAPE, Runs.NO_TYPE)));
        found(events, WfcFault.SCHEMA_INVALID_RESPONSE,
                answered("i16", plain(LIST, Intent.UNKNOWN), 200, 10),
                "the body does not match the shape the document declares for it");
        events.add(completed(answered("i17", plain(LIST, Intent.UNKNOWN), 302, 10)));

        found(events, new AnotherPartysKind(950, ""),
                malformed("i18", plain(GET, Intent.UNKNOWN), Optional.of(StatusLine.of(200)), 11),
                "another party's rule found something");
        found(events, WfcFault.HTTP_STATUS_500,
                malformed("i19", plain(GET, Intent.UNKNOWN), Optional.empty(), 12),
                "the reply broke off before its status line");
        found(events, WfcFault.SECURITY_CALL_TIMEOUT,
                noReply("i20", plain(LIST, Intent.UNKNOWN),
                        Optional.of(InteractionOutcome.TransportFailure.Wait.REPLY), 13),
                "no reply within 30.0s");
        found(events, WfcFault.SCHEMA_STATUS_NO_501_IF_IMPLEMENTED,
                answered("i21", plain(DELETE, Intent.UNKNOWN), 501, 14),
                "the API answered 501 to an operation its document declares");
        found(events, RestestFault.UNDECLARED_STATUS_CODE,
                answered("i22", plain(GET, Intent.UNKNOWN), 999, 15),
                "the API answered 999, which the document does not declare for this operation");
        found(events, new AnotherPartysKind(950, "Odd thing"),
                noReply("i23", plain(DELETE, Intent.UNKNOWN), Optional.empty(), 16),
                "another party's rule found something else");
        found(events, WfcFault.HTTP_STATUS_500,
                answered("i24", plain(GET, Intent.UNKNOWN), 500, 17), "the API answered 500");
        found(events, WfcFault.HTTP_STATUS_500,
                answered("i25", plain(LIST, Intent.UNKNOWN), 500, 18), "the API answered 500");

        events.add(new RunEvent.RunFinished(START.plusSeconds(20), Duration.ofSeconds(20),
                new EngineStatistics(25, Duration.ofSeconds(20), Duration.ofSeconds(6),
                        Duration.ofSeconds(1), 4, 8, Duration.ofSeconds(2)),
                false, Optional.empty(), Optional.of(new Waited(Duration.ofMillis(2500),
                        new Waited.WholeApi(2, Duration.ofSeconds(3)), List.of(
                                told(LIST, 3, 2), told(ADD, 1, 0), told(GET, 2, 1),
                                told(DELETE, 1, 1))))));
        return events;
    }

    // Each operation, how it is called and where, so that every request to it reads alike.
    private record Endpoint(String operation, HttpMethod method, String path) {
    }

    // A kind of fault RESTest does not know, as a rule somebody else wrote may report it: made
    // afresh for each fault, and told apart from the others only by its number.
    private record AnotherPartysKind(int code, String descriptiveName) implements FaultCategory {

        @Override
        public String testCaseLabel() {
            return "anotherPartysKind";
        }
    }

    private static void found(List<RunEvent> events, FaultCategory kind, Interaction attempt,
            String summary) {
        events.add(completed(attempt));
        events.add(new RunEvent.FaultFound(attempt.sentAt(), Finding.of(kind, attempt, summary)));
    }

    private static RunEvent.InteractionCompleted completed(Interaction attempt) {
        return new RunEvent.InteractionCompleted(attempt.sentAt(), attempt);
    }

    private static TestCase plain(Endpoint to, Intent intent) {
        return testCase(to, intent, Optional.empty(), Optional.empty());
    }

    private static TestCase changed(Endpoint to, String of, Intent intent) {
        return testCase(to, intent, Optional.of(new Mutation(InteractionId.of(of), "dropRequired",
                ParameterLocation.BODY, "body.name", "left out the required body.name")),
                Optional.empty());
    }

    private static TestCase first(Endpoint to, String series) {
        return testCase(to, Intent.UNKNOWN, Optional.empty(),
                Optional.of(SequenceStep.first(series, "create a thing")));
    }

    private static TestCase later(Endpoint to, String series, int step, String description,
            String... follows) {
        return testCase(to, Intent.UNKNOWN, Optional.empty(), Optional.of(new SequenceStep(series,
                step, Arrays.stream(follows).map(InteractionId::of).toList(), description)));
    }

    private static TestCase testCase(Endpoint to, Intent intent, Optional<Mutation> mutation,
            Optional<SequenceStep> step) {
        return new TestCase(TestCaseId.of("unsent"), OperationId.of(to.operation()), List.of(),
                Optional.empty(), intent, mutation, step);
    }

    private static Interaction answered(String id, TestCase testCase, int status, int second) {
        return attempt(id, testCase, new InteractionOutcome.Answered(new HttpResponseRecord(
                StatusLine.of(status), List.of(Header.of("Content-Type", "application/json")),
                Optional.of(Payload.of("{\"id\": 7, \"name\": \"Rex\", \"tag\": \"dog\"}"
                        .getBytes(StandardCharsets.UTF_8), "application/json")))), second);
    }

    private static Interaction malformed(String id, TestCase testCase,
            Optional<StatusLine> statusLine, int second) {
        return attempt(id, testCase, new InteractionOutcome.MalformedResponse(
                "the reply ended halfway through", statusLine, List.of(), Optional.empty()),
                second);
    }

    private static Interaction noReply(String id, TestCase testCase,
            Optional<InteractionOutcome.TransportFailure.Wait> waitedFor, int second) {
        return attempt(id, testCase, new InteractionOutcome.TransportFailure(
                "SocketTimeoutException: timeout", waitedFor), second);
    }

    private static Interaction attempt(String id, TestCase testCase, InteractionOutcome outcome,
            int second) {
        Endpoint to = List.of(LIST, ADD, GET, DELETE).stream()
                .filter(each -> each.operation().equals(testCase.operation().value()))
                .findFirst().orElseThrow();
        // Named after the attempt, since report.json writes the name and it must not vary.
        TestCase sent = new TestCase(TestCaseId.of("case " + id), testCase.operation(), List.of(),
                Optional.empty(), testCase.intent(), testCase.mutation(), testCase.sequence());
        return new Interaction(InteractionId.of(id), sent, new HttpRequestRecord(to.method(),
                Runs.BASE + to.path() + "?attempt=" + id,
                List.of(Header.of("Accept", "application/json")), Optional.empty()),
                outcome, START.plusSeconds(second), Duration.ofMillis(40));
    }

    private static Waited.ForOperation told(Endpoint to, long times, long turnsSkipped) {
        return new Waited.ForOperation(OperationId.of(to.operation()), times, times,
                Duration.ofMillis(500 * times), turnsSkipped);
    }

    private static String expected(String name) {
        try (InputStream in = WholeOutputOfOneRunTest.class.getResourceAsStream(
                "whole-output-of-one-run/" + name)) {
            // A checkout that writes text with CRLF must not make the run differ from itself.
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r", "");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static int number(JsonValue.JsonObject parent, String name) {
        return ((JsonValue.JsonNumber) parent.member(name).orElseThrow()).value().intValueExact();
    }
}
