package io.restest.core.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.restest.core.json.JsonValue;
import io.restest.core.schema.CanonicalSchema;
import io.restest.core.schema.ObjectSchema;
import io.restest.core.schema.StringSchema;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class MediaTypeLookupTest {

    private static final CanonicalSchema PET = ObjectSchema.of(Map.of("name", StringSchema.of()));

    @Test
    void schema_for_finds_a_json_body_asked_for_with_a_charset() {
        RequestBodyModel body = RequestBodyModel.json(PET, true);

        assertThat(body.schemaFor("application/json; charset=utf-8")).contains(PET);
    }

    @Test
    void a_media_type_in_capitals_is_lowered_and_found() {
        RequestBodyModel body = RequestBodyModel.ofShapes(true, Map.of("APPLICATION/JSON", PET));

        assertThat(body.schemaFor("application/json")).contains(PET);
        assertThat(body.mediaTypes()).containsExactly("application/json");
    }

    @Test
    void a_wildcard_range_matches_any_exact_media_type() {
        RequestBodyModel body = RequestBodyModel.ofShapes(true, Map.of("*/*", PET));

        assertThat(body.schemaFor("application/json")).contains(PET);
        assertThat(body.schemaFor("text/plain")).contains(PET);
    }

    @Test
    void the_most_specific_range_wins() {
        CanonicalSchema exact = ObjectSchema.of(Map.of("exact", StringSchema.of()));
        Map<String, CanonicalSchema> content = new LinkedHashMap<>();
        content.put("*/*", StringSchema.of());
        content.put("application/*", PET);
        content.put("application/json", exact);
        RequestBodyModel body = RequestBodyModel.ofShapes(true, content);

        assertThat(body.schemaFor("application/json")).contains(exact);
        assertThat(body.schemaFor("application/xml")).contains(PET);
        assertThat(body.schemaFor("text/plain")).contains(StringSchema.of());
    }

    @Test
    void a_media_type_without_subtype_matches_only_the_full_wildcard() {
        RequestBodyModel wild = RequestBodyModel.ofShapes(true, Map.of("*/*", PET));
        RequestBodyModel exact = RequestBodyModel.json(PET, true);

        assertThat(wild.schemaFor("nonsense")).contains(PET);
        assertThat(exact.schemaFor("nonsense")).isEmpty();
    }

    @Test
    void a_response_resolves_a_wildcard_range() {
        ResponseModel response = new ResponseModel("200", Map.of("*/*", PET), Map.of(),
                Optional.empty());

        assertThat(response.schemaFor("application/json; charset=utf-8")).contains(PET);
    }

    @Test
    void a_required_body_with_no_media_type_is_refused() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> RequestBodyModel.ofShapes(true, Map.of()));

        assertThat(RequestBodyModel.ofShapes(false, Map.of()).mediaTypes()).isEmpty();
    }

    @Test
    void a_body_with_two_schemas_for_one_media_type_is_refused() {
        Map<String, CanonicalSchema> content = new LinkedHashMap<>();
        content.put("application/json", PET);
        content.put("application/json; charset=utf-8", StringSchema.of());

        assertThatIllegalArgumentException()
                .isThrownBy(() -> RequestBodyModel.ofShapes(true, content))
                .withMessageContaining("application/json");
    }

    @Test
    void a_response_ignores_the_case_of_a_media_type() {
        ResponseModel response = ResponseModel.json("200", PET);

        assertThat(response.schemaFor("Application/JSON")).contains(PET);
        assertThat(response.schemaFor("application/xml")).isEmpty();
    }

    @Test
    void a_response_with_two_schemas_for_one_media_type_is_refused() {
        Map<String, CanonicalSchema> content = new LinkedHashMap<>();
        content.put("application/json", PET);
        content.put("APPLICATION/JSON ", StringSchema.of());

        assertThatIllegalArgumentException().isThrownBy(
                () -> new ResponseModel("200", content, Map.of(), Optional.empty()));
    }

    @Test
    void one_schema_under_two_spellings_of_a_media_type_is_kept() {
        Map<String, CanonicalSchema> content = new LinkedHashMap<>();
        content.put("application/json", PET);
        content.put("application/json;charset=UTF-8", PET);

        ResponseModel response = new ResponseModel("200", content, Map.of(), Optional.empty());

        assertThat(response.schemaFor("application/json")).contains(PET);
    }

    @Test
    void requires_body_is_true_only_for_a_required_body() {
        Operation withBody = Operation.of(HttpMethod.POST, "/pets")
                .withRequestBody(RequestBodyModel.json(PET, true));
        Operation withOptionalBody = Operation.of(HttpMethod.POST, "/pets")
                .withRequestBody(RequestBodyModel.json(PET, false));

        assertThat(withBody.requiresBody()).isTrue();
        assertThat(withOptionalBody.requiresBody()).isFalse();
        assertThat(Operation.of(HttpMethod.GET, "/pets").requiresBody()).isFalse();
    }

    @Test
    void examples_are_found_with_the_schema_of_their_media_type() {
        JsonValue sample = JsonValue.object(Map.of("name", JsonValue.of("Bobby")));
        RequestBodyModel body = new RequestBodyModel(true,
                Map.of("application/json", new BodyContent(PET, List.of(sample))),
                Optional.empty());

        assertThat(body.contentFor("application/json; charset=utf-8").orElseThrow().examples())
                .containsExactly(sample);
        assertThat(body.schemaFor("application/json")).contains(PET);
    }

    @Test
    void a_body_declared_without_examples_has_none() {
        assertThat(RequestBodyModel.json(PET, true).contentFor("application/json").orElseThrow()
                .examples()).isEmpty();
    }
}
