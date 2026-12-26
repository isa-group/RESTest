package io.restest.core.execution;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class StatusCodesTest {

    @ParameterizedTest
    @CsvSource({"199, false", "200, true", "299, true", "300, false", "999, false"})
    @DisplayName("a success is a code from 200 to 299")
    void successes(int statusCode, boolean success) {
        assertThat(StatusCodes.isSuccess(statusCode)).isEqualTo(success);
    }

    @ParameterizedTest
    @CsvSource({"499, false", "500, true", "599, true", "600, false", "999, false"})
    @DisplayName("a server error is a code from 500 to 599, however wrong a code above it is")
    void server_errors(int statusCode, boolean serverError) {
        assertThat(StatusCodes.isServerError(statusCode)).isEqualTo(serverError);
    }

    @ParameterizedTest
    @CsvSource({"99, false", "100, true", "404, true", "599, true", "600, false"})
    @DisplayName("a status code HTTP gives a meaning to is one from 100 to 599")
    void http_statuses(int statusCode, boolean meaningful) {
        assertThat(StatusCodes.isHttpStatus(statusCode)).isEqualTo(meaningful);
    }
}
