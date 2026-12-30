package io.restest.core.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.restest.core.schema.NumberKind;
import io.restest.core.schema.NumberSchema;
import io.restest.core.schema.ObjectSchema;
import io.restest.core.schema.StringSchema;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ParameterTest {

    @Test
    void a_path_parameter_is_always_required() {
        Parameter declaredOptional = Parameter.of("petId", ParameterLocation.PATH, false,
                NumberSchema.of(NumberKind.INTEGER));

        assertThat(declaredOptional.required()).isTrue();
    }

    @Test
    void a_query_parameter_is_required_only_when_declared_so() {
        assertThat(Parameter.of("limit", ParameterLocation.QUERY, false, StringSchema.of())
                .required()).isFalse();
        assertThat(Parameter.of("limit", ParameterLocation.QUERY, true, StringSchema.of())
                .required()).isTrue();
    }

    @Test
    void the_default_style_depends_on_the_location() {
        assertThat(Parameter.of("petId", ParameterLocation.PATH, true, StringSchema.of()).style())
                .isEqualTo(ParameterStyle.SIMPLE);
        assertThat(Parameter.of("tags", ParameterLocation.QUERY, false, StringSchema.of()).style())
                .isEqualTo(ParameterStyle.FORM);
        assertThat(Parameter.of("X-Trace", ParameterLocation.HEADER, false, StringSchema.of())
                .style()).isEqualTo(ParameterStyle.SIMPLE);
        assertThat(Parameter.of("session", ParameterLocation.COOKIE, false, StringSchema.of())
                .style()).isEqualTo(ParameterStyle.FORM);
    }

    @Test
    void only_the_form_style_explodes_by_default() {
        assertThat(Parameter.of("tags", ParameterLocation.QUERY, false, StringSchema.of())
                .explode()).isTrue();
        assertThat(Parameter.of("petId", ParameterLocation.PATH, true, StringSchema.of())
                .explode()).isFalse();
    }

    @Test
    void a_declared_style_and_explode_are_kept() {
        Parameter deepObject = new Parameter("filter", ParameterLocation.QUERY, false,
                ObjectSchema.of(Map.of("status", StringSchema.of())),
                ParameterStyle.DEEP_OBJECT, true, java.util.Optional.empty(),
                java.util.Optional.of("a structured filter"), java.util.List.of());

        assertThat(deepObject.style()).isEqualTo(ParameterStyle.DEEP_OBJECT);
        assertThat(deepObject.explode()).isTrue();
        assertThat(deepObject.description()).contains("a structured filter");
        assertThat(ParameterStyle.DEEP_OBJECT.explodesByDefault()).isFalse();
    }

    @Test
    void with_examples_copies_the_examples_given() {
        java.util.List<io.restest.core.json.JsonValue> samples = new java.util.ArrayList<>(
                java.util.List.of(io.restest.core.json.JsonValue.of("cluster-1")));
        Parameter cluster = Parameter.of("cluster_id", ParameterLocation.PATH, true,
                StringSchema.of()).withExamples(samples);
        samples.add(io.restest.core.json.JsonValue.of("cluster-2"));

        assertThat(Parameter.of("x", ParameterLocation.QUERY, false, StringSchema.of()).examples())
                .isEmpty();
        assertThat(cluster.examples())
                .containsExactly(io.restest.core.json.JsonValue.of("cluster-1"));
    }

    @Test
    void a_parameter_with_a_blank_name_is_refused() {
        assertThatIllegalArgumentException().isThrownBy(
                () -> Parameter.of("  ", ParameterLocation.QUERY, false, StringSchema.of()));
    }

    @Test
    void a_content_serialised_parameter_keeps_its_media_type_lowered() {
        Parameter filter = Parameter.ofContent("filter", ParameterLocation.QUERY, false,
                ObjectSchema.of(Map.of("status", StringSchema.of())),
                "APPLICATION/JSON; charset=utf-8");

        assertThat(filter.isContentSerialised()).isTrue();
        assertThat(filter.mediaType())
                .describedAs("normalised like every other media type in the model")
                .contains("application/json");
    }

    @Test
    void a_styled_parameter_is_not_content_serialised() {
        assertThat(Parameter.of("limit", ParameterLocation.QUERY, false, StringSchema.of())
                .isContentSerialised()).isFalse();
    }

    @Test
    void a_parameter_is_never_in_the_body() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Parameter.of("pet", ParameterLocation.BODY, true,
                        StringSchema.of()))
                .withMessageContaining("request body");
    }

    @Test
    void the_body_has_no_style() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> ParameterStyle.defaultFor(ParameterLocation.BODY));
    }

    @Test
    void styles_and_locations_are_spelled_the_way_a_document_writes_them() {
        assertThat(java.util.Arrays.stream(ParameterStyle.values()).map(ParameterStyle::written))
                .containsExactly("matrix", "label", "form", "simple", "spaceDelimited",
                        "pipeDelimited", "deepObject");
        assertThat(java.util.Arrays.stream(ParameterLocation.values())
                .map(ParameterLocation::written))
                .containsExactly("path", "query", "header", "cookie", "body");
    }
}
