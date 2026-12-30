package io.restest.core.execution;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class StatusCodesTest {

    @ParameterizedTest
    @CsvSource({"199, false", "200, true", "299, true", "300, false", "999, false"})
    void is_success_for_codes_200_to_299(int statusCode, boolean success) {
        assertThat(StatusCodes.isSuccess(statusCode)).isEqualTo(success);
    }

    @ParameterizedTest
    @CsvSource({"499, false", "500, true", "599, true", "600, false", "999, false"})
    void is_server_error_for_codes_500_to_599(int statusCode, boolean serverError) {
        assertThat(StatusCodes.isServerError(statusCode)).isEqualTo(serverError);
    }

    @ParameterizedTest
    @CsvSource({"99, false", "100, true", "404, true", "599, true", "600, false"})
    void is_http_status_for_codes_100_to_599(int statusCode, boolean meaningful) {
        assertThat(StatusCodes.isHttpStatus(statusCode)).isEqualTo(meaningful);
    }
}
