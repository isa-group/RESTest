package io.restest.oracles;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.execution.Intent;
import io.restest.core.execution.TestCase;
import io.restest.core.model.ApiModel;
import io.restest.core.model.OperationId;
import io.restest.core.oracle.Finding;
import io.restest.core.oracle.WfcFault;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class InvalidDataAcceptedOracleTest {

    private static final OperationId ADD_PET = OperationId.of("POST /pets");
    private static final ApiModel API = ApiModel.of("Pets", "1.0.0", List.of());

    private static final TestCase NAME_LEFT_OUT = Attempts.changed(ADD_PET,
            Intent.REFUSAL_EXPECTED, "dropRequired", "left out the required body.name");

    private final InvalidDataAcceptedOracle oracle = new InvalidDataAcceptedOracle();

    @ParameterizedTest
    @ValueSource(ints = {200, 299})
    void a_success_to_a_request_broken_on_purpose_is_reported(int status) {
        List<Finding> found = oracle.judge(Attempts.answered(NAME_LEFT_OUT, "/pets", status), API);

        assertThat(found).hasSize(1);
        Finding finding = found.get(0);
        assertThat(finding.category()).isEqualTo(WfcFault.SCHEMA_VALIDATION_BYPASS);
        assertThat(finding.operation()).isEqualTo(ADD_PET);
        assertThat(finding.summary()).isEqualTo("the API accepted a request it should have "
                + "refused: left out the required body.name");
        assertThat(finding.context()).isEmpty();
        assertThat(finding.details()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {199, 300})
    void a_status_other_than_a_success_is_not_reported(int status) {
        assertThat(oracle.judge(Attempts.answered(NAME_LEFT_OUT, "/pets", status), API)).isEmpty();
    }

    @Test
    void a_changed_request_expecting_nothing_is_not_reported() {
        TestCase nothingExpected = Attempts.changed(ADD_PET, Intent.UNKNOWN, "dropRequired",
                "left out the required body.name");

        assertThat(oracle.judge(Attempts.answered(nothingExpected, "/pets", 200), API)).isEmpty();
    }

    @Test
    void a_read_after_delete_is_not_reported() {
        TestCase readAgain = Attempts.readAfterDelete(OperationId.of("GET /pets/{petId}"));

        assertThat(oracle.judge(Attempts.answered(readAgain, "/pets/7", 200), API)).isEmpty();
    }

    @Test
    void a_response_that_broke_off_is_not_reported() {
        assertThat(oracle.judge(Attempts.brokenOff(NAME_LEFT_OUT, "/pets", 201), API)).isEmpty();
    }

    @Test
    void a_request_never_answered_is_not_reported() {
        assertThat(oracle.judge(Attempts.neverAnswered(NAME_LEFT_OUT, "/pets"), API)).isEmpty();
    }

    @Test
    void the_oracle_describes_itself() {
        assertThat(oracle.name()).isEqualTo("invalid-data-accepted");
        assertThat(oracle.description()).contains("accepted").contains("broken on purpose");
    }
}
