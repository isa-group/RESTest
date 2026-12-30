package io.restest.core.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.restest.core.json.JsonValue;
import io.restest.core.model.ParameterLocation;
import org.junit.jupiter.api.Test;

class ParameterValueTest {

    @Test
    void a_parameter_value_keeps_its_name_location_value_and_origin() {
        ParameterValue value = ParameterValue.of("limit", ParameterLocation.QUERY,
                JsonValue.of(10L), ValueOrigin.DECLARED);

        assertThat(value.name()).isEqualTo("limit");
        assertThat(value.location()).isEqualTo(ParameterLocation.QUERY);
        assertThat(value.value()).isEqualTo(JsonValue.of(10L));
        assertThat(value.origin()).isEqualTo(ValueOrigin.DECLARED);
    }

    @Test
    void a_parameter_value_with_a_blank_name_is_refused() {
        assertThatIllegalArgumentException().isThrownBy(() -> ParameterValue.of(" ",
                ParameterLocation.QUERY, JsonValue.of(1L), ValueOrigin.DECLARED));
    }

    @Test
    void a_parameter_value_in_the_body_is_refused_naming_body_value() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> ParameterValue.of("body", ParameterLocation.BODY,
                        JsonValue.of("{}"), ValueOrigin.DECLARED))
                .withMessageContaining("BodyValue");
    }
}
