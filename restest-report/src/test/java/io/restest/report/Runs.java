package io.restest.report;

import io.restest.core.event.RunEvent;
import io.restest.core.exec.EngineStatistics;
import io.restest.core.execution.Header;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.HttpResponseRecord;
import io.restest.core.execution.Intent;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.InteractionOutcome;
import io.restest.core.execution.Payload;
import io.restest.core.execution.SequenceStep;
import io.restest.core.execution.StatusLine;
import io.restest.core.execution.TestCase;
import io.restest.core.json.JsonValue;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.OperationId;
import io.restest.core.oracle.CouldNotJudge;
import io.restest.core.oracle.FaultCategory;
import io.restest.core.oracle.Finding;
import io.restest.core.oracle.RestestFault;
import io.restest.core.oracle.WfcFault;
import io.restest.core.oracle.WhyNotJudged;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.IntStream;

final class Runs {

    static final String BASE = "https://api.example";
    static final String BODY = "{\"id\": \"seven\"}";
    static final Instant REPORT_TIME = Instant.parse("2026-09-13T10:30:00Z");

    private Runs() {
    }

    static Interaction attempt(String operation, String path, int status) {
        return Interaction.answered(
                TestCase.of(OperationId.of(operation), List.of()),
                new HttpRequestRecord(HttpMethod.GET, BASE + path,
                        List.of(Header.of("Accept", "application/json")), Optional.empty()),
                new HttpResponseRecord(StatusLine.of(status),
                        List.of(Header.of("Content-Type", "application/json")),
                        Optional.of(Payload.of(BODY.getBytes(StandardCharsets.UTF_8),
                                "application/json"))),
                Instant.parse("2026-09-13T10:00:00Z"), Duration.ofMillis(42));
    }

    static RunEvent.RunStarted started(Instant at) {
        return started(at, Duration.ofSeconds(10));
    }

    static RunEvent.RunStarted started(Instant at, Duration budget) {
        return new RunEvent.RunStarted(at, "Pets", BASE, budget);
    }

    static List<RunEvent> runWithALap(Instant at,
            Function<TestCase, Interaction> howTheSecondEnds) {
        TestCase first = TestCase.of(OperationId.of("POST /pets"), List.of());
        TestCase second = TestCase.of(OperationId.of("GET /pets/{petId}"), List.of());
        return List.of(started(at),
                new RunEvent.PhaseStarted(at, "opening lap"),
                new RunEvent.TestCasePlanned(at, first),
                new RunEvent.TestCasePlanned(at, second),
                new RunEvent.InteractionCompleted(at, answering(first, 201)),
                new RunEvent.InteractionCompleted(at, howTheSecondEnds.apply(second)),
                new RunEvent.PhaseFinished(at.plusMillis(850), "opening lap", false),
                new RunEvent.RunFinished(at, Duration.ofSeconds(10), engine()));
    }

    static JsonValue.JsonObject sendARunTo(JsonReport report) {
        report.on(started(REPORT_TIME));
        report.on(new RunEvent.TestCasePlanned(REPORT_TIME,
                attempt("GET /pets", "/pets", 200).testCase()));
        report.on(new RunEvent.InteractionCompleted(REPORT_TIME, attempt("GET /pets", "/pets", 500)));
        report.on(new RunEvent.InteractionCompleted(REPORT_TIME,
                attempt("GET /pets/{petId}", "/pets/7", 200)));
        report.on(new RunEvent.FaultFound(REPORT_TIME, fellOver()));
        report.on(new RunEvent.FaultFound(REPORT_TIME, wrongShape(1)));
        report.on(new RunEvent.RunFinished(REPORT_TIME, Duration.ofSeconds(10), engine()));
        return JsonMembers.document(report);
    }

    static Clock fixedClock() {
        return Clock.fixed(REPORT_TIME, ZoneOffset.UTC);
    }

    static TestCase stepOf(String operation, SequenceStep step) {
        return TestCase.stepOf(OperationId.of(operation), List.of(), Optional.empty(),
                Intent.UNKNOWN, step);
    }

    static Interaction answering(TestCase testCase, int status) {
        return answering(testCase, status, Instant.parse("2026-09-13T10:00:00Z"),
                Duration.ofMillis(42));
    }

    static Interaction answering(TestCase testCase, int status, Instant sentAt, Duration took) {
        return Interaction.answered(testCase,
                new HttpRequestRecord(HttpMethod.GET, BASE + "/x", List.of(), Optional.empty()),
                new HttpResponseRecord(StatusLine.of(status), List.of(), Optional.empty()),
                sentAt, took);
    }

    static Interaction sentAt(Instant when, int status) {
        return sentAt(when, Duration.ofMillis(42), status);
    }

    static Interaction sentAt(Instant when, Duration took, int status) {
        return answering(TestCase.of(OperationId.of("GET /pets"), List.of()), status, when, took);
    }

    static Interaction unansweredSentAt(Instant when) {
        return unansweredSentAt(when, Duration.ofMillis(42));
    }

    static Interaction unansweredSentAt(Instant when, Duration took) {
        return neverAnswering(TestCase.of(OperationId.of("GET /pets"), List.of()), when, took);
    }

    static Interaction neverAnswering(TestCase testCase) {
        return neverAnswering(testCase, Instant.parse("2026-09-13T10:00:00Z"),
                Duration.ofMillis(42));
    }

    static Interaction neverAnswering(TestCase testCase, Instant sentAt, Duration took) {
        return Interaction.transportFailure(testCase,
                new HttpRequestRecord(HttpMethod.GET, BASE + "/x", List.of(), Optional.empty()),
                "the connection was refused", sentAt, took);
    }

    static Finding fellOver() {
        return Finding.of(WfcFault.HTTP_STATUS_500, attempt("GET /pets", "/pets", 500),
                "the API answered 500, so it fell over while handling this request");
    }

    static Finding wrongShape(int details) {
        return Finding.of(WfcFault.SCHEMA_INVALID_RESPONSE,
                        attempt("GET /pets/{petId}", "/pets/7", 200),
                        "the body does not match the shape the specification declares for it")
                .withDetails(IntStream.range(0, details)
                        .mapToObj(i -> "/field" + i + ": string found, integer expected")
                        .toList());
    }

    static Finding fellOver(String operation) {
        return Finding.of(WfcFault.HTTP_STATUS_500, attempt(operation, "/x", 500),
                "the API answered 500, so it fell over while handling this request");
    }

    static Finding wrongShape(String operation) {
        return Finding.of(WfcFault.SCHEMA_INVALID_RESPONSE, attempt(operation, "/x", 200),
                "the body does not match the shape the specification declares for it");
    }

    static Finding undeclaredStatus(Interaction attempt) {
        return Finding.of(RestestFault.UNDECLARED_STATUS_CODE, attempt,
                "the API answered " + attempt.statusCode().orElseThrow() + ", which the document "
                        + "does not declare for this operation; it declares 200");
    }

    static Finding acceptedBroken(Interaction attempt) {
        return Finding.of(WfcFault.SCHEMA_VALIDATION_BYPASS, attempt,
                "the API accepted a request it should have refused: left out the required body.name");
    }

    static Finding fellOverWithBody(String operation, int bytes) {
        return fellOverSaying(operation, "x".repeat(bytes));
    }

    static Finding fellOverSaying(String operation, String body) {
        Interaction attempt = Interaction.answered(
                TestCase.of(OperationId.of(operation), List.of()),
                new HttpRequestRecord(HttpMethod.GET, BASE + "/x", List.of(), Optional.empty()),
                new HttpResponseRecord(StatusLine.of(500), List.of(),
                        Optional.of(Payload.of(body.getBytes(StandardCharsets.UTF_8), "text/plain"))),
                Instant.parse("2026-09-13T10:00:00Z"), Duration.ofMillis(42));
        return Finding.of(WfcFault.HTTP_STATUS_500, attempt, "the API answered 500");
    }

    static Finding neverAnswered(String operation) {
        return Finding.of(WfcFault.HTTP_STATUS_500,
                Interaction.transportFailure(
                        TestCase.of(OperationId.of(operation), List.of()),
                        new HttpRequestRecord(HttpMethod.GET, BASE + "/x", List.of(),
                                Optional.empty()),
                        "the connection was closed before anything came back",
                        Instant.parse("2026-09-13T10:00:00Z"), Duration.ofMillis(42)),
                "nothing came back");
    }

    static Finding satOn(String operation) {
        return Finding.of(WfcFault.SECURITY_CALL_TIMEOUT,
                Interaction.transportFailure(
                        TestCase.of(OperationId.of(operation), List.of()),
                        new HttpRequestRecord(HttpMethod.GET, BASE + "/x", List.of(),
                                Optional.empty()),
                        "SocketTimeoutException: timeout",
                        Optional.of(InteractionOutcome.TransportFailure.Wait.REPLY),
                        Instant.parse("2026-09-13T10:00:00Z"), Duration.ofSeconds(30)),
                "no reply within 30.0s");
    }

    static final CouldNotJudge NO_SHAPE = new CouldNotJudge(WfcFault.SCHEMA_INVALID_RESPONSE,
            "the shape", WhyNotJudged.NO_SHAPE_DECLARED);

    static final CouldNotJudge CUT_SHORT = new CouldNotJudge(WfcFault.SCHEMA_INVALID_RESPONSE,
            "the shape", WhyNotJudged.CUT_SHORT);

    static final CouldNotJudge NO_TYPE = new CouldNotJudge(RestestFault.UNDECLARED_CONTENT_TYPE,
            "the content type", WhyNotJudged.NO_CONTENT_TYPE_DECLARED);

    static RunEvent.ReplyNotJudged notJudged(String operation, CouldNotJudge... checks) {
        return new RunEvent.ReplyNotJudged(Instant.parse("2026-09-13T10:00:00Z"),
                attempt(operation, "/x", 200), List.of(checks));
    }

    record AnotherPartysKind(int code, String descriptiveName) implements FaultCategory {

        @Override
        public String testCaseLabel() {
            return "anotherPartysKind";
        }
    }

    static EngineStatistics engine() {
        return new EngineStatistics(20, Duration.ofSeconds(10), Duration.ofSeconds(3),
                Duration.ofSeconds(4), 4, 8);
    }
}
