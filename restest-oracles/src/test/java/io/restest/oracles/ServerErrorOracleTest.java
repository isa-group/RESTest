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

class ServerErrorOracleTest {

    private static final OperationId LIST_PETS = OperationId.of("GET /pets");
    private static final ApiModel API = ApiModel.of("Pets", "1.0.0", List.of());

    private final ServerErrorOracle oracle = new ServerErrorOracle();

    @Test
    void a_500_is_reported() {
        List<Finding> found = oracle.judge(
                Attempts.answered(LIST_PETS, "/pets", 500, "application/json", "{}"), API);

        assertThat(found).hasSize(1);
        Finding finding = found.get(0);
        assertThat(finding.category()).isEqualTo(WfcFault.HTTP_STATUS_500);
        assertThat(finding.operation()).isEqualTo(LIST_PETS);
        assertThat(finding.summary()).contains("500");
    }

    @ParameterizedTest
    @ValueSource(ints = {200, 201, 204, 301, 400, 401, 404, 409, 422, 429})
    void other_status_codes_are_left_alone(int status) {
        assertThat(oracle.judge(
                Attempts.answered(LIST_PETS, "/pets", status, "application/json", "{}"), API))
                .isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {501, 502, 503, 504})
    void the_other_server_status_codes_are_not_reported(int status) {
        assertThat(oracle.judge(
                Attempts.answered(LIST_PETS, "/pets", status, "application/json", "{}"), API))
                .isEmpty();
    }

    @Test
    void a_response_that_broke_off_is_not_reported() {
        assertThat(oracle.judge(Attempts.brokenOff(LIST_PETS, "/pets", 500), API)).isEmpty();
    }

    @Test
    void a_request_never_answered_is_not_reported() {
        assertThat(oracle.judge(Attempts.neverAnswered(LIST_PETS, "/pets"), API)).isEmpty();
    }

    @Test
    void the_oracle_describes_itself() {
        assertThat(oracle.name()).isEqualTo("server-error");
        assertThat(oracle.description()).contains("500");
    }
}
