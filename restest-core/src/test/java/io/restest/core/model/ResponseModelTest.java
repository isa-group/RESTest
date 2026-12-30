package io.restest.core.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.restest.core.schema.NumberKind;
import io.restest.core.schema.NumberSchema;
import io.restest.core.schema.StringSchema;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ResponseModelTest {

    @Test
    void a_status_written_in_any_case_is_normalised() {
        assertThat(ResponseModel.empty("2xx").status()).isEqualTo("2XX");
        assertThat(ResponseModel.empty("Default").status()).isEqualTo("default");
    }

    @ParameterizedTest
    @ValueSource(strings = {"600", "20X", "99", "2xxx", "anything", " "})
    void a_status_openapi_does_not_allow_is_refused(String status) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> ResponseModel.empty(status))
                .withMessageContaining("200");
    }

    @Test
    void the_declared_content_type_covering_a_media_type_is_found() {
        ResponseModel response = new ResponseModel("200",
                Map.of("application/json", StringSchema.of(), "text/*", StringSchema.of()),
                Map.of(), Optional.empty());

        assertThat(response.declaredContentTypeFor("application/json; charset=utf-8"))
                .contains("application/json");
        assertThat(response.declaredContentTypeFor("TEXT/HTML")).contains("text/*");
        assertThat(response.declaredContentTypeFor("image/png")).isEmpty();
    }

    @Test
    void a_header_is_found_case_insensitively() {
        ResponseModel response = new ResponseModel("200", Map.of(),
                Map.of("X-Rate-Limit", HeaderModel.of(NumberSchema.of(NumberKind.INTEGER), true)),
                Optional.empty());

        assertThat(response.header("x-rate-limit")).isPresent();
        assertThat(response.header("X-RATE-LIMIT").orElseThrow().required()).isTrue();
        assertThat(response.header("X-Other")).isEmpty();
    }

    @Test
    void a_header_name_is_kept_as_written() {
        ResponseModel response = new ResponseModel("200", Map.of(),
                Map.of("X-Rate-Limit", HeaderModel.of(StringSchema.of(), false)), Optional.empty());

        assertThat(response.headers().keySet()).containsExactly("X-Rate-Limit");
    }

    @Test
    void two_headers_differing_only_in_case_are_refused() {
        Map<String, HeaderModel> headers = new LinkedHashMap<>();
        headers.put("X-Rate-Limit", HeaderModel.of(StringSchema.of(), true));
        headers.put("x-rate-limit", HeaderModel.of(StringSchema.of(), false));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ResponseModel("200", Map.of(), headers, Optional.empty()))
                .withMessageContaining("case-insensitive");
    }

    @Test
    void a_header_model_keeps_whether_it_is_required() {
        HeaderModel promised = HeaderModel.of(StringSchema.of(), true);
        HeaderModel optional = HeaderModel.of(StringSchema.of(), false);

        assertThat(promised.required()).isTrue();
        assertThat(optional.required()).isFalse();
    }
}
