package io.restest.core.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.restest.core.schema.NumberKind;
import io.restest.core.schema.NumberSchema;
import io.restest.core.schema.ObjectSchema;
import io.restest.core.schema.StringSchema;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class OperationTest {

    private static final Operation GET_PET = Operation.of(HttpMethod.GET, "/pets/{petId}", List.of(
                    Parameter.of("petId", ParameterLocation.PATH, true,
                            NumberSchema.of(NumberKind.INTEGER)),
                    Parameter.of("verbose", ParameterLocation.QUERY, false, StringSchema.of()),
                    Parameter.of("X-Trace", ParameterLocation.HEADER, false, StringSchema.of())))
            .withId(OperationId.of("getPetById"));

    @Nested
    class Responses {

        // Declared least specific first, on purpose. Sorted the other way round, a naive
        // "first response that covers this code" implementation would pass every test below while
        // being wrong, which is the whole thing these tests exist to catch.
        private final Operation operation = GET_PET.withResponses(List.of(
                ResponseModel.empty("default"),
                ResponseModel.empty("4XX"),
                ResponseModel.empty("404"),
                ResponseModel.json("200", ObjectSchema.of(Map.of("name", StringSchema.of())))));

        @Test
        void the_most_specific_declaration_wins() {
            assertThat(operation.responseFor(404).orElseThrow().status()).isEqualTo("404");
        }

        @Test
        void a_range_beats_the_default() {
            assertThat(operation.responseFor(418).orElseThrow().status()).isEqualTo("4XX");
        }

        @Test
        void the_default_is_the_last_resort() {
            assertThat(operation.responseFor(503).orElseThrow().status()).isEqualTo("default");
        }

        @Test
        void response_for_an_undeclared_status_is_empty() {
            Operation onlySuccess = GET_PET.withResponses(List.of(ResponseModel.empty("200")));

            assertThat(onlySuccess.responseFor(500)).isEmpty();
        }

        @Test
        void a_response_body_schema_is_found_through_response_for() {
            assertThat(operation.responseFor(200).orElseThrow().schemaFor("application/json"))
                    .isPresent();
        }
    }

    @Nested
    class Inputs {

        @Test
        void parameters_are_filtered_by_location() {
            assertThat(GET_PET.parameters(ParameterLocation.PATH))
                    .extracting(Parameter::name).containsExactly("petId");
            assertThat(GET_PET.parameters(ParameterLocation.QUERY))
                    .extracting(Parameter::name).containsExactly("verbose");
            assertThat(GET_PET.parameters(ParameterLocation.COOKIE)).isEmpty();
        }

        @Test
        void a_parameter_is_found_by_name_and_location() {
            assertThat(GET_PET.parameter("petId", ParameterLocation.PATH)).isPresent();
            assertThat(GET_PET.parameter("petId", ParameterLocation.QUERY)).isEmpty();
        }

        @Test
        void an_operation_copies_the_parameters_it_is_given() {
            List<Parameter> declared = new ArrayList<>(List.of(
                    Parameter.of("limit", ParameterLocation.QUERY, false, StringSchema.of())));

            Operation operation = Operation.of(HttpMethod.GET, "/pets").withParameters(declared);
            declared.clear();

            assertThat(operation.parameters()).hasSize(1);
            assertThatExceptionOfType(UnsupportedOperationException.class)
                    .isThrownBy(() -> operation.parameters().clear());
        }
    }

    @Test
    void an_operation_has_no_servers_until_with_servers_gives_some() {
        Server uploads = Server.at("https://uploads.example.com");

        assertThat(GET_PET.servers()).isEmpty();
        assertThat(GET_PET.withServers(List.of(uploads)).servers()).containsExactly(uploads);
    }

    @Test
    void the_path_keeps_its_placeholders() {
        assertThat(GET_PET.path()).isEqualTo("/pets/{petId}");
    }

    @Test
    void an_unfillable_template_is_refused() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Operation.of(HttpMethod.GET, "/pets/{petId}"))
                .withMessageContaining("petId");
    }

    @Test
    void a_path_parameter_with_no_placeholder_is_kept() {
        Operation operation = Operation.of(HttpMethod.GET, "/pets", List.of(
                Parameter.of("petId", ParameterLocation.PATH, true, StringSchema.of())));

        assertThat(operation.parameters(ParameterLocation.PATH)).hasSize(1);
    }

    @Test
    void a_request_carries_every_parameter_but_a_path_one_with_no_placeholder() {
        Parameter petId = Parameter.of("petId", ParameterLocation.PATH, true, StringSchema.of());
        Parameter stray = Parameter.of("PetId", ParameterLocation.PATH, true, StringSchema.of());
        Parameter limit = Parameter.of("petId", ParameterLocation.QUERY, false, StringSchema.of());
        Operation operation = Operation.of(HttpMethod.GET, "/pets/{petId}",
                List.of(petId, stray, limit));

        assertThat(operation.carries(petId)).isTrue();
        assertThat(operation.carries(stray)).isFalse();
        assertThat(operation.carries(limit)).isTrue();
        assertThat(Operation.placeholderOf("petId")).isEqualTo("{petId}");
    }

    @Test
    void a_parameter_declared_twice_is_refused() {
        List<Parameter> twice = List.of(
                Parameter.of("limit", ParameterLocation.QUERY, false, StringSchema.of()),
                Parameter.of("limit", ParameterLocation.QUERY, true,
                        NumberSchema.of(NumberKind.INTEGER)));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> Operation.of(HttpMethod.GET, "/pets", twice))
                .withMessageContaining("limit")
                .describedAs("named the way the document names it, which is what a reader searches for")
                .withMessageContaining("'query'");
    }

    @Test
    void a_name_can_repeat_across_locations() {
        Operation operation = Operation.of(HttpMethod.GET, "/pets/{id}", List.of(
                Parameter.of("id", ParameterLocation.PATH, true, StringSchema.of()),
                Parameter.of("id", ParameterLocation.QUERY, false, StringSchema.of())));

        assertThat(operation.parameter("id", ParameterLocation.PATH).orElseThrow().required())
                .isTrue();
        assertThat(operation.parameter("id", ParameterLocation.QUERY).orElseThrow().required())
                .isFalse();
    }

    @Test
    void a_path_starts_with_a_slash() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Operation.of(HttpMethod.GET, "pets"))
                .withMessageContaining("/");
    }

    @Test
    void an_undeclared_id_is_the_method_and_the_path() {
        Operation deletePet = Operation.of(HttpMethod.DELETE, "/pets/{petId}", List.of(
                Parameter.of("petId", ParameterLocation.PATH, true, StringSchema.of())));

        assertThat(deletePet.id()).isEqualTo(OperationId.of("DELETE /pets/{petId}"));
    }

    @Test
    void with_request_body_and_with_responses_keep_the_rest() {
        Operation operation = GET_PET
                .withRequestBody(RequestBodyModel.json(StringSchema.of(), false))
                .withResponses(List.of(ResponseModel.empty("204")));

        assertThat(operation.id()).isEqualTo(OperationId.of("getPetById"));
        assertThat(operation.method()).isEqualTo(HttpMethod.GET);
        assertThat(operation.path()).isEqualTo("/pets/{petId}");
        assertThat(operation.parameters()).hasSize(3);
        assertThat(operation.requestBody()).isPresent();
        assertThat(operation.responses()).hasSize(1);
    }
}
