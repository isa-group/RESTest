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

    @ParameterizedTest
    @CsvSource({
            "GET /pets/{petId}, 200, application/json, ~1pets~1%7BpetId%7D",
            "GET /kinds,        201, application/json, /responses/2xx/",
            "GET /pets/{petId}, 404, application/json, /responses/default/content/Application~1JSON/schema",
            "GET /charsetkey,   200, application/json, application~1json%3B%20charset%3Dutf-8"})
    void the_trail_keeps_the_spelling_of_the_document_escaped(String operation, int status,
            String mediaType, String segment) {
        Optional<String> pointer = trail(document().pointerToSchema(
                operation(OperationId.of(operation)), declared(operation, status), mediaType));

        assertThat(pointer.orElseThrow()).contains(segment);
    }

    @ParameterizedTest
    @CsvSource({
            "GET /unsaid,    application/json, NONE_GIVEN",
            "GET /elsewhere, application/json, OUT_OF_REACH",
            "GET /noreply,   application/json, OUT_OF_REACH",
            "GET /pets,      application/xml,  OUT_OF_REACH"})
    void a_response_without_a_reachable_shape_has_no_trail(String operation, String mediaType,
            Shape.Missing missing) {
        assertThat(document().pointerToSchema(operation(OperationId.of(operation)),
                declared(operation, 200), mediaType))
                .isEqualTo(missing);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/not-there", "/wordreply"})
    void an_operation_the_document_cannot_lead_to_has_no_trail(String path) {
        Operation notReached = Operation.of(HttpMethod.GET, path)
                .withResponses(List.of(ResponseModel.json("200", AnySchema.of())));

        assertThat(document().pointerToSchema(notReached, notReached.responses().get(0),
                "application/json")).isEqualTo(Shape.Missing.OUT_OF_REACH);
    }

    @Test
    void a_status_outside_the_document_has_no_trail() {
        ResponseModel notInTheDocument = ResponseModel.json("500", AnySchema.of());

        assertThat(document().pointerToSchema(operation(OperationId.of("GET /pets")),
                notInTheDocument, "application/json")).isEqualTo(Shape.Missing.OUT_OF_REACH);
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
    @ValueSource(strings = {"%", "%4", "%ZZ", "%4Z", "%Z4", "abc%", "a%2", "application/json", "a+b"})
    void a_name_without_a_whole_escape_reads_back_as_nothing(String written) {
        assertThat(SpecificationDocument.withoutPercentEscapes(written)).isEmpty();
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
