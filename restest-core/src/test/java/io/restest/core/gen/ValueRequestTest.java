package io.restest.core.gen;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.restest.core.json.JsonValue;
import io.restest.core.model.OperationId;
import io.restest.core.model.ParameterLocation;
import io.restest.core.schema.ObjectSchema;
import io.restest.core.schema.StringSchema;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ValueRequestTest {

    private static final OperationId OPERATION = OperationId.of("GET /owners/{ownerId}");

    @Test
    void a_value_request_without_examples_has_none() {
        ValueRequest request =
                ValueRequest.of(OPERATION, "ownerId", ParameterLocation.PATH, StringSchema.of());

        assertThat(request.examples()).isEmpty();
    }

    @Test
    void about_another_schema_of_the_value_keeps_the_examples() {
        ValueRequest request = ValueRequest.of(OPERATION, "owner", ParameterLocation.QUERY,
                StringSchema.of(), List.of(JsonValue.of("Davis")));

        assertThat(request.about(ObjectSchema.of(Map.of())).examples())
                .describedAs("still the same value, so what the document said about it still holds")
                .containsExactly(JsonValue.of("Davis"));
    }

    @Test
    void about_a_property_drops_the_examples() {
        ValueRequest request = ValueRequest.of(OPERATION, "owner", ParameterLocation.QUERY,
                ObjectSchema.of(Map.of("firstName", StringSchema.of())),
                List.of(JsonValue.of("Davis")));

        assertThat(request.about("firstName", StringSchema.of()).examples())
                .describedAs("a sample owner is not a sample of the owner's first name")
                .isEmpty();
    }

    @Test
    void the_path_of_a_parameter_is_its_name() {
        ValueRequest request =
                ValueRequest.of(OPERATION, "ownerId", ParameterLocation.PATH, StringSchema.of());

        assertThat(request.path()).isEqualTo("ownerId");
    }

    @Test
    void about_a_property_takes_its_name_and_extends_the_path() {
        ValueRequest body = ValueRequest.of(OPERATION, "body", ParameterLocation.BODY,
                ObjectSchema.of(Map.of()));

        ValueRequest email = body.about("owner", ObjectSchema.of(Map.of()))
                .about("email", StringSchema.of());

        assertThat(email.name())
                .describedAs("the name alone is what a list of good e-mail addresses matches on")
                .isEqualTo("email");
        assertThat(email.path())
                .describedAs("the way down is what somebody who means this e-mail and no other "
                        + "writes")
                .isEqualTo("body.owner.email");
    }

    @Test
    void about_a_piece_of_puts_every_element_in_the_path() {
        ValueRequest body = ValueRequest.of(OPERATION, "body", ParameterLocation.BODY,
                ObjectSchema.of(Map.of()));

        ValueRequest label = body.about("tags", ObjectSchema.of(Map.of()))
                .aboutAPieceOf(ObjectSchema.of(Map.of()))
                .about("label", StringSchema.of());

        assertThat(label.path())
                .describedAs("there is no one element a value could be meant for, so a path names "
                        + "them all")
                .isEqualTo("body.tags[].label");
    }

    @Test
    void a_value_request_with_a_blank_name_is_refused() {
        assertThatIllegalArgumentException().isThrownBy(() ->
                ValueRequest.of(OPERATION, " ", ParameterLocation.QUERY, StringSchema.of()));
    }
}
