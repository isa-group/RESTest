package io.restest.core.oracle;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class RestestFaultTest {

    @Test
    @DisplayName("every kind of RESTest's own is numbered in the 900s the catalogue leaves to tools")
    void every_kind_is_in_the_range_left_to_tools() {
        assertThat(RestestFault.values())
                .allSatisfy(kind -> assertThat(kind.code()).isBetween(900, 999));
    }

    @Test
    @DisplayName("no kind of RESTest's own shares a number with a kind of the catalogue")
    void no_number_is_the_catalogues() {
        assertThat(RestestFault.values()).extracting(FaultCategory::code)
                .doesNotHaveDuplicates()
                .noneMatch(code -> WfcFault.byCode(code).isPresent());
    }

    @Test
    @DisplayName("each kind's key says it is RESTest's, and in words")
    void each_key_is_restests_and_in_words() {
        assertThat(RestestFault.UNDECLARED_STATUS_CODE.id())
                .isEqualTo("RESTEST_UNDECLARED_STATUS_CODE");
        assertThat(RestestFault.UNDECLARED_CONTENT_TYPE.id())
                .isEqualTo("RESTEST_UNDECLARED_CONTENT_TYPE");
        assertThat(Arrays.stream(RestestFault.values()).map(FaultCategory::id))
                .noneMatch(id -> Arrays.stream(WfcFault.values()).anyMatch(
                        fault -> fault.id().equals(id)));
    }

    @Test
    @DisplayName("each kind is written in one piece as every kind is: F, its number, its name")
    void each_kind_is_labelled_like_the_catalogues() {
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
