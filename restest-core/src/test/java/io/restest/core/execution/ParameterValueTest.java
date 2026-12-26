package io.restest.core.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.restest.core.json.JsonValue;
import io.restest.core.model.ParameterLocation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ParameterValueTest {

    @Test
    @DisplayName("a parameter value carries its name, location, value and origin")
    void a_parameter_value_is_a_plain_tuple() {
        ParameterValue value = ParameterValue.of("limit", ParameterLocation.QUERY,
                JsonValue.of(10L), ValueOrigin.DECLARED);

        assertThat(value.name()).isEqualTo("limit");
        assertThat(value.location()).isEqualTo(ParameterLocation.QUERY);
        assertThat(value.value()).isEqualTo(JsonValue.of(10L));
        assertThat(value.origin()).isEqualTo(ValueOrigin.DECLARED);
    }

    @Test
    @DisplayName("a parameter value must have a name")
    void a_name_is_required() {
        assertThatIllegalArgumentException().isThrownBy(() -> ParameterValue.of(" ",
                ParameterLocation.QUERY, JsonValue.of(1L), ValueOrigin.DECLARED));
    }

    @Test
    @DisplayName("the value chosen for a body is a BodyValue, not a parameter value")
    void the_body_is_not_a_parameter_value() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> ParameterValue.of("body", ParameterLocation.BODY,
                        JsonValue.of("{}"), ValueOrigin.DECLARED))
                .withMessageContaining("BodyValue");
    }
}
