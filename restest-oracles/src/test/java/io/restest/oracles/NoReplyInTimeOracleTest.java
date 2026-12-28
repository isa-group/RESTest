package io.restest.oracles;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.execution.Intent;
import io.restest.core.execution.InteractionOutcome.TransportFailure.Wait;
import io.restest.core.execution.TestCase;
import io.restest.core.model.ApiModel;
import io.restest.core.model.OperationId;
import io.restest.core.oracle.Finding;
import io.restest.core.oracle.WfcFault;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class NoReplyInTimeOracleTest {

    private static final OperationId FETCH = OperationId.of("GET /fetch");
    private static final ApiModel API = ApiModel.of("Pets", "1.0.0", List.of());

    private final NoReplyInTimeOracle oracle = new NoReplyInTimeOracle();

    @Test
    void a_request_without_a_response_in_time_is_reported() {
        List<Finding> found = oracle.judge(
                Attempts.timedOut(FETCH, "/fetch", Wait.REPLY, Duration.ofMillis(30_011)), API);

        assertThat(found).hasSize(1);
        Finding finding = found.get(0);
        assertThat(finding.category()).isEqualTo(WfcFault.SECURITY_CALL_TIMEOUT);
        assertThat(finding.operation()).isEqualTo(FETCH);
        assertThat(finding.summary()).isEqualTo("no reply within 30.0s: a connection to the API "
                + "was open, and RESTest stopped waiting before a reply's status line and headers "
                + "came back");
        assertThat(finding.details()).isEmpty();
    }

    @Test
    void the_wait_is_given_to_a_tenth_of_a_second() {
        assertThat(oracle.judge(Attempts.timedOut(FETCH, "/fetch", Wait.REPLY,
                Duration.ofMillis(1_960)), API).get(0).summary())
                .startsWith("no reply within 2.0s:");
    }

    @Test
    void a_connection_not_made_in_time_is_not_reported() {
        assertThat(oracle.judge(Attempts.timedOut(FETCH, "/fetch", Wait.CONNECTION,
                Duration.ofSeconds(10)), API)).isEmpty();
    }

    @Test
    void a_request_that_failed_without_timing_out_is_not_reported() {
        assertThat(oracle.judge(Attempts.neverAnswered(FETCH, "/fetch"), API)).isEmpty();
    }

    @Test
    void a_response_that_broke_off_after_its_status_line_is_not_reported() {
        assertThat(oracle.judge(Attempts.brokenOff(FETCH, "/fetch", 200), API)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {200, 404, 500, 503})
    void a_response_is_not_reported(int status) {
        assertThat(oracle.judge(
                Attempts.answered(FETCH, "/fetch", status, "application/json", "{}"), API))
                .isEmpty();
    }

    @ParameterizedTest
    @EnumSource(Intent.class)
    void a_timeout_is_reported_whatever_the_intent(Intent intent) {
        // A refusal is expected only of a request changed on purpose, so that one is made so.
        TestCase testCase = intent == Intent.REFUSAL_EXPECTED
                ? Attempts.changed(FETCH, intent, "dropRequired", "left out the required body.name")
                : TestCase.of(FETCH, List.of(), Optional.empty(), intent);

        assertThat(oracle.judge(Attempts.timedOut(testCase, "/fetch", Wait.REPLY,
                Duration.ofSeconds(30)), API))
                .extracting(Finding::category)
                .containsExactly(WfcFault.SECURITY_CALL_TIMEOUT);
    }

    @Test
    void the_oracle_describes_itself() {
        assertThat(oracle.name()).isEqualTo("no-reply-in-time");
        assertThat(oracle.description()).contains("no reply").contains("stopped waiting");
    }
}
