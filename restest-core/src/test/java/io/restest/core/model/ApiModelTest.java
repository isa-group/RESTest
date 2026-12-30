package io.restest.core.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.restest.core.schema.ArraySchema;
import io.restest.core.schema.ObjectSchema;
import io.restest.core.schema.SchemaReference;
import io.restest.core.schema.StringSchema;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ApiModelTest {

    private static final Operation LIST_PETS = Operation.of(HttpMethod.GET, "/pets");
    private static final Operation ADD_PET = Operation.of(HttpMethod.POST, "/pets")
            .withRequestBody(RequestBodyModel.json(StringSchema.of(), true));

    @Test
    void the_document_is_empty_until_with_document_gives_one() {
        ApiModel api = ApiModel.of("Petstore", "1.0.0", List.of(LIST_PETS));

        assertThat(api.document()).isEmpty();
        assertThat(api.withDocument("{\"openapi\":\"3.0.3\"}").document())
                .contains("{\"openapi\":\"3.0.3\"}");
    }

    @Test
    void with_schemas_and_with_issues_keep_the_document() {
        ApiModel api = ApiModel.of("Petstore", "1.0.0", List.of(LIST_PETS))
                .withDocument("{}")
                .withSchemas(Map.of())
                .withIssues(List.of());

        assertThat(api.document()).contains("{}");
    }

    @Test
    void an_operation_is_found_by_its_id() {
        ApiModel api = ApiModel.of("Petstore", "1.0.0", List.of(LIST_PETS, ADD_PET));

        assertThat(api.operation(OperationId.of("GET /pets"))).contains(LIST_PETS);
        assertThat(api.operation(OperationId.of("getPetById"))).isEmpty();
    }

    @Test
    void operations_are_filtered_by_method() {
        ApiModel api = ApiModel.of("Petstore", "1.0.0", List.of(LIST_PETS, ADD_PET));

        assertThat(api.operations(HttpMethod.POST)).containsExactly(ADD_PET);
        assertThat(api.operations(HttpMethod.DELETE)).isEmpty();
    }

    @Test
    void two_operations_with_one_id_are_refused_naming_both_methods() {
        Operation first = Operation.of(HttpMethod.GET, "/pets").withId(OperationId.of("pets"));
        Operation second = Operation.of(HttpMethod.POST, "/pets").withId(OperationId.of("pets"));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> ApiModel.of("Petstore", "1.0.0", List.of(first, second)))
                .withMessageContaining("pets")
                .withMessageContaining("GET")
                .withMessageContaining("POST");
    }

    @Test
    void issues_are_carried_and_make_the_model_incomplete() {
        ApiModel api = new ApiModel("Petstore", "1.0.0", List.of(Server.at("https://api.example")),
                List.of(LIST_PETS), Map.of(),
                List.of(SpecificationIssue.skipped("paths./pets.delete",
                        OperationId.of("DELETE /pets"),
                        "the schema of parameter 'force' does not resolve; operation skipped")),
                Optional.empty());

        assertThat(api.isComplete()).isFalse();
        assertThat(api.issues()).singleElement()
                .hasToString("paths./pets.delete: the schema of parameter 'force' does not "
                        + "resolve; operation skipped");
    }

    @Test
    void with_issues_makes_a_complete_model_incomplete_keeping_its_operations() {
        ApiModel complete = ApiModel.of("Petstore", "1.0.0", List.of(LIST_PETS));

        ApiModel partial = complete.withIssues(List.of(
                SpecificationIssue.document("paths./pets.delete", "not readable")));

        assertThat(complete.isComplete()).isTrue();
        assertThat(partial.isComplete()).isFalse();
        assertThat(partial.operations()).isEqualTo(complete.operations());
    }

    @Test
    void a_restricted_variable_accepts_its_own_default() {
        ServerVariable region = new ServerVariable("eu", List.of("eu", "us"), Optional.of("where"));

        assertThat(region.defaultValue()).isEqualTo("eu");
        assertThat(region.allowed()).containsExactly("eu", "us");
    }

    @Test
    void a_url_with_a_stray_closing_brace_is_not_resolved() {
        assertThat(new Server("https://eu.example.com/v2}", Map.of(), Optional.empty())
                .isResolved()).isFalse();
    }

    @Test
    void a_model_without_issues_is_complete() {
        assertThat(ApiModel.of("Petstore", "1.0.0", List.of(LIST_PETS)).isComplete()).isTrue();
    }

    @Test
    void the_model_copies_what_it_is_given() {
        List<Operation> operations = new ArrayList<>(List.of(LIST_PETS));

        ApiModel api = ApiModel.of("Petstore", "1.0.0", operations);
        operations.add(ADD_PET);

        assertThat(api.operations()).containsExactly(LIST_PETS);
        assertThatExceptionOfType(UnsupportedOperationException.class)
                .isThrownBy(() -> api.operations().add(ADD_PET));
    }

    @Test
    void two_models_are_independent() {
        ApiModel first = ApiModel.of("Petstore", "1.0.0", List.of(LIST_PETS));
        ApiModel second = ApiModel.of("Petstore", "2.0.0", List.of(LIST_PETS, ADD_PET));

        assertThat(first.operations()).hasSize(1);
        assertThat(second.operations()).hasSize(2);
        assertThat(first.version()).isEqualTo("1.0.0");
    }

    @Test
    void a_templated_server_resolves_from_its_variable_defaults() {
        Server templated = new Server("https://{region}.example.com/v2",
                Map.of("region", ServerVariable.of("eu")), Optional.of("production"));

        assertThat(templated.url()).isEqualTo("https://{region}.example.com/v2");
        assertThat(templated.resolvedUrl()).isEqualTo("https://eu.example.com/v2");
        assertThat(templated.isResolved()).isTrue();
        assertThat(templated.description()).contains("production");
    }

    @Test
    void a_template_with_no_declared_variable_stays_unresolved() {
        Server templated = Server.at("https://{region}.example.com/v2");

        assertThat(templated.resolvedUrl()).isEqualTo("https://{region}.example.com/v2");
        assertThat(templated.isResolved()).isFalse();
    }

    @Test
    void a_variable_whose_default_is_not_allowed_is_refused() {
        assertThatIllegalArgumentException().isThrownBy(() -> new ServerVariable(
                "mars", List.of("eu", "us"), Optional.empty()));
    }

    @Test
    void servers_for_answers_the_operation_servers_else_the_api_servers() {
        Server apiServer = Server.at("https://api.example.com");
        Server uploads = Server.at("https://uploads.example.com");
        Operation upload = Operation.of(HttpMethod.POST, "/uploads").withServers(List.of(uploads));
        ApiModel api = new ApiModel("Petstore", "1.0.0", List.of(apiServer),
                List.of(LIST_PETS, upload), Map.of(), List.of(), Optional.empty());

        assertThat(api.serversFor(upload)).containsExactly(uploads);
        assertThat(api.serversFor(LIST_PETS)).containsExactly(apiServer);
    }

    @Test
    void a_reference_resolves_against_the_named_schemas() {
        ObjectSchema node = ObjectSchema.of(Map.of("children",
                ArraySchema.of(SchemaReference.to("Node"))));
        ApiModel api = ApiModel.of("Trees", "1.0.0", List.of(LIST_PETS))
                .withSchemas(Map.of("Node", node));

        assertThat(api.schema("Node")).contains(node);
        assertThat(api.resolve(SchemaReference.to("Node"))).contains(node);
        assertThat(api.resolve(SchemaReference.to("Absent"))).isEmpty();
    }

    @Test
    void a_server_with_a_blank_url_is_refused() {
        assertThatIllegalArgumentException().isThrownBy(() -> Server.at(" "));
    }

    @Test
    void an_issue_without_a_location_or_message_is_refused() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> SpecificationIssue.document("", "something went wrong"));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> SpecificationIssue.document("paths./pets", " "));
    }

    @Test
    void each_issue_has_its_effect_and_only_skipped_skips_an_operation() {
        OperationId deletePet = OperationId.of("deletePet");
        SpecificationIssue skipped = SpecificationIssue.skipped(
                "paths./pets/{id}.delete", deletePet, "the schema does not resolve");
        SpecificationIssue degraded = SpecificationIssue.degraded(
                "paths./pets.get.responses.200", OperationId.of("listPets"),
                "a schema construct we do not read yet; the body shape is unknown");
        SpecificationIssue document = SpecificationIssue.document("info", "no version declared");
        SpecificationIssue renamed = SpecificationIssue.renamed("paths./cats.get",
                OperationId.of("GET /cats"), "renamed to stay unique");
        SpecificationIssue leftOut = SpecificationIssue.leftOut("paths./owners.get",
                OperationId.of("GET /owners"), "the path parameter 'id' has no '{id}' in the path");

        assertThat(leftOut.skipsAnOperation()).isFalse();
        assertThat(leftOut.effect()).isEqualTo(SpecificationIssue.Effect.LEFT_OUT);
        assertThat(leftOut.operation()).contains(OperationId.of("GET /owners"));
        assertThat(skipped.skipsAnOperation()).isTrue();
        assertThat(skipped.operation()).contains(deletePet);
        assertThat(degraded.skipsAnOperation()).isFalse();
        assertThat(degraded.effect()).isEqualTo(SpecificationIssue.Effect.DEGRADED);
        assertThat(renamed.skipsAnOperation()).isFalse();
        assertThat(renamed.effect()).isEqualTo(SpecificationIssue.Effect.RENAMED);
        assertThat(renamed.operation()).contains(OperationId.of("GET /cats"));
        assertThat(document.operation()).isEmpty();
        assertThat(document.skipsAnOperation()).isFalse();
        assertThat(ApiModel.of("Pets", "1.0", List.of())
                .withIssues(List.of(degraded, skipped, renamed, leftOut, document))
                .unreadableOperations())
                .describedAs("only what cost a whole operation, in the order it was found")
                .containsExactly(skipped);
    }

    @Test
    void an_operation_is_read_in_part_only_when_one_of_its_responses_is_degraded() {
        OperationId listPets = OperationId.of("GET /pets");
        OperationId deletePet = OperationId.of("deletePet");
        OperationId listCats = OperationId.of("GET /cats");
        OperationId listOwners = OperationId.of("GET /owners");
        OperationId addPet = OperationId.of("addPet");
        ApiModel api = ApiModel.of("Pets", "1.0", List.of()).withIssues(List.of(
                SpecificationIssue.renamed("paths./pets.get", listPets, "renamed to stay unique"),
                SpecificationIssue.degraded("paths./pets.get.responses.404", listPets,
                        "the response '404' is a reference that does not resolve"),
                SpecificationIssue.degraded("paths./pets.post", addPet,
                        "this operation's data includes a shape RESTest does not fully understand "
                                + "yet"),
                SpecificationIssue.degraded("paths./pets.post.responses.201.headers.Location",
                        addPet, "the header 'Location' is a reference that does not resolve"),
                SpecificationIssue.skipped("paths./pets/{id}.delete", deletePet,
                        "the schema does not resolve"),
                SpecificationIssue.renamed("paths./cats.get", listCats, "renamed to stay unique"),
                SpecificationIssue.leftOut("paths./owners.get", listOwners,
                        "the path parameter 'id' has no '{id}' in the path '/owners'"),
                SpecificationIssue.document("info", "no version declared")));

        assertThat(api.readInPart(listPets))
                .describedAs("a rename does not hide what else was set aside")
                .isTrue();
        assertThat(api.readInPart(deletePet)).isFalse();
        assertThat(api.readInPart(listCats)).isFalse();
        assertThat(api.readInPart(listOwners))
                .describedAs("what no request could carry was never going to be judged")
                .isFalse();
        assertThat(api.readInPart(addPet))
                .describedAs("a shape it could not read, in a request or inside a reply it did "
                        + "read, and a part of a reply it could not read, hide no reply it "
                        + "declares")
                .isFalse();
        assertThat(api.readInPart(OperationId.of("getPet"))).isFalse();
    }

    @Test
    void variables_are_substituted_in_one_pass() {
        Map<String, ServerVariable> variables = new java.util.LinkedHashMap<>();
        variables.put("host", ServerVariable.of("{region}.example.com"));
        variables.put("region", ServerVariable.of("eu"));
        Server server = new Server("https://{host}/v2", variables, Optional.empty());

        assertThat(server.resolvedUrl()).isEqualTo("https://{region}.example.com/v2");
        assertThat(server.isResolved()).isFalse();
    }
}
