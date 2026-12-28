package io.restest.oracles;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.execution.Header;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.Intent;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class UndeclaredStatusOracleTest {

    private static final Operation LIST_PETS = Operation.of(HttpMethod.GET, "/pets")
            .withResponses(List.of(ResponseModel.json("200", AnySchema.of()),
                    ResponseModel.empty("404")));

    private static final Operation ADD_PET = Operation.of(HttpMethod.POST, "/pets")
            .withRequestBody(RequestBodyModel.json(AnySchema.of(), true))
            .withResponses(List.of(ResponseModel.empty("201")));

    private static final Operation ADD_OWNER = Operation.of(HttpMethod.POST, "/owners")
            .withRequestBody(RequestBodyModel.ofShapes(true,
                    Map.of("application/*", AnySchema.of())))
            .withResponses(List.of(ResponseModel.empty("201")));

    private static final Operation LIST_VISITS = Operation.of(HttpMethod.GET, "/visits")
            .withResponses(List.of(ResponseModel.json("2XX", AnySchema.of())));

    private static final Operation LIST_OWNERS = Operation.of(HttpMethod.GET, "/owners")
            .withResponses(List.of(ResponseModel.json("200", AnySchema.of()),
                    ResponseModel.empty("default")));

    private static final Operation HEALTH = Operation.of(HttpMethod.GET, "/health");

    private static final Operation LIST_VETS = Operation.of(HttpMethod.GET, "/vets")
            .withResponses(List.of(ResponseModel.json("200", AnySchema.of())));

    private static final Operation LIST_CLINICS = Operation.of(HttpMethod.GET, "/clinics")
            .withResponses(List.of(ResponseModel.json("200", AnySchema.of())));

    private static final Operation LIST_KENNELS = Operation.of(HttpMethod.GET, "/kennels");

    private static final ApiModel API = ApiModel.of("Pets", "1.0.0", List.of(LIST_PETS, ADD_PET,
                    ADD_OWNER, LIST_VISITS, LIST_OWNERS, HEALTH, LIST_VETS, LIST_CLINICS,
                    LIST_KENNELS))
            .withIssues(List.of(SpecificationIssue.degraded("paths./vets.get.responses.404",
                    LIST_VETS.id(), "the response '404' is a reference that does not resolve to "
                            + "anything the document declares"),
                    SpecificationIssue.degraded("paths./kennels.get.responses.200",
                            LIST_KENNELS.id(), "the response '200' is a reference that does not "
                                    + "resolve to anything the document declares"),
                    SpecificationIssue.renamed("paths./clinics.get", LIST_CLINICS.id(),
                            "renamed to stay unique")));

    private final UndeclaredStatusOracle oracle = new UndeclaredStatusOracle();

    private List<Finding> judge(Operation operation, int status) {
        return oracle.judge(answered(operation, status), API);
    }

    private Optional<WhyNotJudged> why(Operation operation, int status) {
        return oracle.judgement(answered(operation, status), API).notJudged();
    }

    private static Interaction answered(Operation operation, int status) {
        return Attempts.answered(operation.id(), operation.path(), status, "application/json",
                "{}");
    }

    @Test
    void a_status_code_declared_by_its_number_is_not_reported() {
        assertThat(judge(LIST_PETS, 200)).isEmpty();
        assertThat(judge(LIST_PETS, 404)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {200, 201, 204, 299})
    void a_status_code_declared_by_its_range_is_not_reported(int status) {
        assertThat(judge(LIST_VISITS, status)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {201, 302, 400, 418, 499})
    void a_status_code_a_default_response_covers_is_not_reported(int status) {
        assertThat(judge(LIST_OWNERS, status)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {100, 201, 302, 400, 499})
    void an_undeclared_status_code_below_500_is_reported_with_the_declared_ones(int status) {
        List<Finding> found = judge(LIST_PETS, status);

        assertThat(found).hasSize(1);
        Finding finding = found.get(0);
        assertThat(finding.category()).isEqualTo(RestestFault.UNDECLARED_STATUS_CODE);
        assertThat(finding.operation()).isEqualTo(LIST_PETS.id());
        assertThat(finding.summary()).isEqualTo("the API answered " + status + ", which the "
                + "document does not declare for this operation; it declares 200, 404");
        assertThat(finding.details()).isEmpty();
    }

    @Test
    void the_declared_status_codes_are_named_as_the_document_writes_them() {
        Operation odd = Operation.of(HttpMethod.GET, "/odd")
                .withResponses(List.of(ResponseModel.empty("404"), ResponseModel.empty("2xx")));

        assertThat(oracle.judge(Attempts.answered(odd.id(), "/odd", 302, "text/html", "<p>"),
                ApiModel.of("Odd", "1", List.of(odd))))
                .extracting(Finding::summary)
                .containsExactly("the API answered 302, which the document does not declare "
                        + "for this operation; it declares 404, 2XX");
    }

    @Test
    void an_undeclared_status_code_to_a_request_broken_on_purpose_is_reported() {
        Interaction refused = Attempts.answered(Attempts.changed(LIST_PETS.id(),
                Intent.REFUSAL_EXPECTED, "wrongType", "sent a word where a number goes"),
                "/pets", 400);

        assertThat(oracle.judge(refused, API)).hasSize(1);
    }

    @Test
    void an_undeclared_status_code_with_part_of_its_body_is_reported() {
        assertThat(oracle.judge(Attempts.answeredWithPartOfTheBody(LIST_PETS.id(), "/pets",
                201, "application/json", "{\"na", 5000), API)).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(ints = {99, 500, 501, 503, 599, 600})
    void a_server_error_or_a_code_outside_100_to_599_is_not_judged(int status) {
        assertThat(judge(LIST_PETS, status)).isEmpty();
        assertThat(why(LIST_PETS, status)).describedAs("nothing for this rule to judge")
                .isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {200, 400, 404})
    void an_operation_declaring_no_response_is_not_judged(int status) {
        assertThat(judge(HEALTH, status)).isEmpty();
        assertThat(why(HEALTH, status)).contains(WhyNotJudged.NO_REPLY_DECLARED);
    }

    @Test
    void an_operation_read_in_part_is_not_judged_while_the_others_are() {
        assertThat(judge(LIST_VETS, 404)).isEmpty();
        assertThat(why(LIST_VETS, 404)).contains(WhyNotJudged.READ_IN_PART);
        assertThat(judge(LIST_PETS, 400)).hasSize(1);
    }

    @Test
    void read_in_part_is_given_before_no_response_declared() {
        assertThat(why(LIST_KENNELS, 200)).contains(WhyNotJudged.READ_IN_PART);
    }

    @Test
    void a_declared_code_on_an_operation_read_in_part_is_judged() {
        assertThat(judge(LIST_VETS, 200)).isEmpty();
        assertThat(why(LIST_VETS, 200)).isEmpty();
    }

    @Test
    void an_operation_only_renamed_is_judged() {
        assertThat(judge(LIST_CLINICS, 400)).hasSize(1);
    }

    @Test
    void an_undeclared_operation_is_not_judged() {
        Interaction unknown = Attempts.answered(OperationId.of("GET /cats"), "/cats", 400,
                "application/json", "{}");

        assertThat(oracle.judge(unknown, API)).isEmpty();
        assertThat(oracle.judgement(unknown, API).notJudged()).isEmpty();
    }

    @Test
    void an_operation_sharing_its_name_with_a_skipped_one_is_judged() {
        ApiModel withASkippedNamesake = API.withIssues(List.of(SpecificationIssue.skipped(
                "paths./pets/{petId}.get", LIST_PETS.id(), "the operation could not be "
                        + "represented")));

        assertThat(oracle.judge(Attempts.answered(LIST_PETS.id(), "/pets", 400,
                "application/json", "{}"), withASkippedNamesake)).hasSize(1);
    }

    @Test
    void a_broken_off_or_missing_response_is_not_judged() {
        assertThat(oracle.judge(Attempts.brokenOff(LIST_PETS.id(), "/pets", 400), API))
                .isEmpty();
        assertThat(oracle.judge(Attempts.neverAnswered(LIST_PETS.id(), "/pets"), API))
                .isEmpty();
        assertThat(oracle.judgement(Attempts.brokenOff(LIST_PETS.id(), "/pets", 400), API)
                .notJudged()).isEmpty();
    }

    private List<Finding> judge(Operation operation, HttpRequestRecord request) {
        return oracle.judge(Attempts.replied(Attempts.testCase(operation.id()), request, 415,
                List.of(Header.of("Content-Type", "text/html")),
                Attempts.body("<p>Unsupported</p>", "text/html")), API);
    }

    @Test
    void a_response_to_a_body_of_a_kind_not_accepted_is_not_judged() {
        assertThat(judge(ADD_PET, Attempts.sentWithBody(HttpMethod.POST, "/pets",
                "text/plain"))).isEmpty();
        assertThat(oracle.judgement(Attempts.replied(Attempts.testCase(ADD_PET.id()),
                Attempts.sentWithBody(HttpMethod.POST, "/pets", "text/plain"), 415,
                List.of(), Optional.empty()), API).notJudged())
                .describedAs("not one the rule could not judge: nothing to judge").isEmpty();
    }

    @Test
    void a_body_of_the_accepted_kind_written_differently_is_judged() {
        assertThat(judge(ADD_PET, Attempts.sentWithBody(HttpMethod.POST, "/pets",
                "Application/JSON; charset=UTF-8"))).hasSize(1);
    }

    @Test
    void a_body_of_a_kind_an_accepted_range_covers_is_judged() {
        assertThat(judge(ADD_OWNER, Attempts.sentWithBody(HttpMethod.POST, "/owners",
                "application/xml"))).hasSize(1);
    }

    @Test
    void a_request_without_a_body_is_judged() {
        assertThat(judge(ADD_PET, Attempts.sentWithoutBody(HttpMethod.POST, "/pets")))
                .hasSize(1);
    }

    @Test
    void a_body_with_an_empty_media_type_is_judged() {
        HttpRequestRecord leftEmpty = new HttpRequestRecord(HttpMethod.POST,
                Attempts.BASE + "/pets", List.of(Header.of("Content-Type", " ")),
                Optional.of(Payload.text("{}", "application/json")));

        assertThat(judge(ADD_PET, leftEmpty)).hasSize(1);
    }

    @Test
    void a_body_to_an_operation_that_takes_none_is_judged() {
        assertThat(oracle.judge(Attempts.replied(Attempts.testCase(LIST_PETS.id()),
                Attempts.sentWithBody(HttpMethod.GET, "/pets", "text/plain"), 400,
                List.of(), Optional.empty()), API)).hasSize(1);
    }

    @Test
    void the_oracle_describes_itself() {
        assertThat(oracle.name()).isEqualTo("undeclared-status-code");
        assertThat(oracle.kind()).isEqualTo(RestestFault.UNDECLARED_STATUS_CODE);
        assertThat(oracle.what()).isEqualTo("the status code");
        assertThat(oracle.description()).contains("status code").contains("500");
    }
}
