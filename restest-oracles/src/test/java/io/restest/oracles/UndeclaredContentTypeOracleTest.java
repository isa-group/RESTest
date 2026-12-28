package io.restest.oracles;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.execution.Header;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.Payload;
import io.restest.core.model.ApiModel;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.RequestBodyModel;
import io.restest.core.model.ResponseModel;
import io.restest.core.model.SpecificationIssue;
import io.restest.core.oracle.Finding;
import io.restest.core.oracle.RestestFault;
import io.restest.core.oracle.WhyNotJudged;
import io.restest.core.schema.AnySchema;
import io.restest.core.schema.CanonicalSchema;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class UndeclaredContentTypeOracleTest {

    private static final Operation ADD_PET = Operation.of(HttpMethod.POST, "/pets")
            .withRequestBody(RequestBodyModel.json(AnySchema.of(), true))
            .withResponses(List.of(ResponseModel.json("200", AnySchema.of()),
                    ResponseModel.json("400", AnySchema.of()),
                    ResponseModel.json("500", AnySchema.of()),
                    ResponseModel.empty("404")));

    private static final Operation LIST_OWNERS = Operation.of(HttpMethod.GET, "/owners")
            .withResponses(List.of(
                    new ResponseModel("200", Map.of("application/*", AnySchema.of()), Map.of(),
                            Optional.empty()),
                    new ResponseModel("4XX", jsonThenXml(), Map.of(), Optional.empty())));

    private static final Operation LIST_VETS = Operation.of(HttpMethod.GET, "/vets")
            .withResponses(List.of(new ResponseModel("200", Map.of("*/*", AnySchema.of()),
                    Map.of(), Optional.empty())));

    private static final Operation LIST_VISITS = Operation.of(HttpMethod.GET, "/visits")
            .withResponses(List.of(ResponseModel.json("200", AnySchema.of())));

    private static final Operation LIST_CLINICS = Operation.of(HttpMethod.GET, "/clinics")
            .withResponses(List.of(ResponseModel.json("200", AnySchema.of())));

    private static final Operation LIST_KENNELS = Operation.of(HttpMethod.GET, "/kennels")
            .withResponses(List.of(ResponseModel.empty("200")));

    private static final ApiModel API = ApiModel.of("Pets", "1.0.0",
                    List.of(ADD_PET, LIST_OWNERS, LIST_VETS, LIST_VISITS, LIST_CLINICS,
                            LIST_KENNELS))
            .withIssues(List.of(SpecificationIssue.degraded("paths./visits.get.responses.400",
                    LIST_VISITS.id(), "the response '400' could not be represented"),
                    SpecificationIssue.degraded("paths./kennels.get.responses.200",
                            LIST_KENNELS.id(), "the response '200' could not be represented"),
                    SpecificationIssue.renamed("paths./clinics.get", LIST_CLINICS.id(),
                            "renamed to stay unique")));

    private final UndeclaredContentTypeOracle oracle = new UndeclaredContentTypeOracle();

    private static Map<String, CanonicalSchema> jsonThenXml() {
        Map<String, CanonicalSchema> types = new LinkedHashMap<>();
        types.put("application/json", AnySchema.of());
        types.put("application/xml", AnySchema.of());
        return types;
    }

    private List<Finding> judge(Operation operation, int status, List<Header> headers,
            Optional<Payload> body) {
        return oracle.judge(replied(operation, status, headers, body), API);
    }

    private static Interaction replied(Operation operation, int status, List<Header> headers,
            Optional<Payload> body) {
        return Attempts.replied(Attempts.testCase(operation.id()),
                Attempts.sentWithoutBody(operation.method(), operation.path()), status, headers,
                body);
    }

    private Optional<WhyNotJudged> why(Operation operation, int status, String contentType) {
        return oracle.judgement(replied(operation, status,
                        List.of(Header.of("Content-Type", contentType)),
                        Attempts.body("{}", "application/octet-stream")), API)
                .notJudged();
    }

    private List<Finding> judge(Operation operation, int status, List<Header> headers) {
        return judge(operation, status, headers, Attempts.body("{}", "application/octet-stream"));
    }

    private List<Finding> judge(Operation operation, int status, String contentType) {
        return judge(operation, status, List.of(Header.of("Content-Type", contentType)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"application/json", "APPLICATION/JSON",
            "application/json; charset=utf-8", "application/json;charset=ISO-8859-1"})
    void a_declared_content_type_is_not_reported_whatever_its_case_and_parameters(String contentType) {
        assertThat(judge(ADD_PET, 200, contentType)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"application/json", "application/xml", "application/pdf"})
    void a_content_type_a_declared_range_covers_is_not_reported(String contentType) {
        assertThat(judge(LIST_OWNERS, 200, contentType)).isEmpty();
    }

    @Test
    void a_content_type_declared_for_the_status_range_is_not_reported() {
        assertThat(judge(LIST_OWNERS, 404, "application/xml")).isEmpty();
    }

    @Test
    void an_undeclared_content_type_is_reported_with_the_declared_ones() {
        List<Finding> found = judge(ADD_PET, 400, "application/problem+json");

        assertThat(found).hasSize(1);
        Finding finding = found.get(0);
        assertThat(finding.category()).isEqualTo(RestestFault.UNDECLARED_CONTENT_TYPE);
        assertThat(finding.operation()).isEqualTo(ADD_PET.id());
        assertThat(finding.summary()).isEqualTo("the API answered 400 as "
                + "application/problem+json, which the document does not declare for that "
                + "status; it declares application/json");
        assertThat(finding.details()).isEmpty();
    }

    @Test
    void an_undeclared_content_type_is_reported_with_every_type_of_the_status_range() {
        assertThat(judge(LIST_OWNERS, 409, "text/html; charset=utf-8"))
                .extracting(Finding::summary)
                .containsExactly("the API answered 409 as text/html; charset=utf-8, which the "
                        + "document does not declare for that status; it declares "
                        + "application/json, application/xml");
    }

    @ParameterizedTest
    @ValueSource(strings = {"text/html", "text/json", "application/vnd.pets+json"})
    void a_content_type_resembling_a_declared_one_is_reported(String contentType) {
        assertThat(judge(ADD_PET, 200, contentType)).hasSize(1);
    }

    @Test
    void a_body_without_a_content_type_is_reported() {
        assertThat(judge(ADD_PET, 200, List.of()))
                .extracting(Finding::summary)
                .containsExactly("the API answered 200 with a body and no Content-Type; the "
                        + "document declares application/json");
    }

    @Test
    void a_body_with_an_empty_content_type_is_reported_as_without_one() {
        assertThat(judge(ADD_PET, 200, " "))
                .extracting(Finding::summary)
                .containsExactly("the API answered 200 with a body and no Content-Type; the "
                        + "document declares application/json");
    }

    @Test
    void a_value_that_is_not_a_content_type_is_reported_as_written() {
        assertThat(judge(ADD_PET, 200, "garbage")).extracting(Finding::summary)
                .containsExactly("the API answered 200 as garbage, which the document does "
                        + "not declare for that status; it declares application/json");
    }

    @Test
    void the_first_content_type_of_several_is_judged() {
        assertThat(judge(ADD_PET, 200, List.of(Header.of("Content-Type", "text/html"),
                Header.of("Content-Type", "application/json")))).hasSize(1);
        assertThat(judge(ADD_PET, 200, List.of(Header.of("Content-Type", "application/json"),
                Header.of("Content-Type", "text/html")))).isEmpty();
    }

    @Test
    void a_content_type_is_quoted_cut_short_and_without_control_characters() {
        String written = "text/" + "x".repeat(200) + "\u001b[31m";

        assertThat(judge(ADD_PET, 200, written)).extracting(Finding::summary)
                .singleElement().asString()
                .contains("as text/" + "x".repeat(95) + "...,")
                .doesNotContain("\u001b");
        assertThat(UndeclaredContentTypeOracle.quoted("a\u001b[2Jb\tc"))
                .isEqualTo("a?[2Jb?c");
        assertThat(UndeclaredContentTypeOracle.quoted("text/\u202Elmth\u200B"))
                .describedAs("what would reverse the text after it, or hide in it, is replaced")
                .isEqualTo("text/?lmth?");
        assertThat(UndeclaredContentTypeOracle.quoted("x".repeat(100)))
                .describedAs("a value as long as what is quoted is quoted whole")
                .isEqualTo("x".repeat(100));
        assertThat(UndeclaredContentTypeOracle.quoted("x".repeat(101)))
                .isEqualTo("x".repeat(100) + "...");
    }

    @Test
    void an_undeclared_content_type_with_part_of_its_body_is_reported() {
        assertThat(oracle.judge(Attempts.answeredWithPartOfTheBody(ADD_PET.id(), "/pets", 200,
                "text/html", "<html>", 5000), API)).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(ints = {500, 503})
    void a_server_error_is_left_to_other_oracles(int status) {
        assertThat(judge(ADD_PET, status, "application/problem+json")).isEmpty();
        assertThat(why(ADD_PET, status, "application/problem+json")).isEmpty();
    }

    @Test
    void a_status_below_500_is_judged_and_500_is_not() {
        assertThat(judge(LIST_OWNERS, 499, "text/html")).hasSize(1);
        assertThat(judge(ADD_PET, 500, "text/html")).isEmpty();
    }

    @Test
    void a_response_without_a_body_is_not_reported() {
        assertThat(judge(ADD_PET, 200, List.of(Header.of("Content-Type", "text/html")),
                Optional.empty()))
                .isEmpty();
        assertThat(oracle.judge(Attempts.answeredWithoutBody(ADD_PET.id(), "/pets", 200,
                "text/html"), API)).isEmpty();
        assertThat(oracle.judgement(Attempts.answeredWithoutBody(ADD_PET.id(), "/pets", 200,
                "text/html"), API).notJudged()).isEmpty();
    }

    @Test
    void an_undeclared_status_code_is_left_to_its_own_oracle() {
        assertThat(judge(ADD_PET, 201, "text/html")).isEmpty();
        assertThat(why(ADD_PET, 201, "text/html")).isEmpty();
    }

    @Test
    void a_status_code_declared_without_content_is_not_judged() {
        assertThat(judge(ADD_PET, 404, "text/html")).isEmpty();
        assertThat(judge(ADD_PET, 404, List.of())).isEmpty();
        assertThat(why(ADD_PET, 404, "text/html"))
                .contains(WhyNotJudged.NO_CONTENT_TYPE_DECLARED);
        assertThat(oracle.judgement(replied(ADD_PET, 404, List.of(),
                Attempts.body("{}", "application/octet-stream")), API).notJudged())
                .describedAs("with no Content-Type at all")
                .contains(WhyNotJudged.NO_CONTENT_TYPE_DECLARED);
    }

    @ParameterizedTest
    @ValueSource(strings = {"text/html", "garbage", " "})
    void a_response_of_an_operation_declaring_any_type_is_not_reported(String contentType) {
        assertThat(judge(LIST_VETS, 200, contentType)).isEmpty();
        assertThat(judge(LIST_VETS, 200, List.of())).isEmpty();
        assertThat(why(LIST_VETS, 200, contentType)).describedAs("judged, and fine").isEmpty();
    }

    @Test
    void an_operation_read_in_part_is_judged_only_on_the_types_it_read() {
        assertThat(judge(LIST_VISITS, 200, "text/html")).isEmpty();
        assertThat(why(LIST_VISITS, 200, "text/html")).contains(WhyNotJudged.READ_IN_PART);
        assertThat(judge(LIST_VISITS, 200, "application/json")).isEmpty();
        assertThat(why(LIST_VISITS, 200, "application/json")).isEmpty();
    }

    @Test
    void read_in_part_is_given_before_no_content_type_declared() {
        assertThat(why(LIST_KENNELS, 200, "text/html")).contains(WhyNotJudged.READ_IN_PART);
    }

    @Test
    void an_operation_only_renamed_is_judged() {
        assertThat(judge(LIST_CLINICS, 200, "text/html")).hasSize(1);
    }

    @Test
    void an_undeclared_operation_is_not_judged() {
        Interaction unknown = Attempts.answered(OperationId.of("GET /cats"), "/cats", 200,
                "text/html", "<p>");

        assertThat(oracle.judge(unknown, API)).isEmpty();
        assertThat(oracle.judgement(unknown, API).notJudged()).isEmpty();
    }

    @Test
    void a_broken_off_or_missing_response_is_not_reported() {
        assertThat(oracle.judge(Attempts.brokenOff(ADD_PET.id(), "/pets", 200), API))
                .isEmpty();
        assertThat(oracle.judge(Attempts.neverAnswered(ADD_PET.id(), "/pets"), API)).isEmpty();
    }

    private List<Finding> judge(HttpRequestRecord request) {
        return oracle.judge(Attempts.replied(Attempts.testCase(ADD_PET.id()), request, 400,
                List.of(Header.of("Content-Type", "text/html")),
                Attempts.body("<p>Bad request</p>", "text/html")), API);
    }

    @Test
    void a_response_to_a_body_of_a_kind_not_accepted_is_not_reported() {
        assertThat(judge(Attempts.sentWithBody(HttpMethod.POST, "/pets", "application/xml")))
                .isEmpty();
    }

    @Test
    void a_body_of_the_accepted_kind_written_differently_is_judged() {
        assertThat(judge(Attempts.sentWithBody(HttpMethod.POST, "/pets",
                "Application/JSON; charset=UTF-8"))).hasSize(1);
    }

    @Test
    void the_oracle_describes_itself() {
        assertThat(oracle.name()).isEqualTo("undeclared-content-type");
        assertThat(oracle.kind()).isEqualTo(RestestFault.UNDECLARED_CONTENT_TYPE);
        assertThat(oracle.what()).isEqualTo("the content type");
        assertThat(oracle.description()).contains("content type").contains("500");
    }
}
