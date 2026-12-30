package io.restest.core.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import io.restest.core.model.HttpMethod;
import io.restest.core.model.OperationId;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class InteractionTest {

    private static final TestCase TEST_CASE = TestCase.of(
            OperationId.synthesised(HttpMethod.GET, "/pets/{petId}"), List.of());
    private static final HttpRequestRecord REQUEST = HttpRequestRecord.of(HttpMethod.GET,
            "https://api.example.com/pets/42");

    @Test
    void an_answered_interaction_carries_its_response() {
        HttpResponseRecord ok = HttpResponseRecord.of(200);

        Interaction interaction = Interaction.answered(TEST_CASE, REQUEST, ok, Instant.now(),
                Duration.ofMillis(120));

        assertThat(interaction.isAnswered()).isTrue();
        assertThat(interaction.response()).contains(ok);
    }

    @Test
    void a_malformed_response_is_not_answered_and_carries_no_response() {
        Interaction interaction = Interaction.malformedResponse(TEST_CASE, REQUEST,
                new InteractionOutcome.MalformedResponse(
                        "chunked encoding ended without a final zero-length chunk",
                        Optional.empty(), List.of(), Optional.empty()),
                Instant.now(), Duration.ofMillis(50));

        assertThat(interaction.isAnswered()).isFalse();
        assertThat(interaction.response()).isEmpty();
        assertThat(interaction.outcome()).isInstanceOf(InteractionOutcome.MalformedResponse.class);
    }

    @Test
    void the_status_code_is_read_from_any_status_line_a_malformed_response_included() {
        Interaction answered = Interaction.answered(TEST_CASE, REQUEST,
                new HttpResponseRecord(StatusLine.of(503), List.of(), Optional.empty()),
                Instant.now(), Duration.ZERO);
        Interaction cutShort = Interaction.malformedResponse(TEST_CASE, REQUEST,
                new InteractionOutcome.MalformedResponse(
                        "declared Content-Length exceeds the bytes actually sent",
                        Optional.of(StatusLine.of(500)), List.of(), Optional.empty()),
                Instant.now(), Duration.ZERO);
        Interaction unreadable = Interaction.malformedResponse(TEST_CASE, REQUEST,
                new InteractionOutcome.MalformedResponse(
                        "nothing that could be read as a status line arrived", Optional.empty(),
                        List.of(), Optional.empty()),
                Instant.now(), Duration.ZERO);
        Interaction nothing = Interaction.transportFailure(TEST_CASE, REQUEST,
                "connection refused", Instant.now(), Duration.ZERO);

        assertThat(answered.statusCode()).contains(503);
        // The one worth spelling out. A status line arrives first and is complete long before the
        // body it precedes, so an API that answered 500 and then dropped the connection did answer
        // 500. Anything counting how an API behaved wants that included; whoever judges the body
        // against its declared shape does not, and asks a different question.
        assertThat(cutShort.statusCode()).contains(500);
        assertThat(unreadable.statusCode()).isEmpty();
        assertThat(nothing.statusCode()).isEmpty();
    }

    @Test
    void response_header_values_are_read_from_a_malformed_response_too() {
        Interaction answered = Interaction.answered(TEST_CASE, REQUEST,
                new HttpResponseRecord(StatusLine.of(429),
                        List.of(Header.of("Retry-After", "30"), Header.of("retry-after", "60")),
                        Optional.empty()),
                Instant.now(), Duration.ZERO);
        Interaction cutShort = Interaction.malformedResponse(TEST_CASE, REQUEST,
                new InteractionOutcome.MalformedResponse(
                        "declared Content-Length exceeds the bytes actually sent",
                        Optional.of(StatusLine.of(503)), List.of(Header.of("RETRY-AFTER", "5")),
                        Optional.empty()),
                Instant.now(), Duration.ZERO);
        Interaction nothing = Interaction.transportFailure(TEST_CASE, REQUEST,
                "connection refused", Instant.now(), Duration.ZERO);

        assertThat(answered.responseHeaderValues("retry-after")).containsExactly("30", "60");
        // A reply cut short still said how long to wait: the headers came before the body.
        assertThat(cutShort.responseHeaderValues("Retry-After")).containsExactly("5");
        assertThat(nothing.responseHeaderValues("Retry-After")).isEmpty();
    }

    @Test
    void a_malformed_response_keeps_the_whole_status_line_and_headers() {
        StatusLine statusLine = new StatusLine(200, Optional.of("OK"), Optional.of("HTTP/1.1"));

        Interaction interaction = Interaction.malformedResponse(TEST_CASE, REQUEST,
                new InteractionOutcome.MalformedResponse(
                        "declared Content-Length exceeds the bytes actually sent",
                        Optional.of(statusLine),
                        List.of(Header.of("Content-Type", "application/json")), Optional.empty()),
                Instant.now(), Duration.ZERO);

        InteractionOutcome.MalformedResponse outcome =
                (InteractionOutcome.MalformedResponse) interaction.outcome();
        assertThat(outcome.statusLine()).contains(statusLine);
        assertThat(outcome.headers()).extracting(Header::name).containsExactly("Content-Type");
    }

    @Test
    void a_malformed_response_keeps_its_partial_payload_and_content_length_header() {
        // Only 3 bytes actually arrived over the wire before the connection broke - nothing was
        // dropped by our own storage, so the partial payload carries no wireLength of its own, and
        // deliveredLength() falls back to the retained size. The gap between what the API promised
        // and what it delivered is visible by comparing deliveredLength() against the Content-Length
        // header - never size(), which is only safe to use directly here because nothing was
        // further truncated; see the next test for the case where that matters.
        Payload partial = Payload.of(new byte[] {1, 2, 3}, Payload.UNKNOWN_MEDIA_TYPE);

        Interaction interaction = Interaction.malformedResponse(TEST_CASE, REQUEST,
                new InteractionOutcome.MalformedResponse(
                        "declared Content-Length (10) exceeds the bytes actually sent (3)",
                        Optional.of(new StatusLine(200, Optional.empty(), Optional.empty())),
                        List.of(Header.of("Content-Length", "10")), Optional.of(partial)),
                Instant.now(), Duration.ZERO);

        InteractionOutcome.MalformedResponse outcome =
                (InteractionOutcome.MalformedResponse) interaction.outcome();
        assertThat(outcome.partial()).contains(partial);
        assertThat(outcome.partial().orElseThrow().wireLength()).isEmpty();
        assertThat(outcome.partial().orElseThrow().deliveredLength()).isEqualTo(3L);
        assertThat(outcome.headers()).extracting(Header::value).containsExactly("10");
    }

    @Test
    void a_malformed_response_with_a_blank_reason_is_refused() {
        assertThatIllegalArgumentException().isThrownBy(() -> Interaction.malformedResponse(
                TEST_CASE, REQUEST,
                new InteractionOutcome.MalformedResponse(" ", Optional.empty(), List.of(),
                        Optional.empty()),
                Instant.now(), Duration.ZERO));
    }

    @Test
    void a_transport_failure_carries_its_reason_and_no_response() {
        Interaction interaction = Interaction.transportFailure(TEST_CASE, REQUEST,
                "connection refused", Instant.now(), Duration.ofSeconds(1));

        assertThat(interaction.isAnswered()).isFalse();
        assertThat(interaction.response()).isEmpty();
        assertThat(((InteractionOutcome.TransportFailure) interaction.outcome()).reason())
                .isEqualTo("connection refused");
    }

    @Test
    void a_transport_failure_with_a_blank_reason_is_refused() {
        assertThatIllegalArgumentException().isThrownBy(() -> Interaction.transportFailure(
                TEST_CASE, REQUEST, " ", Instant.now(), Duration.ZERO));
    }

    @Test
    void timed_out_waiting_for_is_empty_unless_a_wait_is_given() {
        Interaction refused = Interaction.transportFailure(TEST_CASE, REQUEST,
                "connection refused", Instant.now(), Duration.ZERO);
        Interaction satOn = Interaction.transportFailure(TEST_CASE, REQUEST,
                "SocketTimeoutException: timeout",
                Optional.of(InteractionOutcome.TransportFailure.Wait.REPLY), Instant.now(),
                Duration.ofSeconds(30));

        assertThat(((InteractionOutcome.TransportFailure) refused.outcome()).timedOutWaitingFor())
                .isEmpty();
        assertThat(((InteractionOutcome.TransportFailure) satOn.outcome()).timedOutWaitingFor())
                .contains(InteractionOutcome.TransportFailure.Wait.REPLY);
        assertThat(satOn.statusCode()).isEmpty();
    }

    @Test
    void only_a_wait_for_the_reply_is_a_reply_timeout() {
        Interaction satOn = Interaction.transportFailure(TEST_CASE, REQUEST, "timeout",
                Optional.of(InteractionOutcome.TransportFailure.Wait.REPLY), Instant.now(),
                Duration.ofSeconds(30));
        Interaction neverConnected = Interaction.transportFailure(TEST_CASE, REQUEST,
                "Connect timed out",
                Optional.of(InteractionOutcome.TransportFailure.Wait.CONNECTION), Instant.now(),
                Duration.ofSeconds(10));
        Interaction refused = Interaction.transportFailure(TEST_CASE, REQUEST,
                "connection refused", Instant.now(), Duration.ZERO);
        Interaction answered = Interaction.answered(TEST_CASE, REQUEST,
                HttpResponseRecord.of(200), Instant.now(), Duration.ofSeconds(29));

        assertThat(satOn.isReplyTimeout()).isTrue();
        assertThat(neverConnected.isReplyTimeout()).isFalse();
        assertThat(refused.isReplyTimeout()).isFalse();
        assertThat(answered.isReplyTimeout()).isFalse();
    }

    @Test
    void a_null_timed_out_waiting_for_is_refused() {
        assertThatNullPointerException().isThrownBy(
                () -> new InteractionOutcome.TransportFailure("timed out", null));
    }

    @Test
    void a_negative_elapsed_is_refused() {
        assertThatIllegalArgumentException().isThrownBy(() -> Interaction.answered(TEST_CASE,
                REQUEST, HttpResponseRecord.of(200), Instant.now(), Duration.ofMillis(-1)));
    }

    @Test
    void each_interaction_gets_its_own_identifier() {
        Interaction first = Interaction.answered(TEST_CASE, REQUEST, HttpResponseRecord.of(200),
                Instant.now(), Duration.ZERO);
        Interaction second = Interaction.answered(TEST_CASE, REQUEST, HttpResponseRecord.of(200),
                Instant.now(), Duration.ZERO);

        assertThat(first.id()).isNotEqualTo(second.id());
    }

    @Test
    void a_switch_tells_the_three_outcomes_apart_without_a_default() {
        InteractionOutcome answered = new InteractionOutcome.Answered(HttpResponseRecord.of(200));
        InteractionOutcome malformed = new InteractionOutcome.MalformedResponse(
                "bad framing", Optional.empty(), List.of(), Optional.empty());
        InteractionOutcome failed =
                new InteractionOutcome.TransportFailure("timed out", Optional.empty());

        assertThat(describe(answered)).isEqualTo("answered: 200");
        assertThat(describe(malformed)).isEqualTo("malformed: bad framing");
        assertThat(describe(failed)).isEqualTo("failed: timed out");
    }

    @Test
    void a_malformed_response_with_a_null_optional_component_is_refused() {
        assertThatNullPointerException().isThrownBy(() -> new InteractionOutcome.MalformedResponse(
                "reason", null, List.of(), Optional.empty()));
        assertThatNullPointerException().isThrownBy(() -> new InteractionOutcome.MalformedResponse(
                "reason", Optional.empty(), null, Optional.empty()));
        assertThatNullPointerException().isThrownBy(() -> new InteractionOutcome.MalformedResponse(
                "reason", Optional.empty(), List.of(), null));
    }

    private static String describe(InteractionOutcome outcome) {
        return switch (outcome) {
            case InteractionOutcome.Answered a -> "answered: " + a.response().statusCode();
            case InteractionOutcome.MalformedResponse m -> "malformed: " + m.reason();
            case InteractionOutcome.TransportFailure f -> "failed: " + f.reason();
        };
    }
}
