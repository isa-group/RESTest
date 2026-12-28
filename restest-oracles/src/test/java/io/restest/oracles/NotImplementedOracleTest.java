package io.restest.oracles;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.execution.Intent;
import io.restest.core.model.ApiModel;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.ResponseModel;
import io.restest.core.oracle.Finding;
import io.restest.core.oracle.WfcFault;
import io.restest.core.schema.AnySchema;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class NotImplementedOracleTest {

    private static final Operation LIST_PETS = Operation.of(HttpMethod.GET, "/pets")
            .withResponses(List.of(ResponseModel.json("200", AnySchema.of())));

    private static final Operation LIST_VETS = Operation.of(HttpMethod.GET, "/vets")
            .withResponses(List.of(ResponseModel.json("200", AnySchema.of()),
                    ResponseModel.empty("501")));

    private static final ApiModel API = ApiModel.of("Pets", "1.0.0", List.of(LIST_PETS, LIST_VETS));

    private final NotImplementedOracle oracle = new NotImplementedOracle();

    @Test
    void a_501_to_a_declared_operation_is_reported() {
        List<Finding> found = oracle.judge(
                Attempts.answered(LIST_PETS.id(), "/pets", 501, "text/plain", "Not Implemented"),
                API);

        assertThat(found).hasSize(1);
        Finding finding = found.get(0);
        assertThat(finding.category()).isEqualTo(WfcFault.SCHEMA_STATUS_NO_501_IF_IMPLEMENTED);
        assertThat(finding.operation()).isEqualTo(LIST_PETS.id());
        assertThat(finding.summary()).isEqualTo(
                "the API answered 501, not implemented, to an operation its document declares");
        assertThat(finding.details()).isEmpty();
    }

    @Test
    void a_501_the_document_lists_is_reported() {
        assertThat(oracle.judge(Attempts.answered(LIST_VETS.id(), "/vets", 501, "text/plain",
                "Not Implemented"), API)).hasSize(1);
    }

    @Test
    void a_501_to_a_request_broken_on_purpose_is_reported() {
        assertThat(oracle.judge(Attempts.answered(Attempts.changed(LIST_PETS.id(),
                Intent.REFUSAL_EXPECTED, "wrongType", "sent a word where a number goes"),
                "/pets", 501), API)).hasSize(1);
    }

    @Test
    void a_501_with_part_of_its_body_is_reported() {
        assertThat(oracle.judge(Attempts.answeredWithPartOfTheBody(LIST_PETS.id(), "/pets", 501,
                "text/html", "<html>", 5000), API)).hasSize(1);
    }

    @Test
    void a_501_to_an_undeclared_operation_is_not_reported() {
        assertThat(oracle.judge(Attempts.answered(OperationId.of("PATCH /pets"), "/pets", 501,
                "text/plain", "Not Implemented"), API)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {200, 404, 500, 502, 503})
    void a_status_other_than_501_is_not_reported(int status) {
        assertThat(oracle.judge(Attempts.answered(LIST_PETS.id(), "/pets", status,
                "application/json", "{}"), API)).isEmpty();
    }

    @Test
    void a_broken_off_or_missing_response_is_not_reported() {
        assertThat(oracle.judge(Attempts.brokenOff(LIST_PETS.id(), "/pets", 501), API)).isEmpty();
        assertThat(oracle.judge(Attempts.neverAnswered(LIST_PETS.id(), "/pets"), API)).isEmpty();
    }

    @Test
    void the_oracle_describes_itself() {
        assertThat(oracle.name()).isEqualTo("not-implemented");
        assertThat(oracle.description()).contains("501");
    }
}
