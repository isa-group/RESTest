package io.restest.oracles;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.execution.Interaction;
import io.restest.core.model.ApiModel;
import io.restest.core.model.OperationId;
import io.restest.core.oracle.Finding;
import io.restest.core.oracle.WfcFault;
import io.restest.core.oracle.WhyNotJudged;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ResponseSchemaOracleTest {

    private static final OperationId LIST_PETS = OperationId.of("GET /pets");
    private static final OperationId ONE_PET = OperationId.of("GET /pets/{petId}");
    private static final OperationId KINDS = OperationId.of("GET /kinds");
    private static final OperationId RAW = OperationId.of("GET /raw");
    private static final OperationId UNSAID = OperationId.of("GET /unsaid");
    private static final OperationId SETTINGS = OperationId.of("GET /settings");
    private static final String JSON = "application/json";

    private final ResponseSchemaOracle oracle = new ResponseSchemaOracle();
    private final ApiModel pets = Specifications.pets();

    @Test
    void a_field_of_the_wrong_type_is_reported() {
        List<Finding> found = oracle.judge(Attempts.answered(ONE_PET, "/pets/7", 200, JSON,
                "{\"id\": \"seven\", \"name\": \"Rex\"}"), pets);

        assertThat(found).hasSize(1);
        assertThat(found.get(0).category()).isEqualTo(WfcFault.SCHEMA_INVALID_RESPONSE);
        assertThat(found.get(0).operation()).isEqualTo(ONE_PET);
        assertThat(found.get(0).details()).anySatisfy(detail ->
                assertThat(detail).contains("/id").contains("integer"));
    }

    @Test
    void a_rule_broken_twice_at_one_place_is_described_once() {
        List<Finding> found = oracle.judge(Attempts.answered(SETTINGS, "/settings", 200, JSON,
                "{\"type\": null}"), Specifications.settings31());

        assertThat(found).hasSize(1);
        assertThat(found.get(0).details()).containsExactly(
                "/type: null found, string expected",
                "/type: does not have a value in the enumeration "
                        + "[\"ntfy\", \"gotify\", \"pushover\"]");
    }

    @Test
    void a_missing_required_field_is_reported() {
        List<Finding> found = oracle.judge(Attempts.answered(ONE_PET, "/pets/7", 200, JSON,
                "{\"id\": 7}"), pets);

        assertThat(found).hasSize(1);
        assertThat(found.get(0).details()).anySatisfy(detail ->
                assertThat(detail).contains("name"));
    }

    @Test
    void an_undeclared_field_is_reported() {
        List<Finding> found = oracle.judge(Attempts.answered(ONE_PET, "/pets/7", 200, JSON,
                "{\"id\": 7, \"name\": \"Rex\", \"colour\": \"brown\"}"), pets);

        assertThat(found).hasSize(1);
        assertThat(found.get(0).details()).anySatisfy(detail ->
                assertThat(detail).contains("colour"));
    }

    @Test
    void a_bad_entry_in_a_list_is_located() {
        List<Finding> found = oracle.judge(Attempts.answered(LIST_PETS, "/pets", 200, JSON,
                "[{\"id\": 1, \"name\": \"Rex\"}, {\"id\": 2}]"), pets);

        assertThat(found).hasSize(1);
        assertThat(found.get(0).details()).anySatisfy(detail ->
                assertThat(detail).contains("/1"));
    }

    @Test
    void a_body_that_is_not_json_is_reported() {
        List<Finding> found = oracle.judge(Attempts.answered(ONE_PET, "/pets/7", 200, JSON,
                "<html><body>Sorry</body></html>"), pets);

        assertThat(found).hasSize(1);
        assertThat(found.get(0).summary()).contains("not JSON");
    }

    @Test
    void a_body_with_anything_after_the_json_is_reported() {
        // Three real ways a reply goes wrong after it has started well: the handler wrote the
        // payload twice, an error page was appended, a warning was printed after the answer.
        // Each of them is a body no client can read, and each has to be said out loud - a
        // reader that stopped at the end of the first value would call all three correct.
        for (String body : List.of(
                "{\"id\": 7, \"name\": \"Rex\"}{\"id\": 8, \"name\": \"Bo\"}",
                "{\"id\": 7, \"name\": \"Rex\"}\n<html>Fatal error</html>",
                "{\"id\": 7, \"name\": \"Rex\"}\nWarning: connection reused")) {
            List<Finding> found = oracle.judge(
                    Attempts.answered(ONE_PET, "/pets/7", 200, JSON, body), pets);

            assertThat(found)
                    .describedAs("a reply that carries on after its JSON ends: %s", body)
                    .hasSize(1);
            assertThat(found.get(0).summary()).contains("not JSON");
        }
    }

    @Test
    void the_finding_carries_the_request_that_caused_it() {
        Finding finding = oracle.judge(Attempts.answered(ONE_PET, "/pets/7", 200, JSON,
                "{\"id\": \"seven\"}"), pets).get(0);

        assertThat(finding.interaction().request().url()).isEqualTo(Attempts.BASE + "/pets/7");
        assertThat(finding.summary()).contains("200").contains(JSON);
    }

    @Test
    void a_response_declared_by_reference_is_judged() {
        assertThat(oracle.judge(Attempts.answered(OperationId.of("GET /byreference"),
                "/byreference", 200, JSON, "{\"id\": 7, \"name\": \"Rex\"}"), pets))
                .isEmpty();
        assertThat(oracle.judge(Attempts.answered(OperationId.of("GET /byreference"),
                "/byreference", 200, JSON, "{\"id\": \"seven\"}"), pets)).hasSize(1);
    }

    @Test
    void a_name_with_a_stray_per_cent_sign_is_followed() {
        // Two spellings of a trail of names cannot be told apart by looking. Following this one
        // as the document wrote it is the only reading that leads anywhere, and pasting it into
        // a web address unexamined is what used to throw and lose the operation without a word.
        assertThat(oracle.judge(Attempts.answered(OperationId.of("GET /strayescape"),
                "/strayescape", 200, JSON, "{\"id\": \"seven\"}"), pets)).hasSize(1);
    }

    @Test
    void a_pointer_written_for_a_web_address_is_followed() {
        assertThat(oracle.judge(Attempts.answered(OperationId.of("GET /encodedref"),
                "/encodedref", 200, JSON, "{\"id\": \"seven\"}"), pets)).hasSize(1);
    }

    @Test
    void a_media_type_with_a_plus_sign_is_found() {
        // A plus sign is legal in a web address and is read back as a space, so a name written
        // with one and then escaped anywhere else in the same name goes looking for something
        // that was never filed. RFC 7807's media type is the everyday case.
        assertThat(oracle.judge(Attempts.answered(OperationId.of("GET /problem"), "/problem",
                200, "application/problem+json", "{\"title\": \"gone wrong\"}"), pets))
                .isEmpty();
        assertThat(oracle.judge(Attempts.answered(OperationId.of("GET /problem"), "/problem",
                200, "application/problem+json", "{}"), pets)).hasSize(1);
    }

    @Test
    void a_chain_of_references_is_followed() {
        assertThat(oracle.judge(Attempts.answered(OperationId.of("GET /bychain"), "/bychain",
                200, JSON, "{\"id\": \"seven\"}"), pets)).hasSize(1);
    }

    @Test
    void a_declared_format_is_not_asserted() {
        // A Java service returning a date with no time zone writes it exactly like this, and a
        // document generated from that service calls it a date-time. Both are ordinary; neither
        // is a fault, and a tool that says otherwise is one nobody leaves switched on.
        assertThat(oracle.judge(Attempts.answered(OperationId.of("GET /seen"), "/seen", 200,
                JSON, "{\"at\": \"2026-09-13T10:30:00\"}"), pets)).isEmpty();
        assertThat(oracle.judge(Attempts.answered(OperationId.of("GET /seen"), "/seen", 200,
                JSON, "{\"at\": \"not a date at all\"}"), pets)).isEmpty();
        assertThat(oracle.judge(Attempts.answered(OperationId.of("GET /seen"), "/seen", 200,
                JSON, "{\"at\": 7}"), pets)).hasSize(1);
    }

    @Test
    void a_matching_reply_passes() {
        assertThat(oracle.judge(Attempts.answered(ONE_PET, "/pets/7", 200, JSON,
                "{\"id\": 7, \"name\": \"Rex\", \"tag\": \"dog\"}"), pets)).isEmpty();
    }

    @Test
    void a_nullable_field_may_be_null() {
        assertThat(oracle.judge(Attempts.answered(ONE_PET, "/pets/7", 200, JSON,
                "{\"id\": 7, \"name\": null}"), pets)).isEmpty();
    }

    @Test
    void a_choice_of_shapes_is_honoured() {
        assertThat(oracle.judge(Attempts.answered(KINDS, "/kinds", 200, JSON, "\"dog\""), pets))
                .isEmpty();
        assertThat(oracle.judge(Attempts.answered(KINDS, "/kinds", 200, JSON, "4"), pets))
                .isEmpty();
        assertThat(oracle.judge(Attempts.answered(KINDS, "/kinds", 200, JSON, "true"), pets))
                .hasSize(1);
    }

    @Test
    void the_default_response_is_used_when_no_status_matches() {
        assertThat(oracle.judge(Attempts.answered(ONE_PET, "/pets/7", 404, JSON,
                "{\"message\": \"no such pet\"}"), pets)).isEmpty();
        assertThat(oracle.judge(Attempts.answered(ONE_PET, "/pets/7", 404, JSON, "{}"), pets))
                .hasSize(1);
    }

    @Test
    void a_3_1_document_is_read_as_3_1() {
        ApiModel kinds = Specifications.kinds31();

        assertThat(oracle.judge(Attempts.answered(KINDS, "/kinds", 200, JSON, "null"), kinds))
                .isEmpty();
        assertThat(oracle.judge(Attempts.answered(KINDS, "/kinds", 200, JSON, "3"), kinds))
                .hasSize(1);
    }

    private void notJudged(Interaction attempt, ApiModel api, WhyNotJudged why) {
        assertThat(oracle.judgement(attempt, api)).isEqualTo(Judgement.couldNot(why));
    }

    private void nothingToJudge(Interaction attempt, ApiModel api) {
        assertThat(oracle.judgement(attempt, api)).isEqualTo(Judgement.NOTHING);
    }

    private Optional<WhyNotJudged> why(Interaction attempt, ApiModel api) {
        return oracle.judgement(attempt, api).notJudged();
    }

    @Test
    void a_request_never_answered_has_nothing_to_judge() {
        nothingToJudge(Attempts.neverAnswered(ONE_PET, "/pets/7"), pets);
    }

    @Test
    void a_response_that_is_not_json_is_not_judged() {
        notJudged(Attempts.answered(RAW, "/raw", 200, "text/plain", "hello"), pets,
                WhyNotJudged.NOT_JSON);
        notJudged(Attempts.answered(OperationId.of("GET /onlyxml"), "/onlyxml", 200,
                "application/xml", "<pet/>"), pets, WhyNotJudged.NOT_JSON);
    }

    @Test
    void a_cut_short_response_that_is_not_json_says_not_json() {
        notJudged(Attempts.answeredWithPartOfTheBody(RAW, "/raw", 200, "text/plain", "hel",
                4096), pets, WhyNotJudged.NOT_JSON);
    }

    @Test
    void a_response_without_a_content_type_has_nothing_to_judge() {
        // Another rule's to report: the document declares what types come with a 200. The body
        // breaks the shape, so this rule would report it if it read it as JSON.
        String offShape = "{\"id\": \"seven\", \"name\": \"Rex\"}";
        assertThat(oracle.judge(Attempts.answered(ONE_PET, "/pets/7", 200, JSON, offShape),
                pets)).describedAs("the same body, said to be JSON").isNotEmpty();

        nothingToJudge(Attempts.answeredWithoutContentType(ONE_PET, "/pets/7", 200, offShape),
                pets);
    }

    @Test
    void an_undeclared_status_is_left_alone() {
        // Another rule's to report.
        nothingToJudge(Attempts.answered(LIST_PETS, "/pets", 418, JSON, "{}"), pets);
    }

    @Test
    void a_declared_reply_with_no_shape_is_left_alone() {
        notJudged(Attempts.answered(UNSAID, "/unsaid", 200, JSON,
                "anything at all, and not even JSON"), pets, WhyNotJudged.NO_SHAPE_DECLARED);
    }

    @Test
    void a_response_cut_short_is_not_judged() {
        notJudged(Attempts.answeredWithPartOfTheBody(ONE_PET, "/pets/7", 200, JSON,
                "{\"id\": 7, \"na", 4096), pets, WhyNotJudged.CUT_SHORT);
    }

    @Test
    void a_response_with_a_hidden_key_is_judged_on_what_the_key_cannot_change() {
        OperationId label = OperationId.of("GET /label");
        // What the text written in a key's place can change: a length, a pattern, a value
        // from a list, the name of a member, and a number it breaks into something that is
        // not JSON at all.
        for (String changed : List.of(
                "{\"name\": \"a\", \"short\": \"REDACTED-AUTH.api_key\"}",
                "{\"name\": \"a\", \"letters\": \"abREDACTED-AUTH\"}",
                "{\"name\": \"a\", \"colour\": \"REDACTED-AUTH\"}",
                "{\"name\": \"a\", \"REDACTED-AUTH.api_key\": \"x\"}",
                "{\"name\": \"a\", \"count\": 9REDACTED-AUTH.digits}")) {
            assertThat(oracle.judge(Attempts.answered(label, "/label", 200, JSON, changed),
                    pets)).describedAs(changed).isEmpty();
        }
        // Of those, the one the hiding made into something that is not JSON at all could not
        // be judged; the others were, on everything the hiding cannot have changed.
        assertThat(why(Attempts.answered(label, "/label", 200, JSON,
                "{\"name\": \"a\", \"count\": 9REDACTED-AUTH.digits}"), pets))
                .contains(WhyNotJudged.KEY_HIDDEN);
        assertThat(why(Attempts.answered(label, "/label", 200, JSON,
                "{\"name\": \"a\", \"short\": \"REDACTED-AUTH.api_key\"}"), pets))
                .isEmpty();
        // What it can never change: a kind of value, even of the replacement itself, a missing
        // member, anything wrong somewhere else in the same reply.
        for (String wrong : List.of(
                "{\"name\": \"a\", \"count\": \"REDACTED-AUTH\"}",
                "{\"name\": \"REDACTED-AUTH\", \"count\": \"seven\"}",
                "{\"name\": 7, \"short\": \"REDACTED-AUTH\"}",
                "{\"short\": \"https://api/pets?key=REDACTED-AUTH\"}",
                "{\"name\": \"a\", \"short\": \"REDACTED-AUTH\", \"colour\": \"blue\"}")) {
            assertThat(oracle.judge(Attempts.answered(label, "/label", 200, JSON, wrong),
                    pets)).describedAs(wrong).singleElement()
                    .satisfies(finding -> assertThat(finding.details()).hasSize(1));
        }
        assertThat(oracle.judge(Attempts.answered(label, "/label", 200, JSON,
                "{\"name\": \"a\", \"colour\": \"blue\"}"), pets))
                .describedAs("and a reply with no key in it is judged as ever")
                .hasSize(1);
    }

    @Test
    void what_a_choice_objects_to_in_a_response_with_a_hidden_key_is_excused() {
        ApiModel choices = Specifications.choices31();
        // Each of these is what an API sent with a key in it, a valid reply, once the key is
        // hidden: the replacement breaks the shape the reply really has - the cat's link, the
        // key's length, the key's letters, the token - or the name it is counted under, and
        // then the other shape, the other branch, or the rule for what is left over objects to
        // parts of the reply the replacement never touched.
        Map<String, String> validOnceTheKeyIsBack = Map.of(
                "/pet", "{\"kind\": \"cat\", \"name\": \"Tom\", "
                        + "\"self\": \"/pets/1?key=REDACTED-AUTH\"}",
                "/either", "{\"key\": \"REDACTED-AUTH.x\"}",
                "/plan", "{\"key\": \"REDACTED-AUTH\", \"plan\": \"paid\"}",
                "/me", "{\"name\": \"a\", \"token\": \"abREDACTED-AUTH\"}",
                "/usage", "{\"REDACTED-AUTH\": 42}");
        validOnceTheKeyIsBack.forEach((path, body) -> assertThat(oracle.judge(
                Attempts.answered(OperationId.of("GET " + path), path, 200, JSON, body),
                choices)).describedAs(path + " " + body).isEmpty());

        // Outside every choice, what the replacement cannot have changed still stands.
        assertThat(oracle.judge(Attempts.answered(OperationId.of("GET /me"), "/me", 200, JSON,
                "{\"name\": 7, \"token\": \"abREDACTED-AUTH\"}"), choices)).singleElement()
                .satisfies(finding -> assertThat(finding.details()).singleElement().asString()
                        .startsWith("/name"));
        assertThat(oracle.judge(Attempts.answered(OperationId.of("GET /usage"), "/usage", 200,
                JSON, "{\"REDACTED-AUTH\": 42, \"Other\": 5}"), choices)).singleElement()
                .satisfies(finding -> assertThat(finding.details()).singleElement().asString()
                        .startsWith("/Other"));
        // A member whose name is a word of a shape is still only a member, and one item more
        // than a tuple allows is still one too many.
        assertThat(oracle.judge(Attempts.answered(OperationId.of("GET /registry"), "/registry",
                200, JSON, "{\"self\": \"/x?k=REDACTED-AUTH\", \"dependencies\": {\"a\": 7}}"),
                choices)).singleElement()
                .satisfies(finding -> assertThat(finding.details()).singleElement().asString()
                        .startsWith("/dependencies/a"));
        assertThat(oracle.judge(Attempts.answered(OperationId.of("GET /tuple"), "/tuple", 200,
                JSON, "[\"REDACTED-AUTH\", 1, 2]"), choices)).singleElement()
                .satisfies(finding -> assertThat(finding.details()).singleElement().asString()
                        .contains("additional items"));
        // And with no key hidden in it, a reply is judged through every choice as ever.
        assertThat(oracle.judge(Attempts.answered(OperationId.of("GET /pet"), "/pet", 200, JSON,
                "{\"kind\": \"cat\", \"name\": \"Tom\", \"self\": \"/pets/1?key=ABC\"}"),
                choices)).hasSize(1);
    }

    @Test
    void a_response_not_in_utf8_is_not_judged() {
        notJudged(Attempts.answered(ONE_PET, "/pets/7", 200,
                "application/json; charset=iso-8859-1", "{\"id\": \"seven\"}"), pets,
                WhyNotJudged.NOT_UTF8);
    }

    @Test
    void an_api_without_its_document_is_left_alone() {
        notJudged(Attempts.answered(ONE_PET, "/pets/7", 200, JSON, "{\"id\": \"seven\"}"),
                Specifications.petsWithoutItsDocument(), WhyNotJudged.SHAPE_UNUSABLE);
    }

    @Test
    void a_declared_reply_with_no_content_at_all_is_left_alone() {
        notJudged(Attempts.answered(OperationId.of("GET /noreply"), "/noreply", 200, JSON,
                "{\"anything\": true}"), pets, WhyNotJudged.NO_SHAPE_DECLARED);
    }

    @Test
    void a_media_type_the_document_never_declared_is_left_alone() {
        // Another rule's to report: the document declares the types that come with a 200.
        nothingToJudge(Attempts.answered(OperationId.of("GET /onlyxml"), "/onlyxml", 200, JSON,
                "{\"anything\": true}"), pets);
    }

    @Test
    void a_shape_the_document_never_defines_is_left_alone() {
        notJudged(Attempts.answered(OperationId.of("GET /dangling"), "/dangling", 200, JSON,
                "{\"anything\": true}"), pets, WhyNotJudged.SHAPE_UNUSABLE);
    }

    @Test
    void a_media_type_with_another_parameter_is_still_judged() {
        nothingToJudge(Attempts.answered(ONE_PET, "/pets/7", 200,
                "application/json; boundary=x", "{\"id\": 7, \"name\": \"Rex\"}"), pets);
    }

    @Test
    void a_cycle_of_pointers_is_given_up_on() {
        notJudged(Attempts.answered(OperationId.of("GET /cycle"), "/cycle", 200, JSON,
                "{\"id\": \"seven\"}"), pets, WhyNotJudged.SHAPE_UNUSABLE);
    }

    @Test
    void a_pointer_at_nothing_is_left_alone() {
        notJudged(Attempts.answered(OperationId.of("GET /nowhere"), "/nowhere", 200, JSON,
                "{\"id\": \"seven\"}"), pets, WhyNotJudged.SHAPE_UNUSABLE);
    }

    @Test
    void a_reference_to_another_document_is_left_alone() {
        notJudged(Attempts.answered(OperationId.of("GET /elsewhere"), "/elsewhere", 200, JSON,
                "{\"id\": \"seven\"}"), pets, WhyNotJudged.SHAPE_UNUSABLE);
    }

    @Test
    void a_response_without_a_body_has_nothing_to_judge() {
        nothingToJudge(Attempts.answeredWithoutBody(ONE_PET, "/pets/7", 200, JSON), pets);
    }

    @Test
    void an_unknown_operation_is_left_alone() {
        nothingToJudge(Attempts.answered(OperationId.of("GET /unknown"), "/unknown", 200, JSON,
                "{\"id\": \"seven\"}"), pets);
    }

    @Test
    void a_reply_of_another_kind_with_no_shape_says_there_is_no_shape() {
        notJudged(Attempts.answered(OperationId.of("GET /unsaidtext"), "/unsaidtext", 200,
                "text/plain", "hello"), pets, WhyNotJudged.NO_SHAPE_DECLARED);
    }

    @Test
    void a_reply_of_another_kind_without_the_document_says_the_shape_is_unusable() {
        notJudged(Attempts.answered(RAW, "/raw", 200, "text/plain", "hello"),
                Specifications.petsWithoutItsDocument(), WhyNotJudged.SHAPE_UNUSABLE);
    }

    @Test
    void a_shape_the_checker_cannot_use_is_left_alone() {
        notJudged(Attempts.answered(OperationId.of("GET /badpattern"), "/badpattern", 200, JSON,
                "\"anything\""), pets, WhyNotJudged.SHAPE_UNUSABLE);
    }

    @Test
    void the_oracle_names_its_fault_and_what_it_judges() {
        assertThat(oracle.kind()).isEqualTo(WfcFault.SCHEMA_INVALID_RESPONSE);
        assertThat(oracle.what()).isEqualTo("the shape");
    }

    @Test
    void a_second_api_is_judged_by_its_own_document() {
        ApiModel newer = Specifications.kinds31();
        ApiModel older = Specifications.kinds30();

        // The same trail through two documents, pointing at two different shapes: text-or-nothing
        // in one, a whole number in the other. Anything remembering a shape by its trail alone
        // would answer the second question with the first document's answer.
        assertThat(oracle.judge(Attempts.answered(KINDS, "/kinds", 200, JSON, "null"), newer))
                .isEmpty();
        assertThat(oracle.judge(Attempts.answered(KINDS, "/kinds", 200, JSON, "null"), older))
                .hasSize(1);
        assertThat(oracle.judge(Attempts.answered(KINDS, "/kinds", 200, JSON, "3"), older))
                .isEmpty();
        assertThat(oracle.judge(Attempts.answered(KINDS, "/kinds", 200, JSON, "3"), newer))
                .hasSize(1);
    }

    @Test
    void a_parameter_without_a_value_is_ignored() {
        assertThat(oracle.judge(Attempts.answered(ONE_PET, "/pets/7", 200,
                "application/json; odd", "{\"id\": \"seven\"}"), pets)).hasSize(1);
        assertThat(oracle.judge(Attempts.answered(ONE_PET, "/pets/7", 200,
                "application/json; CHARSET=UTF-8", "{\"id\": \"seven\"}"), pets)).hasSize(1);
    }

    @Test
    void a_complaint_is_quoted_as_one_line() {
        assertThat(ResponseSchemaOracle.firstLineOf(
                new IllegalStateException("first line\nat [Source: REDACTED]")))
                .isEqualTo("first line");
        assertThat(ResponseSchemaOracle.firstLineOf(new IllegalStateException((String) null)))
                .isEqualTo("IllegalStateException");
        assertThat(ResponseSchemaOracle.firstLineOf(new IllegalStateException("  \n  ")))
                .isEqualTo("IllegalStateException");
    }

    @Test
    void the_oracle_describes_itself() {
        assertThat(oracle.name()).isEqualTo("response-schema");
        assertThat(oracle.description()).contains("specification");
    }

    @Test
    void an_explicit_utf8_charset_is_still_judged() {
        assertThat(oracle.judge(Attempts.answered(ONE_PET, "/pets/7", 200,
                "application/json; charset=UTF-8", "{\"id\": \"seven\"}"), pets)).hasSize(1);
        assertThat(oracle.judge(Attempts.answered(ONE_PET, "/pets/7", 200,
                "application/json; charset=\"utf-8\"", "{\"id\": \"seven\"}"), pets))
                .hasSize(1);
        assertThat(oracle.judge(Attempts.answered(ONE_PET, "/pets/7", 200,
                "application/json; charset=", "{\"id\": \"seven\"}"), pets)).hasSize(1);
    }

    @Test
    void a_declared_media_type_carrying_a_charset_is_matched() {
        assertThat(oracle.judge(Attempts.answered(OperationId.of("GET /charsetkey"), "/charsetkey",
                200, JSON, "7"), pets)).isEmpty();
        assertThat(oracle.judge(Attempts.answered(OperationId.of("GET /charsetkey"), "/charsetkey",
                200, JSON, "\"seven\""), pets)).hasSize(1);
    }

    private final OperationId oneUser = OperationId.of("GET /users/me");

    @Test
    void a_required_write_only_property_is_not_expected_back() {
        for (String version : List.of("3.0", "3.1")) {
            assertThat(oracle.judge(Attempts.answered(oneUser, "/users/me", 200, JSON,
                    "{\"id\": 1, \"name\": \"Ada\"}"), Specifications.users(version)))
                    .describedAs("OpenAPI %s", version)
                    .isEmpty();
        }
    }

    @Test
    void only_a_missing_property_that_is_not_write_only_is_reported() {
        ApiModel users = Specifications.users("3.0");

        assertThat(oracle.judge(Attempts.answered(oneUser, "/users/me", 200, JSON,
                "{\"id\": 1, \"name\": \"Ada\", \"password\": \"x\"}"), users)).isEmpty();
        List<Finding> found = oracle.judge(Attempts.answered(oneUser, "/users/me", 200, JSON,
                "{\"id\": 1}"), users);
        assertThat(found).hasSize(1);
        assertThat(found.get(0).details()).singleElement().asString().contains("name")
                .doesNotContain("password");
    }

    @Test
    void the_details_are_in_english_whatever_the_default_locale() {
        Locale before = Locale.getDefault();
        Locale.setDefault(Locale.of("es", "ES"));
        try {
            List<Finding> found = new ResponseSchemaOracle().judge(Attempts.answered(ONE_PET,
                    "/pets/7", 200, JSON, "{\"id\": \"seven\", \"name\": \"Rex\"}"),
                    Specifications.pets());

            assertThat(found).hasSize(1);
            assertThat(found.get(0).details()).anySatisfy(detail ->
                    assertThat(detail).contains("expected"));
        } finally {
            Locale.setDefault(before);
        }
    }
}
