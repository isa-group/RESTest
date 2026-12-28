package io.restest.spec;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.json.JsonValue;
import io.restest.core.model.ApiModel;
import io.restest.core.model.OperationId;
import io.restest.core.model.Parameter;
import io.restest.core.model.ParameterLocation;
import io.restest.core.model.SpecificationIssue;
import io.restest.core.schema.CanonicalSchema;
import io.restest.core.schema.ObjectSchema;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MalformedDocumentTest {

    private final SwaggerSpecificationParser parser = new SwaggerSpecificationParser();

    @Test
    void a_parameter_with_no_name_degrades_its_operation_not_the_document(@TempDir Path dir) throws Exception {
        ApiModel api = parse(dir, """
                openapi: 3.0.0
                info: {title: t, version: '1'}
                paths:
                  /widgets:
                    get:
                      parameters:
                        - in: query
                          schema: {type: string}
                      responses: {'200': {description: ok}}
                """);

        assertThat(api.operations()).hasSize(1);
        assertThat(api.issues())
                .describedAs("beside the backend's own message about the same gap")
                .anySatisfy(issue -> assertThat(issue.effect())
                        .isEqualTo(SpecificationIssue.Effect.DEGRADED));
    }

    @Test
    void a_server_with_no_url_is_dropped_and_reported(@TempDir Path dir) throws Exception {
        ApiModel withoutUrl = parse(dir, """
                openapi: 3.0.0
                info: {title: t, version: '1'}
                servers:
                  - description: "no url here"
                paths: {}
                """);
        ApiModel withBlankUrl = parse(dir, """
                openapi: 3.0.0
                info: {title: t, version: '1'}
                servers:
                  - url: ""
                paths: {}
                """);

        assertThat(withoutUrl.servers()).isEmpty();
        assertThat(withBlankUrl.servers()).isEmpty();
        assertThat(withoutUrl.issues())
                .anySatisfy(issue -> {
                    assertThat(issue.location()).isEqualTo("servers[0]");
                    assertThat(issue.message()).contains("names no address");
                });
        assertThat(withBlankUrl.issues())
                .anySatisfy(issue -> assertThat(issue.location()).isEqualTo("servers[0]"));
    }

    @Test
    void a_malformed_url_location_is_one_issue_and_no_operation() {
        ApiModel api = parser.parse("http://exam ple.com/openapi.yaml");

        assertThat(api.operations()).isEmpty();
        assertThat(api.issues()).hasSize(1);
        assertThat(api.issues().get(0).effect()).isEqualTo(SpecificationIssue.Effect.DOCUMENT);
    }

    @Test
    void an_unresolved_request_body_reference_is_reported(@TempDir Path dir) throws Exception {
        ApiModel api = parse(dir, """
                openapi: 3.0.0
                info: {title: t, version: '1'}
                paths:
                  /widgets:
                    post:
                      requestBody:
                        $ref: '#/components/requestBodies/Missing'
                      responses: {'200': {description: ok}}
                """);

        assertThat(api.isComplete()).isFalse();
        assertThat(api.operation(io.restest.core.model.OperationId.of("POST /widgets"))
                .orElseThrow().requestBody()).isEmpty();
    }

    @Test
    void a_reference_to_an_unreadable_schema_degrades_and_names_the_schema(@TempDir Path dir) throws Exception {
        ApiModel api = parse(dir, """
                openapi: 3.0.0
                info: {title: t, version: '1'}
                paths:
                  /widgets:
                    post:
                      requestBody:
                        content:
                          application/json:
                            schema: {$ref: '#/components/schemas/Pet'}
                      responses: {'200': {description: ok}}
                components:
                  schemas:
                    Pet:
                      not:
                        type: object
                """);

        assertThat(api.operations()).hasSize(1);
        assertThat(api.issues())
                .anySatisfy(issue -> assertThat(issue.effect())
                        .isEqualTo(SpecificationIssue.Effect.DEGRADED));
        assertThat(api.issues())
                .anySatisfy(issue -> assertThat(issue.location()).contains("Pet"));
    }

    @Test
    void a_reference_to_a_combined_schema_is_read_whole_with_no_issue(@TempDir Path dir) throws Exception {
        ApiModel api = parse(dir, """
                openapi: 3.0.0
                info: {title: t, version: '1'}
                paths:
                  /widgets:
                    post:
                      requestBody:
                        content:
                          application/json:
                            schema: {$ref: '#/components/schemas/Pet'}
                      responses: {'200': {description: ok}}
                components:
                  schemas:
                    Named:
                      type: object
                      properties: {name: {type: string}}
                    Pet:
                      allOf:
                        - $ref: '#/components/schemas/Named'
                        - type: object
                          properties: {id: {type: integer}}
                """);

        assertThat(api.operations()).hasSize(1);
        assertThat(api.issues()).isEmpty();
        assertThat(api.schemas().get("Pet")).asInstanceOf(
                        org.assertj.core.api.InstanceOfAssertFactories.type(
                                io.restest.core.schema.ObjectSchema.class))
                .extracting(io.restest.core.schema.ObjectSchema::properties)
                .asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.MAP)
                .containsOnlyKeys("name", "id");
    }

    @Test
    void an_inline_parameter_overrides_a_referenced_path_level_one(@TempDir Path dir) throws Exception {
        ApiModel api = parse(dir, """
                openapi: 3.0.0
                info: {title: t, version: '1'}
                paths:
                  /widgets/{id}:
                    parameters:
                      - $ref: '#/components/parameters/Id'
                    get:
                      parameters:
                        - name: id
                          in: path
                          required: true
                          schema: {type: integer}
                      responses: {'200': {description: ok}}
                components:
                  parameters:
                    Id:
                      name: id
                      in: path
                      required: true
                      schema: {type: string}
                """);

        assertThat(api.operations()).hasSize(1);
        assertThat(api.operations().get(0).parameters()).hasSize(1);
    }

    @Test
    void a_multi_type_union_degrades_with_one_issue_and_keeps_its_response(@TempDir Path dir) throws Exception {
        ApiModel api = parse(dir, """
                openapi: 3.1.0
                info: {title: t, version: '1'}
                paths:
                  /widgets:
                    get:
                      responses:
                        '200':
                          description: ok
                          content:
                            application/json:
                              schema:
                                type: [string, integer]
                """);

        assertThat(api.operations()).hasSize(1);
        assertThat(api.operations().get(0).responses()).hasSize(1);
        assertThat(api.issues()).hasSize(1);
        assertThat(api.issues().get(0).effect()).isEqualTo(SpecificationIssue.Effect.DEGRADED);
    }

    @Test
    void a_junk_response_key_degrades_only_that_response(@TempDir Path dir) throws Exception {
        ApiModel api = parse(dir, """
                openapi: 3.0.0
                info: {title: t, version: '1'}
                paths:
                  /widgets:
                    get:
                      responses:
                        '200 OK': {description: ok}
                        '200': {description: also ok}
                """);

        assertThat(api.operations()).hasSize(1);
        assertThat(api.operations().get(0).responses()).hasSize(1);
        assertThat(api.issues()).hasSize(1);
        assertThat(api.issues().get(0).effect()).isEqualTo(SpecificationIssue.Effect.DEGRADED);
        assertThat(api.issues().get(0).location())
                .describedAs("said of the reply, not of the operation")
                .isEqualTo("paths./widgets.get.responses.200 OK");
        assertThat(api.readInPart(OperationId.of("GET /widgets")))
                .describedAs("the reply it could not read may declare what looks undeclared")
                .isTrue();
    }

    @Test
    void a_pre_release_version_tag_is_accepted(@TempDir Path dir) throws Exception {
        assertThat(parse(dir, "openapi: 3.0.1-rc1\ninfo: {title: t, version: '1'}\npaths: {}\n")
                .isComplete()).isTrue();
    }

    @Test
    void a_loosely_spelled_version_is_gated_in_but_reported_by_the_backend(@TempDir Path dir)
            throws Exception {
        // YAML reads an unquoted `3.0` as a number, and the backend's own check refuses the padding
        // of `' 3.0.1 '`: the gate lets both in, and the backend reports them.
        ApiModel unquoted = parse(dir, "openapi: 3.0\ninfo: {title: t, version: '1'}\npaths: {}\n");
        ApiModel padded = parse(dir, "openapi: ' 3.0.1 '\ninfo: {title: t, version: '1'}\npaths: {}\n");

        assertThat(unquoted.isComplete()).isFalse();
        assertThat(unquoted.issues().get(0).effect()).isEqualTo(SpecificationIssue.Effect.DOCUMENT);
        assertThat(padded.isComplete()).isFalse();
        assertThat(padded.issues().get(0).effect()).isEqualTo(SpecificationIssue.Effect.DOCUMENT);
    }

    @Test
    void the_version_gate_accepts_a_document_past_the_default_limit_of_snakeyaml() {
        // SnakeYAML's default loader refuses more than about 3,145,728 characters.
        String hugeComment = "# " + "x".repeat(4_000_000) + "\n";
        String document = "openapi: 3.0.0\ninfo:\n  title: t\n  version: '1'\n" + hugeComment;

        assertThat(VersionGate.unsupportedReason(document)).isEmpty();
    }

    @Test
    void a_path_level_server_is_used_when_the_operation_declares_none(@TempDir Path dir)
            throws Exception {
        ApiModel api = parse(dir, """
                openapi: 3.0.0
                info: {title: t, version: '1'}
                paths:
                  /widgets:
                    servers:
                      - url: https://path-specific.example.com
                    get:
                      responses: {'200': {description: ok}}
                """);

        assertThat(api.operations().get(0).servers())
                .extracting(io.restest.core.model.Server::url)
                .containsExactly("https://path-specific.example.com");
    }

    @Test
    void an_unresolved_header_reference_is_reported(@TempDir Path dir) throws Exception {
        ApiModel api = parse(dir, """
                openapi: 3.0.0
                info: {title: t, version: '1'}
                paths:
                  /widgets:
                    get:
                      responses:
                        '200':
                          description: ok
                          headers:
                            X-Rate-Limit:
                              $ref: '#/components/headers/Missing'
                """);

        assertThat(api.operations()).hasSize(1);
        assertThat(api.operations().get(0).responses().get(0).headers()).isEmpty();
        assertThat(api.issues()).hasSize(1);
        assertThat(api.issues().get(0).effect()).isEqualTo(SpecificationIssue.Effect.DEGRADED);
        assertThat(api.readInPart(OperationId.of("GET /widgets")))
                .describedAs("a header it could not read hides no status code and no content type")
                .isFalse();
    }

    @Test
    void a_reference_to_a_reference_is_followed_to_the_end_of_the_chain(@TempDir Path dir) throws Exception {
        ApiModel api = parse(dir, """
                openapi: 3.0.0
                info: {title: t, version: '1'}
                paths:
                  /widgets/{id}:
                    get:
                      parameters:
                        - $ref: '#/components/parameters/Alias'
                      responses: {'200': {description: ok}}
                components:
                  parameters:
                    Alias:
                      $ref: '#/components/parameters/Id'
                    Id:
                      name: id
                      in: path
                      required: true
                      schema: {type: string}
                """);

        assertThat(api.operations()).hasSize(1);
        assertThat(api.operations().get(0).parameters()).hasSize(1);
        assertThat(api.issues()).isEmpty();
    }

    @Test
    void backend_validation_messages_are_reported_even_when_a_document_is_returned(@TempDir Path dir) throws Exception {
        ApiModel api = parse(dir, """
                openapi: 3.0.0
                info: not-an-object
                paths: {}
                """);

        assertThat(api.issues()).isNotEmpty();
        assertThat(api.issues()).allSatisfy(issue ->
                assertThat(issue.effect()).isEqualTo(SpecificationIssue.Effect.DOCUMENT));
    }

    @Test
    void a_malformed_named_schema_does_not_lose_the_rest_of_the_document(@TempDir Path dir)
            throws Exception {
        ApiModel api = parse(dir, """
                openapi: 3.0.0
                info: {title: t, version: '1'}
                paths:
                  /widgets:
                    get:
                      responses: {'200': {description: ok}}
                components:
                  schemas:
                    Broken:
                      type: string
                      minLength: 5
                      maxLength: 2
                """);

        assertThat(api.operations()).hasSize(1);
        assertThat(api.schema("Broken")).isPresent();
        assertThat(api.issues()).isNotEmpty();
    }

    @Test
    void a_malformed_server_variable_does_not_lose_the_rest_of_the_document(@TempDir Path dir)
            throws Exception {
        ApiModel api = parse(dir, """
                openapi: 3.0.0
                info: {title: t, version: '1'}
                servers:
                  - url: https://{region}.example.com
                    variables:
                      region:
                        enum: [eu, us]
                        default: ap
                paths:
                  /widgets:
                    get:
                      responses: {'200': {description: ok}}
                """);

        assertThat(api.operations()).hasSize(1);
        assertThat(api.servers()).isEmpty();
    }

    @Test
    void a_server_variable_without_a_default_costs_only_that_server(@TempDir Path dir)
            throws Exception {
        String server = """
                    - url: https://{region}.example.com
                      variables:
                        region:
                          enum: [eu, us]
                """;
        ApiModel api = parse(dir, """
                openapi: 3.0.0
                info: {title: t, version: '1'}
                servers:
                %s
                paths:
                  /widgets:
                    servers:
                %s
                    get:
                      servers:
                %s
                      responses: {'200': {description: ok}}
                  /gadgets:
                    get:
                      responses: {'200': {description: ok}}
                """.formatted(server.indent(-2), server, server.indent(2)));

        assertThat(api.operations()).hasSize(2);
        assertThat(api.servers()).isEmpty();
        assertThat(api.issues())
                .filteredOn(issue -> issue.message().contains("'region' has no default value"))
                .hasSize(3);
    }

    @Test
    void declared_defaults_are_read_back_as_the_document_wrote_them(@TempDir Path dir)
            throws Exception {
        ApiModel api = parse(dir, """
                openapi: 3.0.3
                info: {title: t, version: '1'}
                paths: {}
                components:
                  schemas:
                    Defaults:
                      type: object
                      properties:
                        day: {type: string, format: date, default: '2020-01-31'}
                        moment: {type: string, format: date-time, default: '2020-01-31T10:00:00Z'}
                        blob: {type: string, format: byte, default: 'aGk='}
                        settings: {type: object, default: {a: 1}}
                """);

        assertThat(api.schemas()).containsKey("Defaults");
        ObjectSchema defaults = (ObjectSchema) api.schemas().get("Defaults");

        assertThat(defaultOf(defaults, "day")).contains(JsonValue.of("2020-01-31"));
        assertThat(defaultOf(defaults, "moment")).contains(JsonValue.of("2020-01-31T10:00:00Z"));
        assertThat(defaultOf(defaults, "blob")).contains(JsonValue.of("aGk="));
        assertThat(defaultOf(defaults, "settings")).get()
                .describedAs("an object default is a value, not a sentence describing one")
                .isInstanceOf(JsonValue.JsonObject.class);
    }


    @Test
    void an_untyped_object_parameter_is_read_as_an_object(@TempDir Path dir) throws Exception {
        ApiModel api = parse(dir, """
                openapi: 3.0.0
                info: {title: t, version: '1'}
                paths:
                  /a/{id}:
                    get:
                      parameters:
                        - name: id
                          in: path
                          required: true
                          schema: {required: [part]}
                      responses: {'200': {description: ok}}
                """);

        assertThat(api.operations()).hasSize(1);
        assertThat(api.operations().get(0).parameters().get(0).schema())
                .isInstanceOf(ObjectSchema.class);
    }

    @Test
    void an_untyped_object_with_impossible_limits_skips_its_operation(@TempDir Path dir)
            throws Exception {
        ApiModel api = parse(dir, """
                openapi: 3.0.0
                info: {title: t, version: '1'}
                paths:
                  /fine:
                    get:
                      responses: {'200': {description: ok}}
                  /impossible:
                    get:
                      parameters:
                        - name: q
                          in: query
                          schema: {minProperties: 5, maxProperties: 2}
                      responses: {'200': {description: ok}}
                """);

        assertThat(api.operations())
                .describedAs("the operation either side of it still has to survive")
                .extracting(operation -> operation.id().value())
                .containsExactly("GET /fine");
        assertThat(api.issues())
                .anySatisfy(issue -> assertThat(issue.effect())
                        .isEqualTo(SpecificationIssue.Effect.OPERATION_SKIPPED));
    }

    @Test
    void a_path_parameter_with_no_placeholder_in_the_path_is_left_out_and_reported(@TempDir Path dir)
            throws Exception {
        ApiModel api = parse(dir, """
                openapi: 3.0.0
                info: {title: t, version: '1'}
                paths:
                  /favourites:
                    get:
                      parameters:
                        - name: id
                          in: path
                          required: true
                          schema: {type: integer}
                        - name: id
                          in: query
                          schema: {type: integer}
                      responses: {'200': {description: ok}}
                """);

        assertThat(api.operations()).singleElement().satisfies(operation ->
                assertThat(operation.parameters()).extracting(Parameter::location)
                        .containsExactly(ParameterLocation.QUERY));
        assertThat(api.issues()).singleElement().satisfies(issue -> {
            assertThat(issue.effect()).isEqualTo(SpecificationIssue.Effect.LEFT_OUT);
            assertThat(issue.operation()).contains(OperationId.of("GET /favourites"));
            assertThat(issue.location()).isEqualTo("paths./favourites.get");
            assertThat(issue.message()).contains("'id'", "'/favourites'");
        });
        assertThat(api.readInPart(OperationId.of("GET /favourites")))
                .describedAs("everything a request can carry was read")
                .isFalse();
    }

    @Test
    void a_path_level_parameter_with_no_placeholder_is_left_out_of_every_operation(@TempDir Path dir)
            throws Exception {
        ApiModel api = parse(dir, """
                openapi: 3.0.0
                info: {title: t, version: '1'}
                paths:
                  /favourites:
                    parameters:
                      - name: id
                        in: path
                        required: true
                        schema: {type: integer}
                    get:
                      responses: {'200': {description: ok}}
                    post:
                      responses: {'200': {description: ok}}
                """);

        assertThat(api.operations()).hasSize(2)
                .allSatisfy(operation -> assertThat(operation.parameters()).isEmpty());
        assertThat(api.issues())
                .allSatisfy(issue -> assertThat(issue.effect())
                        .isEqualTo(SpecificationIssue.Effect.LEFT_OUT))
                .flatExtracting(issue -> issue.operation().stream().toList())
                .containsExactly(OperationId.of("GET /favourites"),
                        OperationId.of("POST /favourites"));
    }

    @Test
    void a_path_parameter_with_no_placeholder_in_a_2_0_document_is_left_out(@TempDir Path dir)
            throws Exception {
        // A real API's document of this shape once had RESTest change a parameter no request
        // carries, and report the API accepting it as invalid data accepted.
        ApiModel api = parse(dir, """
                swagger: '2.0'
                info: {title: t, version: '1'}
                basePath: /v1
                paths:
                  /users/profile:
                    get:
                      parameters:
                        - name: id
                          in: path
                          required: true
                          type: integer
                          format: int64
                      responses: {'200': {description: ok}}
                """);

        assertThat(api.operations()).singleElement().satisfies(operation ->
                assertThat(operation.parameters()).isEmpty());
        assertThat(api.issues()).extracting(SpecificationIssue::effect)
                .containsExactly(SpecificationIssue.Effect.LEFT_OUT);
    }

    @Test
    void a_path_parameter_is_matched_to_its_placeholder_by_its_exact_name(@TempDir Path dir)
            throws Exception {
        ApiModel api = parse(dir, """
                openapi: 3.0.0
                info: {title: t, version: '1'}
                paths:
                  /owners/{Id}:
                    get:
                      parameters:
                        - name: Id
                          in: path
                          required: true
                          schema: {type: integer}
                        - name: id
                          in: path
                          required: true
                          schema: {type: integer}
                      responses: {'200': {description: ok}}
                """);

        assertThat(api.operations()).singleElement().satisfies(operation ->
                assertThat(operation.parameters()).extracting(Parameter::name)
                        .containsExactly("Id"));
        assertThat(api.issues()).singleElement().satisfies(issue -> {
            assertThat(issue.effect()).isEqualTo(SpecificationIssue.Effect.LEFT_OUT);
            assertThat(issue.message()).contains("'id'");
        });
    }

    @Test
    void a_path_parameter_with_no_placeholder_and_an_unresolved_one_cost_issues_not_the_operation(@TempDir Path dir)
            throws Exception {
        ApiModel api = parse(dir, """
                openapi: 3.0.0
                info: {title: t, version: '1'}
                paths:
                  /favourites:
                    get:
                      parameters:
                        - $ref: '#/components/parameters/Missing'
                        - name: id
                          in: path
                          required: true
                          schema: {type: integer}
                      responses: {'200': {description: ok}}
                """);

        assertThat(api.operations()).singleElement().satisfies(operation ->
                assertThat(operation.parameters()).isEmpty());
        assertThat(api.issues()).extracting(SpecificationIssue::effect)
                .contains(SpecificationIssue.Effect.DEGRADED, SpecificationIssue.Effect.LEFT_OUT)
                .doesNotContain(SpecificationIssue.Effect.OPERATION_SKIPPED);
    }

    @Test
    void a_path_parameter_with_no_placeholder_declared_twice_still_skips_the_operation(@TempDir Path dir)
            throws Exception {
        ApiModel api = parse(dir, """
                openapi: 3.0.0
                info: {title: t, version: '1'}
                paths:
                  /favourites:
                    get:
                      parameters:
                        - name: id
                          in: path
                          required: true
                          schema: {type: integer}
                        - name: id
                          in: path
                          required: true
                          schema: {type: string}
                      responses: {'200': {description: ok}}
                """);

        assertThat(api.operations()).isEmpty();
        assertThat(api.issues()).extracting(SpecificationIssue::effect)
                .contains(SpecificationIssue.Effect.OPERATION_SKIPPED)
                .doesNotContain(SpecificationIssue.Effect.LEFT_OUT);
    }

    private static Optional<JsonValue> defaultOf(ObjectSchema object, String name) {
        CanonicalSchema property = object.properties().get(name);
        assertThat(property).describedAs("property '%s'", name).isNotNull();
        return property.metadata().defaultValue();
    }

    private ApiModel parse(Path dir, String document) throws Exception {
        Path file = Files.createTempFile(dir, "openapi", ".yaml");
        Files.writeString(file, document);
        return parser.parse(file.toString());
    }
}
