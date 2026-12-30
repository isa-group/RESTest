package io.restest.core.codec;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import io.restest.core.execution.BodyValue;
import io.restest.core.execution.Header;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.HttpResponseRecord;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.InteractionId;
import io.restest.core.execution.Intent;
import io.restest.core.execution.InteractionOutcome;
import io.restest.core.execution.Mutation;
import io.restest.core.execution.ParameterValue;
import io.restest.core.execution.Payload;
import io.restest.core.execution.SequenceStep;
import io.restest.core.execution.StatusLine;
import io.restest.core.execution.TestCase;
import io.restest.core.execution.ValueOrigin;
import io.restest.core.json.JsonException;
import io.restest.core.json.JsonText;
import io.restest.core.json.JsonValue;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.OperationId;
import io.restest.core.model.ParameterLocation;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class InteractionDocumentTest {

    @Test
    void an_answered_interaction_survives_the_round_trip() {
        Interaction original = answered();

        assertThat(InteractionDocument.toInteraction(InteractionDocument.of(original)))
                .isEqualTo(original);
    }

    @Test
    void a_malformed_response_survives_the_round_trip() {
        Interaction original = new Interaction(InteractionId.generate(), testCase(), request(),
                new InteractionOutcome.MalformedResponse("the reply stopped after 9 bytes",
                        Optional.of(new StatusLine(200, Optional.of("OK"), Optional.of("HTTP/1.1"))),
                        List.of(Header.of("Content-Length", "4096")),
                        Optional.of(Payload.partial("{\"id\": 7".getBytes(StandardCharsets.UTF_8),
                                "application/json", 4096))),
                Instant.parse("2026-09-13T10:00:00Z"), Duration.ofMillis(42));

        assertThat(InteractionDocument.toInteraction(InteractionDocument.of(original)))
                .isEqualTo(original);
    }

    @Test
    void a_transport_failure_survives_the_round_trip() {
        Interaction original = Interaction.transportFailure(testCase(), request(),
                "the connection was refused", Instant.EPOCH, Duration.ofMillis(7));

        Interaction read = InteractionDocument.toInteraction(InteractionDocument.of(original));

        assertThat(read).isEqualTo(original);
        assertThat(read.outcome()).isInstanceOf(InteractionOutcome.TransportFailure.class);
        assertThat(outcomeOf(InteractionDocument.of(original)).member("timedOutWaitingFor"))
                .describedAs("a failure that was no time limit says nothing about one, as it "
                        + "did before there was anything to say")
                .isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"CONNECTION, connection", "REPLY, reply"})
    void a_timeout_survives_the_round_trip_with_its_wait(InteractionOutcome.TransportFailure.Wait wait,
            String written) {
        Interaction original = Interaction.transportFailure(testCase(), request(),
                "SocketTimeoutException: timeout", Optional.of(wait), Instant.EPOCH,
                Duration.ofSeconds(30));

        JsonValue document = InteractionDocument.of(original);

        assertThat(InteractionDocument.toInteraction(document)).isEqualTo(original);
        assertThat(outcomeOf(document).member("timedOutWaitingFor"))
                .contains(JsonValue.of(written));
    }

    @Test
    void an_unknown_wait_is_refused() {
        String written = JsonText.write(InteractionDocument.of(Interaction.transportFailure(
                testCase(), request(), "timeout",
                Optional.of(InteractionOutcome.TransportFailure.Wait.REPLY), Instant.EPOCH,
                Duration.ofSeconds(30)))).replace("\"reply\"", "\"request\"");

        assertThatExceptionOfType(JsonException.class)
                .isThrownBy(() -> InteractionDocument.toInteraction(JsonText.read(written)))
                .withMessageContaining("'request'");
    }

    private static JsonValue.JsonObject outcomeOf(JsonValue document) {
        return (JsonValue.JsonObject) ((JsonValue.JsonObject) document).member("outcome")
                .orElseThrow();
    }

    @Test
    void every_kind_of_value_origin_survives() {
        InteractionId earlier = InteractionId.generate();
        TestCase testCase = TestCase.of(OperationId.of("POST /pets"), List.of(
                ParameterValue.of("status", ParameterLocation.QUERY, JsonValue.of("sold"),
                        ValueOrigin.DECLARED),
                ParameterValue.of("limit", ParameterLocation.QUERY, JsonValue.of(10),
                        new ValueOrigin.Generated("random")),
                ParameterValue.of("ownerId", ParameterLocation.PATH, JsonValue.of(3),
                        new ValueOrigin.Derived(earlier, "the id of the owner just created"))));
        Interaction original = Interaction.answered(testCase, request(),
                HttpResponseRecord.of(201), Instant.EPOCH, Duration.ofMillis(5));

        Interaction read = InteractionDocument.toInteraction(InteractionDocument.of(original));

        assertThat(read.testCase().parameterValues())
                .extracting(ParameterValue::origin)
                .containsExactly(ValueOrigin.DECLARED, new ValueOrigin.Generated("random"),
                        new ValueOrigin.Derived(earlier, "the id of the owner just created"));
    }

    @Test
    void which_statement_a_value_came_from_survives() {
        TestCase testCase = TestCase.of(OperationId.of("GET /owners/{ownerId}"), List.of(
                ParameterValue.of("ownerId", ParameterLocation.PATH, JsonValue.of(1),
                        ValueOrigin.declared(ValueOrigin.Declared.Statement.EXAMPLE)),
                ParameterValue.of("status", ParameterLocation.QUERY, JsonValue.of("sold"),
                        ValueOrigin.declared(ValueOrigin.Declared.Statement.ENUMERATION)),
                ParameterValue.of("limit", ParameterLocation.QUERY, JsonValue.of(10),
                        ValueOrigin.declared(ValueOrigin.Declared.Statement.DEFAULT))));
        Interaction original = Interaction.answered(testCase, request(),
                HttpResponseRecord.of(200), Instant.EPOCH, Duration.ofMillis(5));

        Interaction read = InteractionDocument.toInteraction(InteractionDocument.of(original));

        assertThat(read.testCase().parameterValues()).extracting(ParameterValue::origin)
                .containsExactly(
                        ValueOrigin.declared(ValueOrigin.Declared.Statement.EXAMPLE),
                        ValueOrigin.declared(ValueOrigin.Declared.Statement.ENUMERATION),
                        ValueOrigin.declared(ValueOrigin.Declared.Statement.DEFAULT));
    }

    @Test
    void a_declared_value_without_a_statement_still_reads() {
        TestCase testCase = TestCase.of(OperationId.of("GET /pets"), List.of(
                ParameterValue.of("status", ParameterLocation.QUERY, JsonValue.of("sold"),
                        ValueOrigin.declared(ValueOrigin.Declared.Statement.ENUMERATION))));
        JsonValue.JsonObject written = (JsonValue.JsonObject) InteractionDocument.of(
                Interaction.answered(testCase, request(), HttpResponseRecord.of(200),
                        Instant.EPOCH, Duration.ofMillis(5)));

        assertThat(JsonText.write(written))
                .describedAs("which statement a value came from is written down")
                .contains("\"stated\":\"enumeration\"");

        Interaction older = InteractionDocument.toInteraction(
                JsonText.read(JsonText.write(written)
                        .replace(",\"stated\":\"enumeration\"", "")));

        assertThat(older.testCase().parameterValues()).extracting(ParameterValue::origin)
                .describedAs("an older run says the document stated the value, and no more")
                .containsExactly(ValueOrigin.DECLARED);
    }

    @Test
    void the_intent_and_the_mutation_survive() {
        Mutation change = new Mutation(InteractionId.generate(), "dropRequired",
                ParameterLocation.QUERY, "limit", "left out the required query parameter 'limit'");
        TestCase changed = TestCase.changed(OperationId.of("GET /pets"), List.of(),
                Optional.empty(), Intent.REFUSAL_EXPECTED, change);
        Interaction original = Interaction.answered(changed, request(),
                HttpResponseRecord.of(400), Instant.EPOCH, Duration.ofMillis(5));

        Interaction read = InteractionDocument.toInteraction(InteractionDocument.of(original));

        assertThat(read).isEqualTo(original);
        assertThat(read.testCase().intent()).isEqualTo(Intent.REFUSAL_EXPECTED);
        assertThat(read.testCase().mutation()).contains(change);
    }

    @Test
    void a_sequence_step_and_the_interactions_it_follows_survive() {
        InteractionId creation = InteractionId.generate();
        InteractionId deletion = InteractionId.generate();
        SequenceStep step = new SequenceStep("readAfterDelete", 4, List.of(creation, deletion),
                "read the pet the API said it deleted; it should be gone");
        TestCase read = TestCase.stepOf(OperationId.of("GET /pets/{petId}"), List.of(),
                Optional.empty(), Intent.REFUSAL_EXPECTED, step);
        Interaction original = Interaction.answered(read, request(),
                HttpResponseRecord.of(404), Instant.EPOCH, Duration.ofMillis(5));

        Interaction back = InteractionDocument.toInteraction(InteractionDocument.of(original));

        assertThat(back).isEqualTo(original);
        assertThat(back.testCase().sequence()).contains(step);
        assertThat(JsonText.write(InteractionDocument.of(original)))
                .contains("\"sequence\":{\"shape\":\"readAfterDelete\",\"step\":4,\"follows\":[\""
                        + creation.value() + "\",\"" + deletion.value() + "\"]");
    }

    @Test
    void every_intent_without_a_mutation_survives_and_pushing_is_written_as_the_files_word() {
        for (Intent intent : List.of(Intent.ACCEPTABLE, Intent.UNKNOWN, Intent.PUSHING)) {
            TestCase testCase = TestCase.of(OperationId.of("GET /pets"), List.of(),
                    Optional.empty(), intent);
            Interaction original = Interaction.answered(testCase, request(),
                    HttpResponseRecord.of(200), Instant.EPOCH, Duration.ofMillis(5));

            assertThat(InteractionDocument.toInteraction(InteractionDocument.of(original))
                    .testCase().intent()).isEqualTo(intent);
        }
        assertThat(JsonText.write(InteractionDocument.of(Interaction.answered(
                TestCase.of(OperationId.of("GET /pets"), List.of(), Optional.empty(),
                        Intent.PUSHING), request(), HttpResponseRecord.of(200), Instant.EPOCH,
                Duration.ofMillis(5)))))
                .describedAs("the word is the file's own, not the name in the code")
                .contains("\"intent\":\"pushing\"")
                .doesNotContain("\"mutation\"");
    }

    @Test
    void a_test_case_without_an_intent_still_reads() {
        String written = JsonText.write(InteractionDocument.of(answered()))
                .replace(",\"intent\":\"unknown\"", "");

        assertThat(written).doesNotContain("intent");
        Interaction older = InteractionDocument.toInteraction(JsonText.read(written));

        assertThat(older.testCase().intent())
                .describedAs("every request built then expected nothing in particular")
                .isEqualTo(Intent.UNKNOWN);
        assertThat(older.testCase().mutation()).isEmpty();
        assertThat(older.testCase().sequence())
                .describedAs("and every request built then stood alone")
                .isEmpty();
    }

    @Test
    void an_unrecognised_intent_is_refused() {
        String written = JsonText.write(InteractionDocument.of(answered()))
                .replace("\"intent\":\"unknown\"", "\"intent\":\"hopeful\"");

        assertThatExceptionOfType(JsonException.class)
                .isThrownBy(() -> InteractionDocument.toInteraction(JsonText.read(written)))
                .withMessageContaining("hopeful");
    }

    @Test
    void an_unrecognised_statement_is_refused() {
        TestCase testCase = TestCase.of(OperationId.of("GET /pets"), List.of(
                ParameterValue.of("status", ParameterLocation.QUERY, JsonValue.of("sold"),
                        ValueOrigin.declared(ValueOrigin.Declared.Statement.EXAMPLE))));
        String written = JsonText.write(InteractionDocument.of(
                Interaction.answered(testCase, request(), HttpResponseRecord.of(200),
                        Instant.EPOCH, Duration.ofMillis(5))))
                .replace("\"stated\":\"example\"", "\"stated\":\"a horoscope\"");

        assertThatExceptionOfType(JsonException.class)
                .isThrownBy(() -> InteractionDocument.toInteraction(JsonText.read(written)))
                .withMessageContaining("a horoscope");
    }

    @Test
    void a_request_body_survives() {
        TestCase testCase = TestCase.of(OperationId.of("POST /pets"), List.of(),
                new BodyValue("application/json",
                        JsonValue.object(Map.of("name", JsonValue.of("Rex"))),
                        new ValueOrigin.Generated("random")));
        Interaction original = Interaction.answered(testCase, request(),
                HttpResponseRecord.of(201), Instant.EPOCH, Duration.ofMillis(5));

        Interaction read = InteractionDocument.toInteraction(InteractionDocument.of(original));

        assertThat(read.testCase().body()).contains(testCase.body().orElseThrow());
    }

    @Test
    void a_body_sent_as_exact_text_survives_even_when_empty() {
        BodyValue made = new BodyValue("application/json",
                JsonValue.object(Map.of("name", JsonValue.of("Rex"))),
                new ValueOrigin.Generated("random"));
        for (String text : List.of("{\"name\":\"Re", "")) {
            TestCase testCase = TestCase.of(OperationId.of("POST /pets"), List.of(),
                    made.withTextSent("application/json", text));
            Interaction original = Interaction.answered(testCase, request(),
                    HttpResponseRecord.of(400), Instant.EPOCH, Duration.ofMillis(5));

            Interaction read = InteractionDocument.toInteraction(InteractionDocument.of(original));

            assertThat(read.testCase().body()).contains(testCase.body().orElseThrow());
            assertThat(read.testCase().body().orElseThrow().sentAs()).contains(text);
        }
    }

    @Test
    void a_body_sent_as_another_media_type_survives_and_is_trimmed_like_any_other() {
        BodyValue sent = new BodyValue("application/json",
                JsonValue.object(Map.of("name", JsonValue.of("Rex"))),
                new ValueOrigin.Generated("random")).withTextSent("text/plain", "[".repeat(40));
        TestCase testCase = TestCase.of(OperationId.of("POST /pets"), List.of(), sent);
        Interaction original = Interaction.answered(testCase, request(),
                HttpResponseRecord.of(415), Instant.EPOCH, Duration.ofMillis(5));

        Interaction whole = InteractionDocument.toInteraction(InteractionDocument.of(original));
        JsonValue.JsonObject trimmed = member(member((JsonValue.JsonObject) InteractionDocument.of(
                original, 10), "testCase"), "body");

        assertThat(whole.testCase().body()).contains(sent);
        assertThat(trimmed.member("sentAs")).contains(JsonValue.of("[".repeat(10)));
        assertThat(trimmed.member("sentAsBytes")).contains(JsonValue.of(40));
        assertThat(member(member((JsonValue.JsonObject) InteractionDocument.of(original, 100),
                "testCase"), "body").member("sentAsBytes"))
                .describedAs("nothing to say when nothing was cut").isEmpty();
    }

    @Test
    void a_body_sent_as_its_value_stores_no_text() {
        TestCase testCase = TestCase.of(OperationId.of("POST /pets"), List.of(),
                new BodyValue("application/json", JsonValue.object(Map.of()),
                        ValueOrigin.DECLARED));
        Interaction original = Interaction.answered(testCase, request(),
                HttpResponseRecord.of(201), Instant.EPOCH, Duration.ofMillis(5));

        JsonValue.JsonObject written = (JsonValue.JsonObject) InteractionDocument.of(original);

        assertThat(member(member(written, "testCase"), "body").member("sentAs")).isEmpty();
        assertThat(InteractionDocument.toInteraction(written).testCase().body().orElseThrow()
                .sentAs()).isEmpty();
    }

    @Test
    void a_text_body_is_written_as_text() {
        JsonValue.JsonObject written = (JsonValue.JsonObject) InteractionDocument.of(answered());
        JsonValue.JsonObject body = member(member(written, "outcome"), "body");

        assertThat(body.member("text")).contains(JsonValue.of("{\"id\": 7}"));
        assertThat(body.member("base64")).isEmpty();
    }

    @Test
    void a_binary_body_is_written_as_base64() {
        byte[] notText = {(byte) 0xFF, (byte) 0xFE, 0x00, 0x01};
        Interaction original = Interaction.answered(testCase(), request(),
                new HttpResponseRecord(StatusLine.of(200), List.of(),
                        Optional.of(Payload.of(notText, "image/png"))),
                Instant.EPOCH, Duration.ofMillis(5));

        JsonValue.JsonObject written = (JsonValue.JsonObject) InteractionDocument.of(original);
        JsonValue.JsonObject body = member(member(written, "outcome"), "body");

        assertThat(body.member("base64")).contains(JsonValue.of("//4AAQ=="));
        assertThat(body.member("text")).isEmpty();
        assertThat(InteractionDocument.toInteraction(written)).isEqualTo(original);
    }

    @Test
    void a_truncated_body_keeps_its_delivered_length() {
        Interaction original = Interaction.answered(testCase(), request(),
                new HttpResponseRecord(StatusLine.of(200), List.of(),
                        Optional.of(Payload.partial("abc".getBytes(StandardCharsets.UTF_8),
                                "text/plain", 9000))),
                Instant.EPOCH, Duration.ofMillis(5));

        Interaction read = InteractionDocument.toInteraction(InteractionDocument.of(original));

        assertThat(read.response().orElseThrow().body().orElseThrow().truncated()).isTrue();
        assertThat(read.response().orElseThrow().body().orElseThrow().deliveredLength())
                .isEqualTo(9000);
    }

    @Test
    void a_body_over_most_body_bytes_keeps_its_start_and_its_delivered_length() {
        String reply = "x".repeat(5000);
        Interaction original = Interaction.answered(testCase(), request(),
                new HttpResponseRecord(StatusLine.of(200), List.of(),
                        Optional.of(Payload.text(reply, "text/plain"))),
                Instant.EPOCH, Duration.ofMillis(5));

        Interaction read = InteractionDocument.toInteraction(InteractionDocument.of(original, 100));

        Payload body = read.response().orElseThrow().body().orElseThrow();
        assertThat(body.size())
                .describedAs("somewhere that has to stay small enough to open keeps only the start")
                .isEqualTo(100);
        assertThat(body.deliveredLength())
                .describedAs("and says how much really arrived, so our trimming is never mistaken "
                        + "for the API having sent less than it did")
                .isEqualTo(5000);
        assertThat(body.truncated()).isTrue();
    }

    @Test
    void a_trimmed_body_is_cut_between_characters_not_through_one() {
        // Three bytes per character, so a limit of ten falls in the middle of the fourth one.
        String reply = "€".repeat(100);
        Interaction original = Interaction.answered(testCase(), request(),
                new HttpResponseRecord(StatusLine.of(200), List.of(),
                        Optional.of(Payload.text(reply, "text/plain"))),
                Instant.EPOCH, Duration.ofMillis(5));

        Interaction read = InteractionDocument.toInteraction(InteractionDocument.of(original, 10));

        Payload body = read.response().orElseThrow().body().orElseThrow();
        assertThat(new String(body.content(), StandardCharsets.UTF_8))
                .describedAs("cut through a character, what is kept stops being text at all and is "
                        + "written out as letters and digits nobody can read")
                .isEqualTo("€€€");
    }

    @Test
    void a_body_under_most_body_bytes_is_kept_whole_and_not_truncated() {
        // The same interaction throughout: each call to answered() mints a fresh identifier.
        Interaction original = answered();

        Interaction read = InteractionDocument.toInteraction(
                InteractionDocument.of(original, 10_000));

        assertThat(read.response().orElseThrow().body().orElseThrow().truncated()).isFalse();
        assertThat(read).isEqualTo(original);
    }

    @Test
    void sent_at_and_elapsed_are_written_in_iso_8601() {
        JsonValue.JsonObject written = (JsonValue.JsonObject) InteractionDocument.of(answered());

        assertThat(written.member("sentAt")).contains(JsonValue.of("2026-09-13T10:00:00Z"));
        assertThat(written.member("elapsed")).contains(JsonValue.of("PT0.042S"));
    }

    @Test
    void text_that_is_not_an_interaction_is_refused() {
        assertThatExceptionOfType(JsonException.class)
                .isThrownBy(() ->
                        InteractionDocument.toInteraction(JsonValue.of("not a document")));
    }

    @Test
    void a_document_missing_a_part_is_refused_naming_it() {
        JsonValue.JsonObject complete = (JsonValue.JsonObject) InteractionDocument.of(answered());
        Map<String, JsonValue> without = new LinkedHashMap<>(complete.members());
        without.remove("request");

        assertThatExceptionOfType(JsonException.class)
                .isThrownBy(() -> InteractionDocument.toInteraction(JsonValue.object(without)))
                .withMessageContaining("request");
    }

    @Test
    void an_unknown_outcome_is_refused() {
        JsonValue.JsonObject complete = (JsonValue.JsonObject) InteractionDocument.of(answered());
        Map<String, JsonValue> broken = new LinkedHashMap<>(complete.members());
        broken.put("outcome", JsonValue.object(Map.of("kind", JsonValue.of("something else"))));

        assertThatExceptionOfType(JsonException.class)
                .isThrownBy(() -> InteractionDocument.toInteraction(JsonValue.object(broken)));
    }

    private static Interaction answered() {
        return Interaction.answered(testCase(), request(),
                new HttpResponseRecord(StatusLine.of(200),
                        List.of(Header.of("Content-Type", "application/json")),
                        Optional.of(Payload.text("{\"id\": 7}", "application/json"))),
                Instant.parse("2026-09-13T10:00:00Z"), Duration.ofMillis(42));
    }

    private static TestCase testCase() {
        return TestCase.of(OperationId.of("GET /pets/{petId}"), List.of(
                ParameterValue.of("petId", ParameterLocation.PATH, JsonValue.of(7),
                        new ValueOrigin.Generated("random"))));
    }

    private static HttpRequestRecord request() {
        return new HttpRequestRecord(HttpMethod.GET, "https://api.example/pets/7",
                List.of(Header.of("Accept", "application/json")), Optional.empty());
    }

    private static JsonValue.JsonObject member(JsonValue.JsonObject parent, String name) {
        return (JsonValue.JsonObject) parent.member(name).orElseThrow();
    }
}
