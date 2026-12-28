package io.restest.oracles;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.execution.Intent;
import io.restest.core.execution.TestCase;
import io.restest.core.model.ApiModel;
import io.restest.core.model.OperationId;
import io.restest.core.oracle.Finding;
import io.restest.core.oracle.WfcFault;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class InvalidDataAcceptedOracleTest {

    private static final OperationId ADD_PET = OperationId.of("POST /pets");
    private static final ApiModel API = ApiModel.of("Pets", "1.0.0", List.of());

    private static final TestCase NAME_LEFT_OUT = Attempts.changed(ADD_PET,
            Intent.REFUSAL_EXPECTED, "dropRequired", "left out the required body.name");

    private final InvalidDataAcceptedOracle oracle = new InvalidDataAcceptedOracle();

    @ParameterizedTest
    @ValueSource(ints = {200, 201, 204, 299})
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
    @ValueSource(ints = {100, 199, 300, 304, 400, 404, 415, 422, 500, 503})
    void a_status_other_than_a_success_is_not_reported(int status) {
        assertThat(oracle.judge(Attempts.answered(NAME_LEFT_OUT, "/pets", status), API)).isEmpty();
    }

    @Test
    void a_value_off_its_format_accepted_is_reported() {
        TestCase notADate = Attempts.changed(ADD_PET, Intent.REFUSAL_EXPECTED, "breakAFormat",
                "sent \"2021-02-30\" for body.born, which is not a valid date");

        assertThat(oracle.judge(Attempts.answered(notADate, "/pets", 201), API))
                .extracting(Finding::summary)
                .containsExactly("the API accepted a request it should have refused: sent "
                        + "\"2021-02-30\" for body.born, which is not a valid date");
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

    @ParameterizedTest
    @EnumSource(value = Intent.class, names = {"UNKNOWN", "PUSHING", "ACCEPTABLE"})
    void an_unchanged_request_is_not_reported_whatever_its_intent(Intent intent) {
        TestCase built = TestCase.of(ADD_PET, List.of(), Optional.empty(), intent);

        assertThat(oracle.judge(Attempts.answered(built, "/pets", 200), API)).isEmpty();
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
