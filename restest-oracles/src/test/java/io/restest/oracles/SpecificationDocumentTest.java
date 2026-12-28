package io.restest.oracles;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.model.ApiModel;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.ResponseModel;
import io.restest.core.schema.AnySchema;
import io.restest.oracles.SpecificationDocument.Shape;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class SpecificationDocumentTest {

    private final ApiModel pets = Specifications.pets();

    @Test
    void a_plain_trail_is_written() {
        Optional<String> pointer = trail(document().pointerToSchema(
                operation(OperationId.of("GET /pets")), declared("GET /pets", 200),
                "application/json"));

        assertThat(pointer)
                .contains("#/paths/~1pets/get/responses/200/content/application~1json/schema");
    }

    @Test
    void a_templated_path_is_escaped() {
        Optional<String> pointer = trail(document().pointerToSchema(
                operation(OperationId.of("GET /pets/{petId}")),
                declared("GET /pets/{petId}", 200), "application/json"));

        assertThat(pointer.orElseThrow()).contains("~1pets~1%7BpetId%7D");
    }

    @Test
    void a_status_spelled_differently_is_found() {
        Optional<String> pointer = trail(document().pointerToSchema(
                operation(OperationId.of("GET /kinds")), declared("GET /kinds", 201),
                "application/json"));

        assertThat(pointer.orElseThrow()).contains("/responses/2xx/");
    }

    @Test
    void a_media_type_spelled_differently_is_found() {
        Optional<String> pointer = trail(document().pointerToSchema(
                operation(OperationId.of("GET /pets/{petId}")),
                declared("GET /pets/{petId}", 404), "application/json"));

        assertThat(pointer.orElseThrow())
                .contains("/responses/default/content/Application~1JSON/schema");
    }

    @Test
    void a_reply_without_a_shape_has_no_trail() {
        assertThat(document().pointerToSchema(operation(OperationId.of("GET /unsaid")),
                declared("GET /unsaid", 200), "application/json"))
                .isEqualTo(Shape.Missing.NONE_GIVEN);
    }

    @Test
    void an_operation_outside_the_document_has_no_trail() {
        Operation notThere = Operation.of(HttpMethod.GET, "/not-there")
                .withResponses(List.of(ResponseModel.json("200", AnySchema.of())));

        assertThat(document().pointerToSchema(notThere, notThere.responses().get(0),
                "application/json")).isEqualTo(Shape.Missing.OUT_OF_REACH);
    }

    @Test
    void a_reply_written_as_a_word_has_no_trail() {
        Operation wordReply = Operation.of(HttpMethod.GET, "/wordreply")
                .withResponses(List.of(ResponseModel.json("200", AnySchema.of())));

        assertThat(document().pointerToSchema(wordReply, wordReply.responses().get(0),
                "application/json")).isEqualTo(Shape.Missing.OUT_OF_REACH);
    }

    @Test
    void a_reply_pointing_elsewhere_has_no_trail() {
        assertThat(document().pointerToSchema(operation(OperationId.of("GET /elsewhere")),
                declared("GET /elsewhere", 200), "application/json"))
                .isEqualTo(Shape.Missing.OUT_OF_REACH);
    }

    @Test
    void a_status_outside_the_document_has_no_trail() {
        ResponseModel notInTheDocument = ResponseModel.json("500", AnySchema.of());

        assertThat(document().pointerToSchema(operation(OperationId.of("GET /pets")),
                notInTheDocument, "application/json")).isEqualTo(Shape.Missing.OUT_OF_REACH);
    }

    @Test
    void a_reply_with_no_body_declared_has_no_trail() {
        assertThat(document().pointerToSchema(operation(OperationId.of("GET /noreply")),
                declared("GET /noreply", 200), "application/json"))
                .isEqualTo(Shape.Missing.OUT_OF_REACH);
    }

    @Test
    void a_media_type_outside_the_document_has_no_trail() {
        assertThat(document().pointerToSchema(operation(OperationId.of("GET /pets")),
                declared("GET /pets", 200), "application/xml"))
                .isEqualTo(Shape.Missing.OUT_OF_REACH);
    }

    @Test
    void a_declared_media_type_carrying_a_charset_is_matched() {
        assertThat(trail(document().pointerToSchema(operation(OperationId.of("GET /charsetkey")),
                declared("GET /charsetkey", 200), "application/json")).orElseThrow())
                .contains("application~1json%3B%20charset%3Dutf-8");
    }

    @Test
    void a_name_is_written_so_that_it_reads_back_as_itself() {
        Optional<String> pointer = trail(document().pointerToSchema(
                operation(OperationId.of("GET /problem")), declared("GET /problem", 200),
                "application/problem+json"));

        // The plus sign is escaped rather than kept. It is legal to keep, and whoever reads the
        // trail back would read it as a space, so the shape would be looked for under a name the
        // document never used.
        assertThat(pointer.orElseThrow()).contains("application~1problem%2Bjson");
        assertThat(pointer.orElseThrow()).doesNotContain("+");
    }

    @ParameterizedTest(name = "{0} reads back as {1}")
    @CsvSource({
            "'%7B',          '{'",
            "'%7Bid%7D',     '{id}'",
            "'a%2Bb',        'a+b'",
            "'%20',          ' '",
            "'%e2%9c%93',    '\u2713'",
            "'%E2%9C%93',    '\u2713'",
            "'a+b%20c',      'a+b c'",
            "'%0A',           '\n'",
            "'%09',           '\t'",
    })
    void escapes_are_undone(String written, String meant) {
        assertThat(SpecificationDocument.withoutPercentEscapes(written)).contains(meant);
    }

    @ParameterizedTest
    @ValueSource(strings = {"%", "%4", "%ZZ", "%4Z", "%Z4", "abc%", "a%2"})
    void a_broken_escape_reads_back_as_nothing(String written) {
        assertThat(SpecificationDocument.withoutPercentEscapes(written)).isEmpty();
    }

    @Test
    void a_name_with_no_escapes_has_nothing_to_undo() {
        assertThat(SpecificationDocument.withoutPercentEscapes("application/json")).isEmpty();
        assertThat(SpecificationDocument.withoutPercentEscapes("a+b")).isEmpty();
    }

    @Test
    void the_openapi_version_is_read() {
        assertThat(document().openApiVersion()).contains("3.0.3");
        assertThat(SpecificationDocument.of(Specifications.kinds31()).orElseThrow()
                .openApiVersion()).contains("3.1.0");
    }

    @Test
    void a_missing_or_unreadable_document_gives_nothing() {
        assertThat(SpecificationDocument.of(Specifications.petsWithoutItsDocument())).isEmpty();

        ApiModel broken = ApiModel.of("Broken", "1.0.0", List.of()).withDocument("{ not json");
        assertThat(SpecificationDocument.of(broken)).isEmpty();

        ApiModel notAnObject = ApiModel.of("Odd", "1.0.0", List.of()).withDocument("[]");
        assertThat(SpecificationDocument.of(notAnObject)).isEmpty();
    }

    @Test
    void the_text_is_handed_on_unchanged() {
        assertThat(document().text()).isEqualTo(pets.document().orElseThrow());
    }

    private SpecificationDocument document() {
        return SpecificationDocument.of(pets).orElseThrow();
    }

    private Operation operation(OperationId id) {
        return pets.operation(id).orElseThrow();
    }

    private ResponseModel declared(String id, int status) {
        return operation(OperationId.of(id)).responseFor(status).orElseThrow();
    }

    private static Optional<String> trail(Shape shape) {
        return shape instanceof Shape.At at ? Optional.of(at.trail()) : Optional.empty();
    }
}
