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

import com.networknt.schema.Error;
import com.networknt.schema.InputFormat;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import com.networknt.schema.path.NodePath;
import com.networknt.schema.path.PathType;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class HidingToleranceTest {

    private static final SchemaRegistry CHECKERS =
            SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);

    private static final String SHORT = "{\"properties\": {\"short\": {\"maxLength\": 4}}}";

    @Test
    @DisplayName("in a body with no key hidden in it, nothing is let pass, not even what would be with one")
    void nothing_is_excused_without_a_hidden_key() {
        String hiding = "{\"short\": \"REDACTED-AUTH.api_key\"}";
        Error tooLong = objection(SHORT, hiding);

        assertThat(HidingTolerance.of(hiding).keyWasHidden()).isTrue();
        assertThat(HidingTolerance.of(hiding).excuses(tooLong)).isTrue();
        HidingTolerance none = HidingTolerance.of("{\"short\": \"abcdef\"}");
        assertThat(none.keyWasHidden()).isFalse();
        assertThat(none.excuses(tooLong)).isFalse();
        assertThat(none.excuses(objection(SHORT, "{\"short\": \"abcdef\"}"))).isFalse();
        assertThat(none.excuses(Error.builder().keyword("maxLength").message("m").build()))
                .describedAs("not even an objection without a path")
                .isFalse();
    }

    @ParameterizedTest(name = "{0} on {1}")
    @DisplayName("what the text written in a key's place can break is let pass")
    @CsvSource(delimiter = '|', value = {
        "{\"properties\": {\"v\": {\"maxLength\": 4}}}|{\"v\": \"REDACTED-AUTH.api_key\"}",
        "{\"properties\": {\"v\": {\"pattern\": \"^[a-z]+$\"}}}|{\"v\": \"abREDACTED-AUTH\"}",
        "{\"properties\": {\"v\": {\"enum\": [\"red\", \"blue\"]}}}|{\"v\": \"REDACTED-AUTH\"}",
        "{\"properties\": {\"v\": {\"const\": \"x\"}}}|{\"v\": \"REDACTED-AUTH\"}"
    })
    void what_the_marker_can_break_is_excused(String shape, String body) {
        assertThat(HidingTolerance.of(body).excuses(objection(shape, body))).isTrue();
    }

    @ParameterizedTest(name = "{0} on {1}")
    @DisplayName("what the text written in a key's place cannot change stands, even on that text")
    @CsvSource(delimiter = '|', value = {
        "{\"properties\": {\"v\": {\"type\": \"integer\"}}}|{\"v\": \"REDACTED-AUTH\"}",
        "{\"properties\": {\"v\": {\"maxItems\": 1}}}|{\"v\": [\"REDACTED-AUTH\", \"x\"]}",
        "{\"properties\": {\"v\": {\"maxProperties\": 1}}}|{\"v\": {\"a\": \"REDACTED-AUTH\", \"b\": 1}}",
        "{\"properties\": {\"v\": {\"maxLength\": 4}}}|{\"v\": \"abcdef\", \"w\": \"REDACTED-AUTH\"}"
    })
    void what_the_marker_cannot_change_stands(String shape, String body) {
        assertThat(HidingTolerance.of(body).excuses(objection(shape, body))).isFalse();
    }

    @Test
    @DisplayName("a missing member is let pass when a name holds the hidden key, and not when only a value does")
    void a_missing_member_depends_on_the_names() {
        String required = "{\"type\": \"object\", \"required\": [\"name\"]}";
        String inAName = "{\"REDACTED-AUTH.api_key\": \"x\"}";
        String inAValue = "{\"other\": \"REDACTED-AUTH.api_key\"}";

        assertThat(HidingTolerance.of(inAName).excuses(objection(required, inAName))).isTrue();
        assertThat(HidingTolerance.of(inAValue).excuses(objection(required, inAValue))).isFalse();
    }

    @Test
    @DisplayName("any objection under a member whose name holds the hidden key is let pass")
    void an_objection_under_a_hidden_name_is_excused() {
        String body = "{\"REDACTED-AUTH.api_key\": \"seven\"}";

        assertThat(HidingTolerance.of(body).excuses(objection(
                "{\"additionalProperties\": {\"type\": \"integer\"}}", body))).isTrue();
    }

    @Test
    @DisplayName("what a choice between shapes or a condition objects to is let pass")
    void an_objection_through_a_choice_is_excused() {
        String body = "{\"key\": \"REDACTED-AUTH.x\", \"kind\": 7}";
        List<Error> throughOneOf = CHECKERS.getSchema("{\"oneOf\": ["
                + "{\"properties\": {\"key\": {\"maxLength\": 4}}},"
                + "{\"required\": [\"id\"]}]}").validate(body, InputFormat.JSON);
        List<Error> throughThen = CHECKERS.getSchema("{\"if\": {\"required\": [\"key\"]},"
                + "\"then\": {\"properties\": {\"kind\": {\"type\": \"string\"}}}}")
                .validate(body, InputFormat.JSON);

        assertThat(throughOneOf).isNotEmpty()
                .allSatisfy(error -> assertThat(HidingTolerance.of(body).excuses(error)).isTrue());
        assertThat(throughThen).singleElement()
                .satisfies(error -> assertThat(HidingTolerance.of(body).excuses(error)).isTrue());
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a member named after a word of a choice is only a member")
    @CsvSource(delimiter = '|', value = {
        "{\"properties\": {\"else\": {\"type\": \"integer\"}}}|{\"else\": \"x\", \"k\": \"REDACTED-AUTH\"}",
        "{\"patternProperties\": {\"oneOf\": {\"type\": \"integer\"}}}|{\"oneOf\": \"x\", \"k\": \"REDACTED-AUTH\"}",
        "{\"properties\": {\"dependencies\": {\"properties\": {\"if\": {\"type\": \"integer\"}}}}}|{\"dependencies\": {\"if\": \"x\"}, \"k\": \"REDACTED-AUTH\"}"
    })
    void a_member_named_like_a_choice_is_not_one(String shape, String body) {
        assertThat(HidingTolerance.of(body).excuses(objection(shape, body))).isFalse();
    }

    @Test
    @DisplayName("an objection the checker gave no way to is let pass")
    void an_objection_without_a_path_is_excused() {
        HidingTolerance hiding = HidingTolerance.of("{\"k\": \"REDACTED-AUTH\"}");

        assertThat(hiding.excuses(Error.builder().keyword("type").message("m").build())).isTrue();
        assertThat(hiding.excuses(Error.builder().keyword("type").message("m")
                .instanceLocation(new NodePath(PathType.JSON_POINTER)).build())).isTrue();
        assertThat(hiding.excuses(Error.builder().keyword("type").message("m")
                .evaluationPath(new NodePath(PathType.JSON_POINTER).append("type")).build()))
                .isTrue();
    }

    @Test
    @DisplayName("an objection about names, on a value too deep to read again, is let pass")
    void a_value_too_deep_to_read_again_is_excused() {
        String body = "{\"k\": " + "[".repeat(150) + "\"REDACTED-AUTH\"" + "]".repeat(150) + "}";

        assertThat(HidingTolerance.of(body).excuses(objection(
                "{\"required\": [\"name\"]}", body))).isTrue();
    }

    private static Error objection(String shape, String body) {
        List<Error> errors = CHECKERS.getSchema(shape).validate(body, InputFormat.JSON);
        assertThat(errors).describedAs("%s on %s", shape, body).hasSize(1);
        return errors.getFirst();
    }
}
