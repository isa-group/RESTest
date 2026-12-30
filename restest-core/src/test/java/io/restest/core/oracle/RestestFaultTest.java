package io.restest.core.oracle;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

class RestestFaultTest {

    @Test
    void every_restest_fault_code_is_in_the_900s() {
        assertThat(RestestFault.values())
                .allSatisfy(kind -> assertThat(kind.code()).isBetween(900, 999));
    }

    @Test
    void no_restest_fault_code_repeats_or_is_a_wfc_fault_code() {
        assertThat(RestestFault.values()).extracting(FaultCategory::code)
                .doesNotHaveDuplicates()
                .noneMatch(code -> WfcFault.byCode(code).isPresent());
    }

    @Test
    void each_restest_fault_id_is_restest_then_its_name_and_no_wfc_fault_id() {
        assertThat(RestestFault.UNDECLARED_STATUS_CODE.id())
                .isEqualTo("RESTEST_UNDECLARED_STATUS_CODE");
        assertThat(RestestFault.UNDECLARED_CONTENT_TYPE.id())
                .isEqualTo("RESTEST_UNDECLARED_CONTENT_TYPE");
        assertThat(Arrays.stream(RestestFault.values()).map(FaultCategory::id))
                .noneMatch(id -> Arrays.stream(WfcFault.values()).anyMatch(
                        fault -> fault.id().equals(id)));
    }

    @Test
    void label_and_test_case_label_follow_the_wfc_form() {
        assertThat(RestestFault.UNDECLARED_STATUS_CODE.label())
                .isEqualTo("F920:A Status Code The Document Does Not Declare");
        assertThat(RestestFault.UNDECLARED_CONTENT_TYPE.label())
                .isEqualTo("F921:A Content Type The Document Does Not Declare");
        assertThat(RestestFault.UNDECLARED_STATUS_CODE.testCaseLabel())
                .isEqualTo("returnsUndeclaredStatusCode");
        assertThat(RestestFault.UNDECLARED_CONTENT_TYPE.testCaseLabel())
                .isEqualTo("returnsUndeclaredContentType");
    }
}
