package io.restest.oracles;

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
import io.restest.core.model.HttpMethod;
import io.restest.core.model.OperationId;
import io.restest.core.model.ParameterLocation;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

final class Attempts {

    static final String BASE = "https://api.example";

    private Attempts() {
    }

    static Interaction answered(OperationId operation, String url, int status, String contentType,
            String body) {
        return Interaction.answered(testCase(operation), request(url),
                new HttpResponseRecord(StatusLine.of(status),
                        List.of(Header.of("Content-Type", contentType)),
                        Optional.of(Payload.of(body.getBytes(StandardCharsets.UTF_8),
                                contentType))),
                Instant.EPOCH, Duration.ofMillis(11));
    }

    static Interaction answeredWithoutBody(OperationId operation, String url, int status,
            String contentType) {
        return Interaction.answered(testCase(operation), request(url),
                new HttpResponseRecord(StatusLine.of(status),
                        List.of(Header.of("Content-Type", contentType)),
                        Optional.of(Payload.empty(contentType))),
                Instant.EPOCH, Duration.ofMillis(11));
    }

    static Interaction answeredWithPartOfTheBody(OperationId operation, String url,
            int status, String contentType, String kept, long actualLength) {
        return Interaction.answered(testCase(operation), request(url),
                new HttpResponseRecord(StatusLine.of(status),
                        List.of(Header.of("Content-Type", contentType)),
                        Optional.of(Payload.partial(kept.getBytes(StandardCharsets.UTF_8),
                                contentType, actualLength))),
                Instant.EPOCH, Duration.ofMillis(11));
    }

    static Interaction answeredWithoutContentType(OperationId operation, String url, int status,
            String body) {
        return Interaction.answered(testCase(operation), request(url),
                new HttpResponseRecord(StatusLine.of(status), List.of(),
                        Optional.of(Payload.of(body.getBytes(StandardCharsets.UTF_8),
                                Payload.UNKNOWN_MEDIA_TYPE))),
                Instant.EPOCH, Duration.ofMillis(11));
    }

    static Interaction neverAnswered(OperationId operation, String url) {
        return neverAnswered(testCase(operation), url);
    }

    static Interaction neverAnswered(TestCase testCase, String url) {
        return Interaction.transportFailure(testCase, request(url),
                "the connection was refused", Instant.EPOCH, Duration.ofMillis(11));
    }

    static Interaction timedOut(TestCase testCase, String url,
            InteractionOutcome.TransportFailure.Wait waitingFor, Duration elapsed) {
        return Interaction.transportFailure(testCase, request(url),
                "SocketTimeoutException: timeout", Optional.of(waitingFor), Instant.EPOCH,
                elapsed);
    }

    static Interaction timedOut(OperationId operation, String url,
            InteractionOutcome.TransportFailure.Wait waitingFor, Duration elapsed) {
        return timedOut(testCase(operation), url, waitingFor, elapsed);
    }

    static Interaction answered(TestCase testCase, String url, int status) {
        return Interaction.answered(testCase, request(url), HttpResponseRecord.of(status),
                Instant.EPOCH, Duration.ofMillis(11));
    }

    static Interaction brokenOff(OperationId operation, String url, int status) {
        return brokenOff(testCase(operation), url, status);
    }

    static Interaction brokenOff(TestCase testCase, String url, int status) {
        return Interaction.malformedResponse(testCase, request(url),
                new InteractionOutcome.MalformedResponse("the reply stopped after 3 bytes",
                        Optional.of(StatusLine.of(status)), List.of(), Optional.empty()),
                Instant.EPOCH, Duration.ofMillis(11));
    }

    static TestCase changed(OperationId operation, Intent intent, String operator,
            String description) {
        return TestCase.changed(operation, List.of(), Optional.empty(), intent,
                new Mutation(InteractionId.generate(), operator, ParameterLocation.BODY,
                        "body.name", description));
    }

    static TestCase readAfterDelete(OperationId operation) {
        return TestCase.stepOf(operation, List.of(), Optional.empty(), Intent.REFUSAL_EXPECTED,
                new SequenceStep("readAfterDelete", 4, List.of(InteractionId.generate()),
                        "read it again: the API said it deleted it, so it should be gone"));
    }

    static Interaction replied(TestCase testCase, HttpRequestRecord request, int status,
            List<Header> headers, Optional<Payload> body) {
        return Interaction.answered(testCase, request,
                new HttpResponseRecord(StatusLine.of(status), headers, body),
                Instant.EPOCH, Duration.ofMillis(11));
    }

    static HttpRequestRecord sentWithBody(HttpMethod method, String url, String mediaType) {
        return new HttpRequestRecord(method, BASE + url,
                List.of(Header.of("Content-Type", mediaType)),
                Optional.of(Payload.text("{\"name\":\"Rex\"}", mediaType)));
    }

    static HttpRequestRecord sentWithoutBody(HttpMethod method, String url) {
        return HttpRequestRecord.of(method, BASE + url);
    }

    static Optional<Payload> body(String text, String mediaType) {
        return Optional.of(Payload.text(text, mediaType));
    }

    static TestCase testCase(OperationId operation) {
        return TestCase.of(operation, List.of());
    }

    private static HttpRequestRecord request(String url) {
        return sentWithoutBody(HttpMethod.GET, url);
    }
}
