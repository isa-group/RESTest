package io.restest.core.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

class OperationIdTest {

    @Test
    void a_synthesised_id_is_the_method_then_the_path() {
        OperationId id = OperationId.synthesised(HttpMethod.GET, "/pets/{petId}");

        assertThat(id.value()).isEqualTo("GET /pets/{petId}");
    }

    @Test
    void synthesised_ids_are_equal_for_one_method_and_path() {
        assertThat(OperationId.synthesised(HttpMethod.POST, "/pets"))
                .isEqualTo(OperationId.synthesised(HttpMethod.POST, "/pets"));
        assertThat(OperationId.synthesised(HttpMethod.POST, "/pets"))
                .isNotEqualTo(OperationId.synthesised(HttpMethod.GET, "/pets"));
    }

    @Test
    void a_blank_id_is_refused() {
        assertThatIllegalArgumentException().isThrownBy(() -> OperationId.of(" "));
    }

    @Test
    void an_id_prints_as_its_value() {
        assertThat(OperationId.of("getPetById")).hasToString("getPetById");
    }
}
