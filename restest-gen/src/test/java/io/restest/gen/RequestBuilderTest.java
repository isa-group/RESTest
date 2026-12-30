package io.restest.gen;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.restest.core.execution.BodyValue;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.ParameterValue;
import io.restest.core.execution.TestCase;
import io.restest.core.execution.ValueOrigin;
import io.restest.core.json.JsonValue;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import io.restest.core.model.Parameter;
import io.restest.core.model.ParameterLocation;
import io.restest.core.model.ParameterStyle;
import io.restest.core.model.RequestBodyModel;
import io.restest.core.model.ResponseModel;
import io.restest.core.schema.ArraySchema;
import io.restest.core.schema.CanonicalSchema;
import io.restest.core.schema.NumberKind;
import io.restest.core.schema.NumberSchema;
import io.restest.core.schema.ObjectSchema;
import io.restest.core.schema.StringSchema;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class RequestBuilderTest {

    private static final String BASE = "https://example.com/api/v3";

    @Test
    void a_path_parameter_fills_its_placeholder() {
        Operation operation = Operation.of(HttpMethod.GET, "/pets/{petId}",
                List.of(Parameter.of("petId", ParameterLocation.PATH, true, StringSchema.of())));

        HttpRequestRecord request = build(operation,
                value("petId", ParameterLocation.PATH, JsonValue.of("p-1")));

        assertThat(request.url()).isEqualTo("https://example.com/api/v3/pets/p-1");
        assertThat(request.method()).isEqualTo(HttpMethod.GET);
    }

    @Test
    void a_path_value_that_would_change_the_url_is_encoded() {
        Operation operation = Operation.of(HttpMethod.GET, "/pets/{petId}",
                List.of(Parameter.of("petId", ParameterLocation.PATH, true, StringSchema.of())));

        HttpRequestRecord request = build(operation,
                value("petId", ParameterLocation.PATH, JsonValue.of("a/b cé")));

        assertThat(request.url())
                .describedAs("a slash in a value must not become another part of the path")
                .isEqualTo("https://example.com/api/v3/pets/a%2Fb%20c%C3%A9");
    }

    @Test
    void query_parameters_are_named_and_encoded_after_the_question_mark() {
        Operation operation = Operation.of(HttpMethod.GET, "/pets", List.of(
                Parameter.of("status", ParameterLocation.QUERY, false, StringSchema.of()),
                Parameter.of("limit", ParameterLocation.QUERY, false,
                        NumberSchema.of(NumberKind.INTEGER))));

        HttpRequestRecord request = build(operation,
                value("status", ParameterLocation.QUERY, JsonValue.of("for sale")),
                value("limit", ParameterLocation.QUERY, JsonValue.of(20)));

        assertThat(request.url())
                .isEqualTo("https://example.com/api/v3/pets?status=for%20sale&limit=20");
    }

    @Test
    void an_array_in_the_query_is_repeated_or_joined_as_its_style_asks() {
        Parameter exploded = new Parameter("tags", ParameterLocation.QUERY, false,
                ArraySchema.of(StringSchema.of()), ParameterStyle.FORM, true, Optional.empty(),
                Optional.empty(), List.of());
        Parameter joined = new Parameter("tags", ParameterLocation.QUERY, false,
                ArraySchema.of(StringSchema.of()), ParameterStyle.FORM, false, Optional.empty(),
                Optional.empty(), List.of());
        JsonValue tags = JsonValue.array(JsonValue.of("cat"), JsonValue.of("dog"));

        assertThat(build(Operation.of(HttpMethod.GET, "/pets", List.of(exploded)),
                value("tags", ParameterLocation.QUERY, tags)).url())
                .isEqualTo("https://example.com/api/v3/pets?tags=cat&tags=dog");
        assertThat(build(Operation.of(HttpMethod.GET, "/pets", List.of(joined)),
                value("tags", ParameterLocation.QUERY, tags)).url())
                .isEqualTo("https://example.com/api/v3/pets?tags=cat%2Cdog");
    }

    @Test
    void an_exploded_object_in_the_query_is_written_as_its_members() {
        Parameter filter = new Parameter("filter", ParameterLocation.QUERY, false,
                ObjectSchema.of(Map.of()), ParameterStyle.FORM, true, Optional.empty(),
                Optional.empty(), List.of());
        Map<String, JsonValue> members = new LinkedHashMap<>();
        members.put("colour", JsonValue.of("black"));
        members.put("age", JsonValue.of(3));

        HttpRequestRecord request = build(
                Operation.of(HttpMethod.GET, "/pets", List.of(filter)),
                value("filter", ParameterLocation.QUERY, JsonValue.object(members)));

        assertThat(request.url()).isEqualTo("https://example.com/api/v3/pets?colour=black&age=3");
    }

    @Test
    void a_header_parameter_becomes_a_header_and_a_cookie_parameter_a_cookie() {
        Operation operation = Operation.of(HttpMethod.GET, "/pets", List.of(
                Parameter.of("X-Trace", ParameterLocation.HEADER, false, StringSchema.of()),
                Parameter.of("session", ParameterLocation.COOKIE, false, StringSchema.of()),
                Parameter.of("theme", ParameterLocation.COOKIE, false, StringSchema.of())));

        HttpRequestRecord request = build(operation,
                value("X-Trace", ParameterLocation.HEADER, JsonValue.of("abc-123")),
                value("session", ParameterLocation.COOKIE, JsonValue.of("s-1")),
                value("theme", ParameterLocation.COOKIE, JsonValue.of("dark")));

        assertThat(request.headerValues("X-Trace")).containsExactly("abc-123");
        assertThat(request.headerValues("Cookie"))
                .describedAs("every cookie travels in one header, as HTTP requires")
                .containsExactly("session=s-1; theme=dark");
        assertThat(request.url()).isEqualTo("https://example.com/api/v3/pets");
    }

    @Test
    void a_value_in_a_location_the_operation_does_not_declare_is_written_as_that_location_writes() {
        Operation operation = Operation.of(HttpMethod.GET, "/pets", List.of(
                Parameter.of("limit", ParameterLocation.QUERY, true, StringSchema.of()),
                Parameter.of("X-Trace", ParameterLocation.HEADER, true, StringSchema.of()),
                Parameter.of("session", ParameterLocation.COOKIE, true, StringSchema.of())));

        HttpRequestRecord request = build(operation,
                value("limit", ParameterLocation.HEADER, JsonValue.of("10")),
                value("X-Trace", ParameterLocation.COOKIE, JsonValue.of("t 1")),
                value("session", ParameterLocation.QUERY, JsonValue.array(JsonValue.of("a"),
                        JsonValue.of("b"))));

        assertThat(request.headerValues("limit")).containsExactly("10");
        assertThat(request.headerValues("Cookie")).containsExactly("X-Trace=t%201");
        assertThat(request.url())
                .describedAs("a list spread out one piece per element, as the query string does "
                        + "when nothing says otherwise")
                .isEqualTo("https://example.com/api/v3/pets?session=a&session=b");
    }

    @Test
    void an_operation_without_parameters_is_just_its_url() {
        assertThat(build(Operation.of(HttpMethod.GET, "/pets")).url())
                .isEqualTo("https://example.com/api/v3/pets");
    }

    @Test
    void a_trailing_slash_on_the_base_url_is_not_doubled() {
        HttpRequestRecord request = RequestBuilder.build(Operation.of(HttpMethod.GET, "/pets"),
                TestCase.of(Operation.of(HttpMethod.GET, "/pets").id(), List.of()),
                "https://example.com/api/v3/");

        assertThat(request.url()).isEqualTo("https://example.com/api/v3/pets");
    }

    @Test
    void a_parameter_without_a_value_is_left_out() {
        Operation operation = Operation.of(HttpMethod.GET, "/pets", List.of(
                Parameter.of("status", ParameterLocation.QUERY, false, StringSchema.of())));

        assertThat(build(operation).url()).isEqualTo("https://example.com/api/v3/pets");
    }

    @Test
    void a_missing_path_value_is_refused() {
        Operation operation = Operation.of(HttpMethod.GET, "/pets/{petId}",
                List.of(Parameter.of("petId", ParameterLocation.PATH, true, StringSchema.of())));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> build(operation))
                .withMessageContaining("petId");
    }

    @Test
    void an_unsupported_style_is_refused_by_name() {
        Parameter deepObject = new Parameter("filter", ParameterLocation.QUERY, false,
                ObjectSchema.of(Map.of()), ParameterStyle.DEEP_OBJECT, true, Optional.empty(),
                Optional.empty(), List.of());
        Parameter asJson = Parameter.ofContent("filter", ParameterLocation.QUERY, false,
                ObjectSchema.of(Map.of()), "application/json");

        assertThat(RequestBuilder.whatCannotBeAssembled(
                Operation.of(HttpMethod.GET, "/pets", List.of(deepObject))))
                .hasValueSatisfying(reason -> assertThat(reason)
                        .describedAs("named the way the document writes it, not as a constant")
                        .contains("'deepObject' style")
                        .doesNotContain("DEEP_OBJECT"));
        assertThat(RequestBuilder.whatCannotBeAssembled(
                Operation.of(HttpMethod.GET, "/pets", List.of(asJson))))
                .hasValueSatisfying(reason -> assertThat(reason).contains("application/json"));
        assertThat(RequestBuilder.whatCannotBeAssembled(Operation.of(HttpMethod.GET, "/pets")))
                .isEmpty();
    }

    @Test
    void a_get_or_a_head_insisting_on_a_body_cannot_be_built() {
        RequestBodyModel required = RequestBodyModel.json(
                ObjectSchema.of(Map.of("name", StringSchema.of())), true);

        assertThat(RequestBuilder.whatCannotBeAssembled(
                Operation.of(HttpMethod.GET, "/pets/search").withRequestBody(required)))
                .hasValue("it requires a request body, and RESTest cannot send one with a GET "
                        + "request");
        assertThat(RequestBuilder.whatCannotBeAssembled(
                Operation.of(HttpMethod.HEAD, "/pets/search").withRequestBody(required)))
                .hasValue("it requires a request body, and RESTest cannot send one with a HEAD "
                        + "request");
    }

    @Test
    void a_body_a_get_merely_accepts_does_not_stop_its_requests_being_built() {
        Operation search = Operation.of(HttpMethod.GET, "/pets/search").withRequestBody(
                RequestBodyModel.json(ObjectSchema.of(Map.of("name", StringSchema.of())), false));

        assertThat(RequestBuilder.whatCannotBeAssembled(search)).isEmpty();
    }

    @Test
    void every_other_method_insisting_on_a_body_is_built_with_it() {
        RequestBodyModel required = RequestBodyModel.json(StringSchema.of(), true);

        for (HttpMethod method : HttpMethod.values()) {
            if (method == HttpMethod.GET || method == HttpMethod.HEAD) {
                continue;
            }
            assertThat(RequestBuilder.whatCannotBeAssembled(
                    Operation.of(method, "/pets").withRequestBody(required)))
                    .describedAs("a %s request with the body its document requires", method)
                    .isEmpty();
        }
    }

    @Test
    void a_parameter_that_cannot_be_written_is_named_before_the_body() {
        Parameter deepObject = new Parameter("filter", ParameterLocation.QUERY, false,
                ObjectSchema.of(Map.of()), ParameterStyle.DEEP_OBJECT, true, Optional.empty(),
                Optional.empty(), List.of());
        Operation search = Operation.of(HttpMethod.GET, "/pets/search", List.of(deepObject))
                .withRequestBody(RequestBodyModel.json(StringSchema.of(), true));

        assertThat(RequestBuilder.whatCannotBeAssembled(search))
                .hasValueSatisfying(reason -> assertThat(reason).contains("'deepObject' style"));
    }

    // --- what review found this builder getting wrong ------------------------------------------

    @Test
    void an_empty_path_value_is_refused() {
        Operation operation = Operation.of(HttpMethod.GET, "/pets/{petId}/tags",
                List.of(Parameter.of("petId", ParameterLocation.PATH, true, StringSchema.of())));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> build(operation,
                        value("petId", ParameterLocation.PATH, JsonValue.of(""))))
                .withMessageContaining("would address a different resource");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> build(operation,
                        value("petId", ParameterLocation.PATH, JsonValue.NULL)))
                .withMessageContaining("empty");
    }

    @Test
    void a_base_url_with_a_query_string_is_refused() {
        Operation operation = Operation.of(HttpMethod.GET, "/pets");
        TestCase testCase = TestCase.of(operation.id(), List.of());

        assertThatIllegalArgumentException()
                .isThrownBy(() -> RequestBuilder.build(operation, testCase,
                        "https://example.com/api?key=secret"))
                .withMessageContaining("query string");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> RequestBuilder.build(operation, testCase, "  "))
                .withMessageContaining("address");
    }

    @Test
    void repeated_trailing_slashes_are_trimmed() {
        Operation operation = Operation.of(HttpMethod.GET, "/pets");

        assertThat(RequestBuilder.build(operation, TestCase.of(operation.id(), List.of()),
                "https://example.com/api//").url())
                .isEqualTo("https://example.com/api/pets");
    }

    @Test
    void a_header_value_containing_a_line_break_is_refused() {
        Operation operation = Operation.of(HttpMethod.GET, "/pets", List.of(
                Parameter.of("X-Trace", ParameterLocation.HEADER, false, StringSchema.of())));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> build(operation, value("X-Trace", ParameterLocation.HEADER,
                        JsonValue.of("a\r\nX-Injected: 1"))))
                .withMessageContaining("no header can carry");
    }

    @Test
    void a_value_a_header_cannot_carry_is_refused_for_a_header_only() {
        // The engine refuses a header value outside printable ASCII and the request is never sent.
        // Asking the same question here is what keeps a list of deliberately awkward values from
        // spending a run on requests that cannot leave the machine - and it is asked of the header
        // only, because a query string is percent-encoded and carries anything.
        for (String refused : List.of("\u001b[31m", "\ud83d\ude42", "مرحبا", "a\nb", "\u0000")) {
            assertThat(RequestBuilder.canBeSentFrom(JsonValue.of(refused), ParameterLocation.HEADER))
                    .describedAs("a header cannot carry %s", refused).isFalse();
            assertThat(RequestBuilder.canBeSentFrom(JsonValue.of(refused), ParameterLocation.QUERY))
                    .describedAs("a query string carries %s, encoded", refused).isTrue();
        }
        for (String carried : List.of("", " ", "\t", "plain", "'\"<>", "../..")) {
            assertThat(RequestBuilder.canBeSentFrom(JsonValue.of(carried), ParameterLocation.HEADER))
                    .describedAs("a header carries %s", carried).isTrue();
        }
    }

    @Test
    void a_cookie_value_with_a_separator_is_encoded() {
        Operation operation = Operation.of(HttpMethod.GET, "/pets", List.of(
                Parameter.of("session", ParameterLocation.COOKIE, false, StringSchema.of())));

        HttpRequestRecord request = build(operation,
                value("session", ParameterLocation.COOKIE, JsonValue.of("a; theme=dark")));

        assertThat(request.headerValues("Cookie")).containsExactly("session=a%3B%20theme%3Ddark");
    }

    @Test
    void a_json_body_is_sent_as_json_with_its_content_type() {
        Operation operation = Operation.of(HttpMethod.POST, "/pets")
                .withRequestBody(RequestBodyModel.json(ObjectSchema.of(Map.of()), true));
        BodyValue body = new BodyValue("application/json",
                JsonValue.object(Map.of("name", JsonValue.of("Bobby"))),
                new ValueOrigin.Generated("test"));

        HttpRequestRecord request = RequestBuilder.build(operation,
                TestCase.of(operation.id(), List.of(), body), BASE);

        assertThat(new String(request.body().orElseThrow().content(), StandardCharsets.UTF_8))
                .isEqualTo("{\"name\":\"Bobby\"}");
        assertThat(request.body().orElseThrow().mediaType()).isEqualTo("application/json");
        assertThat(request.headerValues("Content-Type")).containsExactly("application/json");
    }

    @Test
    void a_form_body_is_sent_as_encoded_form_fields() {
        Operation operation = Operation.of(HttpMethod.POST, "/features")
                .withRequestBody(RequestBodyModel.ofShapes(true,
                        Map.of("application/x-www-form-urlencoded", ObjectSchema.of(Map.of()))));
        Map<String, JsonValue> fields = new LinkedHashMap<>();
        fields.put("name", JsonValue.of("a name with spaces & an ampersand"));
        fields.put("tags", JsonValue.array(List.of(JsonValue.of("one"), JsonValue.of("two"))));
        BodyValue body = new BodyValue("application/x-www-form-urlencoded",
                JsonValue.object(fields), new ValueOrigin.Generated("test"));

        HttpRequestRecord request = RequestBuilder.build(operation,
                TestCase.of(operation.id(), List.of(), body), BASE);

        assertThat(new String(request.body().orElseThrow().content(), StandardCharsets.UTF_8))
                .isEqualTo("name=a%20name%20with%20spaces%20%26%20an%20ampersand&tags=one&tags=two");
        assertThat(request.headerValues("Content-Type"))
                .containsExactly("application/x-www-form-urlencoded");
    }

    @Test
    void a_body_with_its_sent_as_text_is_sent_exactly_so_with_its_media_type() {
        Operation operation = Operation.of(HttpMethod.POST, "/features")
                .withRequestBody(RequestBodyModel.json(ObjectSchema.of(Map.of()), true));
        BodyValue made = new BodyValue("application/json",
                JsonValue.object(Map.of("name", JsonValue.of("Rex"))),
                new ValueOrigin.Generated("test"));

        HttpRequestRecord cut = RequestBuilder.build(operation, TestCase.of(operation.id(),
                List.of(), made.withTextSent("application/json", "{\"name\":")), BASE);
        HttpRequestRecord empty = RequestBuilder.build(operation, TestCase.of(operation.id(),
                List.of(), made.withTextSent("application/json", "")), BASE);
        HttpRequestRecord relabelled = RequestBuilder.build(operation, TestCase.of(operation.id(),
                List.of(), made.withTextSent("application/x-www-form-urlencoded",
                        "{\"name\":\"Rex\"}")), BASE);

        assertThat(new String(cut.body().orElseThrow().content(), StandardCharsets.UTF_8))
                .isEqualTo("{\"name\":");
        assertThat(empty.body().orElseThrow().content()).isEmpty();
        assertThat(empty.headerValues("Content-Type")).containsExactly("application/json");
        assertThat(new String(relabelled.body().orElseThrow().content(), StandardCharsets.UTF_8))
                .describedAs("the text is sent as it is, not written out as the fields of a form "
                        + "because the media type says form")
                .isEqualTo("{\"name\":\"Rex\"}");
        assertThat(relabelled.headerValues("Content-Type"))
                .containsExactly("application/x-www-form-urlencoded");
    }

    @Test
    void a_form_body_that_is_not_an_object_is_refused() {
        Operation operation = Operation.of(HttpMethod.POST, "/features")
                .withRequestBody(RequestBodyModel.ofShapes(true,
                        Map.of("application/x-www-form-urlencoded", StringSchema.of())));
        BodyValue body = new BodyValue("application/x-www-form-urlencoded",
                JsonValue.of("just a word"), new ValueOrigin.Generated("test"));

        assertThatIllegalArgumentException().isThrownBy(() -> RequestBuilder.build(operation,
                TestCase.of(operation.id(), List.of(), body), BASE));
    }

    @Test
    void the_accept_header_comes_from_what_the_operation_returns() {
        Operation operation = Operation.of(HttpMethod.GET, "/pets")
                .withResponses(List.of(
                        new ResponseModel("200", Map.of("application/vnd.example.v2+json",
                                ObjectSchema.of(Map.of())), Map.of(), Optional.empty()),
                        new ResponseModel("404", Map.of("application/problem+json",
                                ObjectSchema.of(Map.of())), Map.of(), Optional.empty())));

        assertThat(build(operation).headerValues("Accept"))
                .describedAs("only what a successful answer would be written in")
                .containsExactly("application/vnd.example.v2+json");
    }

    @Test
    void a_media_type_that_can_be_read_back_is_asked_first_and_the_rest_at_lower_quality() {
        Map<String, CanonicalSchema> served = new LinkedHashMap<>();
        served.put("application/xml", ObjectSchema.of(Map.of()));
        served.put("application/json", ObjectSchema.of(Map.of()));
        Operation operation = Operation.of(HttpMethod.GET, "/pets")
                .withResponses(List.of(new ResponseModel("200", served, Map.of(),
                        Optional.empty())));

        assertThat(build(operation).headerValues("Accept"))
                .describedAs("several documents in the corpus offer XML before JSON, and a reply "
                        + "in XML is one no oracle here can judge against the declared shape")
                .containsExactly("application/json, application/xml;q=0.5");
    }

    @Test
    void a_media_type_that_cannot_be_read_back_is_still_asked_for() {
        Operation operation = Operation.of(HttpMethod.GET, "/report")
                .withResponses(List.of(new ResponseModel("200",
                        Map.of("text/csv", StringSchema.of()), Map.of(), Optional.empty())));

        assertThat(build(operation).headerValues("Accept"))
                .describedAs("asking for nothing but JSON would earn a 406 from an API that never "
                        + "offered any")
                .containsExactly("text/csv");
    }

    @Test
    void an_operation_declaring_no_response_content_accepts_anything() {
        assertThat(build(Operation.of(HttpMethod.GET, "/pets")).headerValues("Accept"))
                .describedAs("what leaving the header out means anyway, said out loud for the "
                        + "servers that treat a missing header as something else")
                .containsExactly("*/*");
    }

    @Test
    void an_operation_whose_only_success_has_no_content_accepts_anything() {
        Operation deletePet = Operation.of(HttpMethod.DELETE, "/pets")
                .withResponses(List.of(ResponseModel.empty("204")));

        assertThat(build(deletePet).headerValues("Accept")).containsExactly("*/*");
    }

    @Test
    void a_declared_accept_header_is_not_overwritten() {
        Operation operation = Operation.of(HttpMethod.GET, "/pets", List.of(
                Parameter.of("Accept", ParameterLocation.HEADER, true, StringSchema.of())))
                .withResponses(List.of(ResponseModel.json("200", ObjectSchema.of(Map.of()))));

        HttpRequestRecord request = build(operation,
                value("Accept", ParameterLocation.HEADER, JsonValue.of("text/csv")));

        assertThat(request.headerValues("Accept")).containsExactly("text/csv");
    }

    @Test
    void the_media_type_sent_prefers_json_answers_a_range_with_json_and_an_upload_with_nothing() {
        Map<String, CanonicalSchema> both = new LinkedHashMap<>();
        both.put("application/xml", ObjectSchema.of(Map.of()));
        both.put("application/json", ObjectSchema.of(Map.of()));

        assertThat(RequestBuilder.mediaTypeToSend(RequestBodyModel.ofShapes(true, both)))
                .describedAs("JSON wherever it is offered, whatever order the document wrote")
                .contains("application/json");
        assertThat(RequestBuilder.mediaTypeToSend(RequestBodyModel.ofShapes(true,
                Map.of("application/vnd.example.v2+json", ObjectSchema.of(Map.of())))))
                .describedAs("a versioned JSON media type is JSON, and is declared as written")
                .contains("application/vnd.example.v2+json");
        assertThat(RequestBuilder.mediaTypeToSend(RequestBodyModel.ofShapes(true,
                Map.of("*/*", ObjectSchema.of(Map.of())))))
                .describedAs("a range is a promise to accept several things; one has to be named")
                .contains("application/json");
        assertThat(RequestBuilder.mediaTypeToSend(RequestBodyModel.ofShapes(true,
                Map.of("application/x-www-form-urlencoded", ObjectSchema.of(Map.of())))))
                .contains("application/x-www-form-urlencoded");
        assertThat(RequestBuilder.mediaTypeToSend(RequestBodyModel.ofShapes(true,
                Map.of("multipart/form-data", ObjectSchema.of(Map.of())))))
                .describedAs("a file upload is not written yet, and is not guessed at")
                .isEmpty();
    }

    private static HttpRequestRecord build(Operation operation, ParameterValue... values) {
        return RequestBuilder.build(operation, TestCase.of(operation.id(), List.of(values)), BASE);
    }

    private static ParameterValue value(String name, ParameterLocation location, JsonValue value) {
        return ParameterValue.of(name, location, value, new ValueOrigin.Generated("test"));
    }
}
