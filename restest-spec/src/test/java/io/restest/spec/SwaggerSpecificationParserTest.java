package io.restest.spec;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.model.ApiModel;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.SpecificationIssue;
import io.restest.core.schema.CanonicalSchema;
import io.restest.core.schema.NumberSchema;
import io.restest.core.schema.SchemaReference;
import io.restest.core.schema.StringSchema;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SwaggerSpecificationParserTest {

    private final SwaggerSpecificationParser parser = new SwaggerSpecificationParser();

    @Test
    void a_file_larger_than_most_bytes_read_is_one_issue_naming_that_setting(@TempDir Path directory) throws Exception {
        Path document = directory.resolve("openapi.yaml");
        Files.writeString(document, """
                openapi: 3.0.3
                info: {title: Small API, version: "1.0"}
                paths:
                  /pets:
                    get:
                      operationId: listPets
                      responses: {"200": {description: ok}}
                """);

        ApiModel whole = parser.parse(document.toString());
        ApiModel cut = new SwaggerSpecificationParser(
                new io.restest.core.settings.DocumentSettings(java.time.Duration.ofSeconds(1), 20))
                .parse(document.toString());

        assertThat(whole.operations()).isNotEmpty();
        assertThat(cut.operations()).isEmpty();
        assertThat(cut.issues()).singleElement().asString()
                .describedAs("a description the tool cut short is not a description somebody "
                        + "wrote wrongly, and saying so is the difference between fixing a file "
                        + "and hunting for a mistake that is not there")
                .contains("larger than this run will read")
                .contains("document.mostBytesRead");
    }

    @Test
    void a_3_0_document_from_the_priority_corpus_reads_with_no_issue() {
        ApiModel api = parser.parse("specifications/restleague-2027/pet-clinic/openapi.yaml");

        assertThat(api.operations()).isNotEmpty();
        assertThat(api.title()).isNotBlank();
        // Its resources combine shapes, which were once reported twice: against the named schema
        // and against every operation that reached it.
        assertThat(api.issues()).isEmpty();
    }

    @Test
    void a_2_0_body_parameter_becomes_a_required_request_body() {
        ApiModel api = parser.parse("specifications/community/Petstore/openapi.yaml");

        assertThat(api.operations()).isNotEmpty();
        Operation addPet = api.operation(OperationId.of("addPet")).orElseThrow();
        assertThat(addPet.method()).isEqualTo(HttpMethod.POST);
        assertThat(addPet.requestBody()).isPresent();
        assertThat(addPet.requestBody().orElseThrow().required()).isTrue();
        CanonicalSchema body = addPet.requestBody().orElseThrow().schemaFor("application/json")
                .orElseThrow();
        assertThat(body).isEqualTo(SchemaReference.to("Pet"));
    }

    @Test
    void a_3_1_nullable_type_array_numeric_exclusive_minimum_and_examples_are_read() {
        ApiModel api = parser.parse("specifications/fixtures/oas31-traps/openapi.yaml");

        assertThat(api.isComplete()).isTrue();
        CanonicalSchema account = api.schema("Account").orElseThrow();
        assertThat(account).isInstanceOf(io.restest.core.schema.ObjectSchema.class);
        io.restest.core.schema.ObjectSchema accountSchema = (io.restest.core.schema.ObjectSchema) account;

        StringSchema displayName = (StringSchema) accountSchema.property("displayName").orElseThrow();
        assertThat(displayName.metadata().nullable()).isTrue();

        NumberSchema balance = (NumberSchema) accountSchema.property("balance").orElseThrow();
        assertThat(balance.exclusiveMinimum()).contains(java.math.BigDecimal.ZERO);

        assertThat(displayName.metadata().examples())
                .describedAs("3.1 writes sample values as a list, where 3.0 wrote a single one")
                .containsExactly(io.restest.core.json.JsonValue.of("Jane Doe"),
                        io.restest.core.json.JsonValue.NULL);
    }

    @Test
    void a_dangling_reference_resolves_to_nothing_and_drops_no_operation() {
        ApiModel api = parser.parse("specifications/fixtures/malformed/openapi.yaml");

        Operation attachGadget = api.operation(OperationId.of("attachGadget")).orElseThrow();
        CanonicalSchema requestSchema = attachGadget.requestBody().orElseThrow()
                .schemaFor("application/json").orElseThrow();
        assertThat(requestSchema).isEqualTo(SchemaReference.to("Gadget"));
        assertThat(api.resolve((SchemaReference) requestSchema)).isEmpty();
        assertThat(api.operation(OperationId.of("listWidgets"))).isPresent();
    }

    @Test
    void a_3_2_document_is_one_issue_naming_its_version_and_no_operation() {
        ApiModel api = parser.parse("specifications/fixtures/unsupported-version/openapi.yaml");

        assertThat(api.operations()).isEmpty();
        assertThat(api.issues()).hasSize(1);
        SpecificationIssue issue = api.issues().get(0);
        assertThat(issue.effect()).isEqualTo(SpecificationIssue.Effect.DOCUMENT);
        assertThat(issue.message()).contains("3.2");
    }

    @ParameterizedTest
    @ValueSource(strings = {"specifications/fixtures/unparseable/openapi.yaml", "specifications/does/not/exist.yaml"})
    void a_document_that_cannot_be_read_is_one_issue_and_no_operation(String location) {
        ApiModel api = parser.parse(location);

        assertThat(api.operations()).isEmpty();
        assertThat(api.issues()).hasSize(1);
        assertThat(api.issues().get(0).effect()).isEqualTo(SpecificationIssue.Effect.DOCUMENT);
    }
}
