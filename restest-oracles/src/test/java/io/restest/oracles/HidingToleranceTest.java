package io.restest.oracles;

import static org.assertj.core.api.Assertions.assertThat;

import com.networknt.schema.Error;
import com.networknt.schema.InputFormat;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import com.networknt.schema.path.NodePath;
import com.networknt.schema.path.PathType;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class HidingToleranceTest {

    private static final SchemaRegistry CHECKERS =
            SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);

    @ParameterizedTest(name = "{0} on {1}")
    @CsvSource(delimiter = '|', value = {
        "{\"additionalProperties\": {\"type\": \"integer\"}}|{\"REDACTED-AUTH.api_key\": \"seven\"}"
    })
    void what_the_marker_can_break_is_excused(String shape, String body) {
        assertThat(HidingTolerance.of(body).excuses(objection(shape, body))).isTrue();
    }

    @ParameterizedTest(name = "{0} on {1}")
    @CsvSource(delimiter = '|', value = {
        "{\"properties\": {\"v\": {\"maxItems\": 1}}}|{\"v\": [\"REDACTED-AUTH\", \"x\"]}",
        "{\"properties\": {\"v\": {\"maxProperties\": 1}}}|{\"v\": {\"a\": \"REDACTED-AUTH\", \"b\": 1}}",
        "{\"properties\": {\"else\": {\"type\": \"integer\"}}}|{\"else\": \"x\", \"k\": \"REDACTED-AUTH\"}",
        "{\"patternProperties\": {\"oneOf\": {\"type\": \"integer\"}}}|{\"oneOf\": \"x\", \"k\": \"REDACTED-AUTH\"}",
        "{\"properties\": {\"dependencies\": {\"properties\": {\"if\": {\"type\": \"integer\"}}}}}"
                + "|{\"dependencies\": {\"if\": \"x\"}, \"k\": \"REDACTED-AUTH\"}"
    })
    void what_the_marker_cannot_change_is_not_excused(String shape, String body) {
        assertThat(HidingTolerance.of(body).excuses(objection(shape, body))).isFalse();
    }

    @Test
    void a_missing_member_is_excused_only_when_a_name_holds_the_key() {
        String required = "{\"type\": \"object\", \"required\": [\"name\"]}";
        String inAName = "{\"REDACTED-AUTH.api_key\": \"x\"}";
        String inAValue = "{\"other\": \"REDACTED-AUTH.api_key\"}";

        assertThat(HidingTolerance.of(inAName).excuses(objection(required, inAName))).isTrue();
        assertThat(HidingTolerance.of(inAValue).excuses(objection(required, inAValue))).isFalse();
    }

    @Test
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

    @Test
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
