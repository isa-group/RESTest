package io.restest.oracles;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.model.ApiModel;
import io.restest.core.model.OperationId;
import io.restest.core.oracle.Finding;
import io.restest.core.oracle.WfcFault;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class OtherServerErrorOracleTest {

    private static final OperationId LIST_PETS = OperationId.of("GET /pets");
    private static final ApiModel API = ApiModel.of("Pets", "1.0.0", List.of());

    private final OtherServerErrorOracle oracle = new OtherServerErrorOracle();

    @ParameterizedTest
    @ValueSource(ints = {502, 503, 504, 599})
    void a_status_from_502_to_599_is_reported(int status) {
        List<Finding> found = oracle.judge(
                Attempts.answered(LIST_PETS, "/pets", status, "text/html", "<h1>Bad gateway</h1>"),
                API);

        assertThat(found).hasSize(1);
        Finding finding = found.get(0);
        assertThat(finding.category()).isEqualTo(WfcFault.HTTP_OTHER_STATUS_5XX);
        assertThat(finding.operation()).isEqualTo(LIST_PETS);
        assertThat(finding.summary()).startsWith("the API answered " + status + ",");
        assertThat(finding.details()).isEmpty();
    }

    @Test
    void a_500_is_left_to_its_own_rule() {
        assertThat(oracle.judge(
                Attempts.answered(LIST_PETS, "/pets", 500, "application/json", "{}"), API))
                .isEmpty();
    }

    @Test
    void a_501_is_left_alone() {
        assertThat(oracle.judge(
                Attempts.answered(LIST_PETS, "/pets", 501, "application/json", "{}"), API))
                .isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {200, 204, 301, 404, 429, 499, 600, 999})
    void anything_else_is_left_alone(int status) {
        assertThat(oracle.judge(
                Attempts.answered(LIST_PETS, "/pets", status, "application/json", "{}"), API))
                .isEmpty();
    }

    @Test
    void a_response_that_broke_off_is_not_reported() {
        assertThat(oracle.judge(Attempts.brokenOff(LIST_PETS, "/pets", 503), API)).isEmpty();
    }

    @Test
    void a_request_never_answered_is_not_reported() {
        assertThat(oracle.judge(Attempts.neverAnswered(LIST_PETS, "/pets"), API)).isEmpty();
    }

    @Test
    void the_oracle_describes_itself() {
        assertThat(oracle.name()).isEqualTo("other-server-error");
        assertThat(oracle.description()).contains("500").contains("501");
    }
}
