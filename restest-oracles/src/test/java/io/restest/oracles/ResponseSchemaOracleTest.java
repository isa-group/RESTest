/*
 * Copyright 2026 ISA Research Group, Universidad de Sevilla.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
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

    @Nested
    @DisplayName("a reply that does not match what the document promised")
    class Mismatches {

        @Test
        @DisplayName("a field of the wrong kind names the field and what was expected")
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
        @DisplayName("a value that breaks one rule twice, by two ways the document says it, is "
                + "described once")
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
        @DisplayName("a field the document says must be there, and is not, is reported")
        void a_missing_required_field_is_reported() {
            List<Finding> found = oracle.judge(Attempts.answered(ONE_PET, "/pets/7", 200, JSON,
                    "{\"id\": 7}"), pets);

            assertThat(found).hasSize(1);
            assertThat(found.get(0).details()).anySatisfy(detail ->
                    assertThat(detail).contains("name"));
        }

        @Test
        @DisplayName("a field the document did not allow at all is reported")
        void an_undeclared_field_is_reported() {
            List<Finding> found = oracle.judge(Attempts.answered(ONE_PET, "/pets/7", 200, JSON,
                    "{\"id\": 7, \"name\": \"Rex\", \"colour\": \"brown\"}"), pets);

            assertThat(found).hasSize(1);
            assertThat(found.get(0).details()).anySatisfy(detail ->
                    assertThat(detail).contains("colour"));
        }

        @Test
        @DisplayName("a list whose entries are wrong names the entry, not just the list")
        void a_bad_entry_in_a_list_is_located() {
            List<Finding> found = oracle.judge(Attempts.answered(LIST_PETS, "/pets", 200, JSON,
                    "[{\"id\": 1, \"name\": \"Rex\"}, {\"id\": 2}]"), pets);

            assertThat(found).hasSize(1);
            assertThat(found.get(0).details()).anySatisfy(detail ->
                    assertThat(detail).contains("/1"));
        }

        @Test
        @DisplayName("a body that is not JSON at all, where JSON was promised, is reported")
        void a_body_that_is_not_json_is_reported() {
            List<Finding> found = oracle.judge(Attempts.answered(ONE_PET, "/pets/7", 200, JSON,
                    "<html><body>Sorry</body></html>"), pets);

            assertThat(found).hasSize(1);
            assertThat(found.get(0).summary()).contains("not JSON");
        }

        @Test
        @DisplayName("a body that is JSON and then carries on being something else is reported")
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
        @DisplayName("the fault carries the request that caused it, so a report can repeat it")
        void the_finding_carries_its_own_evidence() {
            Finding finding = oracle.judge(Attempts.answered(ONE_PET, "/pets/7", 200, JSON,
                    "{\"id\": \"seven\"}"), pets).get(0);

            assertThat(finding.interaction().request().url()).isEqualTo(Attempts.BASE + "/pets/7");
            assertThat(finding.summary()).contains("200").contains(JSON);
        }
    }

    @Nested
    @DisplayName("a reply the document is happy with")
    class Matches {

        @Test
        @DisplayName("a reply the document writes once and points at is still checked")
        void a_reply_declared_by_reference_is_followed() {
            assertThat(oracle.judge(Attempts.answered(OperationId.of("GET /byreference"),
                    "/byreference", 200, JSON, "{\"id\": 7, \"name\": \"Rex\"}"), pets))
                    .isEmpty();
            assertThat(oracle.judge(Attempts.answered(OperationId.of("GET /byreference"),
                    "/byreference", 200, JSON, "{\"id\": \"seven\"}"), pets)).hasSize(1);
        }

        @Test
        @DisplayName("a name holding a per-cent sign that is not an escape is followed as written")
        void a_name_with_a_stray_per_cent_sign_is_followed() {
            // Two spellings of a trail of names cannot be told apart by looking. Following this one
            // as the document wrote it is the only reading that leads anywhere, and pasting it into
            // a web address unexamined is what used to throw and lose the operation without a word.
            assertThat(oracle.judge(Attempts.answered(OperationId.of("GET /strayescape"),
                    "/strayescape", 200, JSON, "{\"id\": \"seven\"}"), pets)).hasSize(1);
        }

        @Test
        @DisplayName("a pointer written the way a web address requires is followed too")
        void a_pointer_written_for_a_web_address_is_followed() {
            assertThat(oracle.judge(Attempts.answered(OperationId.of("GET /encodedref"),
                    "/encodedref", 200, JSON, "{\"id\": \"seven\"}"), pets)).hasSize(1);
        }

        @Test
        @DisplayName("a media type holding a plus sign is looked for under its own name")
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
        @DisplayName("a reference to a reference is followed too")
        void a_chain_of_references_is_followed() {
            assertThat(oracle.judge(Attempts.answered(OperationId.of("GET /bychain"), "/bychain",
                    200, JSON, "{\"id\": \"seven\"}"), pets)).hasSize(1);
        }

        @Test
        @DisplayName("something stated in a declared format is not held to that format's rules")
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
        @DisplayName("a reply of exactly the promised shape passes")
        void a_matching_reply_passes() {
            assertThat(oracle.judge(Attempts.answered(ONE_PET, "/pets/7", 200, JSON,
                    "{\"id\": 7, \"name\": \"Rex\", \"tag\": \"dog\"}"), pets)).isEmpty();
        }

        @Test
        @DisplayName("a field the document says may be absent-valued may be absent-valued")
        void a_nullable_field_may_be_null() {
            assertThat(oracle.judge(Attempts.answered(ONE_PET, "/pets/7", 200, JSON,
                    "{\"id\": 7, \"name\": null}"), pets)).isEmpty();
        }

        @Test
        @DisplayName("a shape written as a choice of two is judged as a choice of two")
        void a_choice_of_shapes_is_honoured() {
            assertThat(oracle.judge(Attempts.answered(KINDS, "/kinds", 200, JSON, "\"dog\""), pets))
                    .isEmpty();
            assertThat(oracle.judge(Attempts.answered(KINDS, "/kinds", 200, JSON, "4"), pets))
                    .isEmpty();
            assertThat(oracle.judge(Attempts.answered(KINDS, "/kinds", 200, JSON, "true"), pets))
                    .hasSize(1);
        }

        @Test
        @DisplayName("the shape declared for anything else is used when nothing more exact applies")
        void the_catch_all_reply_is_used() {
            assertThat(oracle.judge(Attempts.answered(ONE_PET, "/pets/7", 404, JSON,
                    "{\"message\": \"no such pet\"}"), pets)).isEmpty();
            assertThat(oracle.judge(Attempts.answered(ONE_PET, "/pets/7", 404, JSON, "{}"), pets))
                    .hasSize(1);
        }

        @Test
        @DisplayName("a document written in the newer OpenAPI is read by its own rules")
        void a_3_1_document_is_read_as_3_1() {
            ApiModel kinds = Specifications.kinds31();

            assertThat(oracle.judge(Attempts.answered(KINDS, "/kinds", 200, JSON, "null"), kinds))
                    .isEmpty();
            assertThat(oracle.judge(Attempts.answered(KINDS, "/kinds", 200, JSON, "3"), kinds))
                    .hasSize(1);
        }
    }

    @Nested
    @DisplayName("what cannot be judged is never reported, and says why when it was the rule's to judge")
    class Silence {

        /** That the reply is not reported, and that the rule says it could not judge it, and why. */
        private void notJudged(Interaction attempt, ApiModel api, WhyNotJudged why) {
            assertThat(oracle.judgement(attempt, api)).isEqualTo(Judgement.couldNot(why));
        }

        /** That the reply is not reported, and was not this rule's to judge at all. */
        private void nothingToJudge(Interaction attempt, ApiModel api) {
            assertThat(oracle.judgement(attempt, api)).isEqualTo(Judgement.NOTHING);
        }

        /** Why the rule could not judge the reply, when it could not. */
        private Optional<WhyNotJudged> why(Interaction attempt, ApiModel api) {
            return oracle.judgement(attempt, api).notJudged();
        }

        @Test
        @DisplayName("a request that got no answer says nothing about any shape")
        void a_request_with_no_answer_is_left_alone() {
            nothingToJudge(Attempts.neverAnswered(ONE_PET, "/pets/7"), pets);
        }

        @Test
        @DisplayName("a reply that is not JSON is not held to a JSON shape, and says so")
        void a_reply_of_another_kind_is_left_alone() {
            notJudged(Attempts.answered(RAW, "/raw", 200, "text/plain", "hello"), pets,
                    WhyNotJudged.NOT_JSON);
            notJudged(Attempts.answered(OperationId.of("GET /onlyxml"), "/onlyxml", 200,
                    "application/xml", "<pet/>"), pets, WhyNotJudged.NOT_JSON);
        }

        @Test
        @DisplayName("a reply that is not JSON and was cut short says it is not JSON")
        void a_reply_of_another_kind_cut_short_says_it_is_not_json() {
            notJudged(Attempts.answeredWithPartOfTheBody(RAW, "/raw", 200, "text/plain", "hel",
                    4096), pets, WhyNotJudged.NOT_JSON);
        }

        @Test
        @DisplayName("a reply that says nothing about its own kind is left alone")
        void a_reply_without_a_content_type_is_left_alone() {
            // Another rule's to report: the document declares what types come with a 200. The body
            // breaks the shape, so this rule would report it if it read it as JSON.
            String offShape = "{\"id\": \"seven\", \"name\": \"Rex\"}";
            assertThat(oracle.judge(Attempts.answered(ONE_PET, "/pets/7", 200, JSON, offShape),
                    pets)).describedAs("the same body, said to be JSON").isNotEmpty();

            nothingToJudge(Attempts.answeredWithoutContentType(ONE_PET, "/pets/7", 200, offShape),
                    pets);
        }

        @Test
        @DisplayName("a status the document says nothing about is left alone")
        void an_undeclared_status_is_left_alone() {
            // Another rule's to report.
            nothingToJudge(Attempts.answered(LIST_PETS, "/pets", 418, JSON, "{}"), pets);
        }

        @Test
        @DisplayName("a reply whose shape the document leaves out is left alone, and says so")
        void a_declared_reply_with_no_shape_is_left_alone() {
            notJudged(Attempts.answered(UNSAID, "/unsaid", 200, JSON,
                    "anything at all, and not even JSON"), pets, WhyNotJudged.NO_SHAPE_DECLARED);
        }

        @Test
        @DisplayName("a reply kept only in part is not judged on the part that was kept")
        void a_truncated_reply_is_left_alone() {
            notJudged(Attempts.answeredWithPartOfTheBody(ONE_PET, "/pets/7", 200, JSON,
                    "{\"id\": 7, \"na", 4096), pets, WhyNotJudged.CUT_SHORT);
        }

        @Test
        @DisplayName("in a reply with a key hidden in it, only what the hiding could have changed is let pass")
        void a_reply_with_a_key_hidden_in_it_is_judged_on_the_rest() {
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
        @DisplayName("in a reply with a key hidden in it, what a choice or a condition objects to is let pass")
        void what_a_choice_objects_to_is_let_pass() {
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
        @DisplayName("a reply insisting on some other character set is not read wrongly and blamed")
        void a_reply_in_another_character_set_is_left_alone() {
            notJudged(Attempts.answered(ONE_PET, "/pets/7", 200,
                    "application/json; charset=iso-8859-1", "{\"id\": \"seven\"}"), pets,
                    WhyNotJudged.NOT_UTF8);
        }

        @Test
        @DisplayName("an API whose document was not kept has nothing to be judged against")
        void an_api_without_its_document_is_left_alone() {
            notJudged(Attempts.answered(ONE_PET, "/pets/7", 200, JSON, "{\"id\": \"seven\"}"),
                    Specifications.petsWithoutItsDocument(), WhyNotJudged.SHAPE_UNUSABLE);
        }

        @Test
        @DisplayName("a reply the document declares without saying what comes back is left alone, "
                + "and says so")
        void a_declared_reply_with_no_content_at_all_is_left_alone() {
            notJudged(Attempts.answered(OperationId.of("GET /noreply"), "/noreply", 200, JSON,
                    "{\"anything\": true}"), pets, WhyNotJudged.NO_SHAPE_DECLARED);
        }

        @Test
        @DisplayName("a JSON reply where the document only ever promised XML is left alone")
        void a_media_type_the_document_never_declared_is_left_alone() {
            // Another rule's to report: the document declares the types that come with a 200.
            nothingToJudge(Attempts.answered(OperationId.of("GET /onlyxml"), "/onlyxml", 200, JSON,
                    "{\"anything\": true}"), pets);
        }

        @Test
        @DisplayName("a shape the document names and never defines is left alone, not guessed at")
        void a_shape_the_document_never_defines_is_left_alone() {
            notJudged(Attempts.answered(OperationId.of("GET /dangling"), "/dangling", 200, JSON,
                    "{\"anything\": true}"), pets, WhyNotJudged.SHAPE_UNUSABLE);
        }

        @Test
        @DisplayName("a media type carrying something other than a character set is still judged")
        void a_media_type_with_another_parameter_is_still_judged() {
            nothingToJudge(Attempts.answered(ONE_PET, "/pets/7", 200,
                    "application/json; boundary=x", "{\"id\": 7, \"name\": \"Rex\"}"), pets);
        }

        @Test
        @DisplayName("replies pointing round at each other for ever are given up on, not followed")
        void a_cycle_of_pointers_is_given_up_on() {
            notJudged(Attempts.answered(OperationId.of("GET /cycle"), "/cycle", 200, JSON,
                    "{\"id\": \"seven\"}"), pets, WhyNotJudged.SHAPE_UNUSABLE);
        }

        @Test
        @DisplayName("a pointer at something the document never declares is left alone")
        void a_pointer_at_nothing_is_left_alone() {
            notJudged(Attempts.answered(OperationId.of("GET /nowhere"), "/nowhere", 200, JSON,
                    "{\"id\": \"seven\"}"), pets, WhyNotJudged.SHAPE_UNUSABLE);
        }

        @Test
        @DisplayName("a reply pointing into another document is left alone, not guessed at")
        void a_reference_to_another_document_is_left_alone() {
            notJudged(Attempts.answered(OperationId.of("GET /elsewhere"), "/elsewhere", 200, JSON,
                    "{\"id\": \"seven\"}"), pets, WhyNotJudged.SHAPE_UNUSABLE);
        }

        @Test
        @DisplayName("a reply with no body is left alone, because HTTP has replies with no body")
        void a_reply_with_no_body_is_left_alone() {
            nothingToJudge(Attempts.answeredWithoutBody(ONE_PET, "/pets/7", 200, JSON), pets);
        }

        @Test
        @DisplayName("an operation the model does not know about is left alone")
        void an_unknown_operation_is_left_alone() {
            nothingToJudge(Attempts.answered(OperationId.of("GET /unknown"), "/unknown", 200, JSON,
                    "{\"id\": \"seven\"}"), pets);
        }

        @Test
        @DisplayName("a reply that is not JSON, of a type the document gives no shape for, says the "
                + "document gives no shape rather than that it is not JSON")
        void a_reply_of_another_kind_with_no_shape_says_there_is_no_shape() {
            notJudged(Attempts.answered(OperationId.of("GET /unsaidtext"), "/unsaidtext", 200,
                    "text/plain", "hello"), pets, WhyNotJudged.NO_SHAPE_DECLARED);
        }

        @Test
        @DisplayName("a reply that is not JSON, against a document that was not kept, says the shape "
                + "cannot be used rather than that it is not JSON")
        void a_reply_of_another_kind_without_the_document_says_the_shape_is_unusable() {
            notJudged(Attempts.answered(RAW, "/raw", 200, "text/plain", "hello"),
                    Specifications.petsWithoutItsDocument(), WhyNotJudged.SHAPE_UNUSABLE);
        }

        @Test
        @DisplayName("a shape the checker cannot finish with is left alone, and says so")
        void a_shape_the_checker_cannot_use_is_left_alone() {
            notJudged(Attempts.answered(OperationId.of("GET /badpattern"), "/badpattern", 200, JSON,
                    "\"anything\""), pets, WhyNotJudged.SHAPE_UNUSABLE);
        }
    }

    @Test
    @DisplayName("the rule says which kind of fault it reports and what it looks at")
    void the_rule_says_what_it_looks_at() {
        assertThat(oracle.kind()).isEqualTo(WfcFault.SCHEMA_INVALID_RESPONSE);
        assertThat(oracle.what()).isEqualTo("the shape");
    }

    @Test
    @DisplayName("a second API is judged by its own document, not by the one seen before it")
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
    @DisplayName("a media type naming a parameter with no value at all is still judged")
    void a_parameter_without_a_value_is_ignored() {
        assertThat(oracle.judge(Attempts.answered(ONE_PET, "/pets/7", 200,
                "application/json; odd", "{\"id\": \"seven\"}"), pets)).hasSize(1);
        assertThat(oracle.judge(Attempts.answered(ONE_PET, "/pets/7", 200,
                "application/json; CHARSET=UTF-8", "{\"id\": \"seven\"}"), pets)).hasSize(1);
    }

    @Test
    @DisplayName("a complaint about a body is quoted as its first line, whatever it looks like")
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
    @DisplayName("the rule says what it is called and what it checks")
    void the_rule_describes_itself() {
        assertThat(oracle.name()).isEqualTo("response-schema");
        assertThat(oracle.description()).contains("specification");
    }

    @Test
    @DisplayName("a charset of utf-8, however written, is read as usual")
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
    @DisplayName("a document that writes a charset into the type it declares is still matched")
    void a_declared_media_type_carrying_a_charset_is_matched() {
        assertThat(oracle.judge(Attempts.answered(OperationId.of("GET /charsetkey"), "/charsetkey",
                200, JSON, "7"), pets)).isEmpty();
        assertThat(oracle.judge(Attempts.answered(OperationId.of("GET /charsetkey"), "/charsetkey",
                200, JSON, "\"seven\""), pets)).hasSize(1);
    }

    @Nested
    @DisplayName("a reply is judged as a reply, whatever the machine")
    class AsAReply {

        private final OperationId oneUser = OperationId.of("GET /users/me");

        @Test
        @DisplayName("a required property the document marks write-only may be missing from a reply, "
                + "in 3.0 and in 3.1")
        void a_required_write_only_property_is_not_expected_back() {
            for (String version : List.of("3.0", "3.1")) {
                assertThat(oracle.judge(Attempts.answered(oneUser, "/users/me", 200, JSON,
                        "{\"id\": 1, \"name\": \"Ada\"}"), Specifications.users(version)))
                        .describedAs("OpenAPI %s", version)
                        .isEmpty();
            }
        }

        @Test
        @DisplayName("nor is one that comes back anyway a fault, while one that is simply missing is")
        void only_what_is_really_missing_is_reported() {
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
        @DisplayName("what is wrong is explained in English on a machine set to another language")
        void the_explanation_does_not_follow_the_machine_language() {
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
}
