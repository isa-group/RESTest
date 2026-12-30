package io.restest.core.model;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class HttpMethodTest {

    @Test
    void a_method_is_recognised_in_any_case() {
        assertThat(HttpMethod.named("get")).contains(HttpMethod.GET);
        assertThat(HttpMethod.named(" PoSt ")).contains(HttpMethod.POST);
    }

    @Test
    void query_is_a_known_method() {
        assertThat(HttpMethod.named("query")).contains(HttpMethod.QUERY);
    }

    @Test
    void named_answers_empty_for_an_unknown_blank_or_null_name() {
        assertThat(HttpMethod.named("frobnicate")).isEmpty();
        assertThat(HttpMethod.named(null)).isEmpty();
        assertThat(HttpMethod.named("")).isEmpty();
    }

    @Test
    void there_are_nine_methods_and_connect_is_not_one() {
        assertThat(HttpMethod.values()).hasSize(9);
        assertThat(HttpMethod.named("connect")).isEmpty();
    }
}
