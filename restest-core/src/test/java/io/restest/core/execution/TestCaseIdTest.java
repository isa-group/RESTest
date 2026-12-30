package io.restest.core.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

class TestCaseIdTest {

    @Test
    void two_generated_identifiers_differ() {
        assertThat(TestCaseId.generate()).isNotEqualTo(TestCaseId.generate());
    }

    @Test
    void of_keeps_the_value_it_is_given() {
        assertThat(TestCaseId.of("tc-1").value()).isEqualTo("tc-1");
    }

    @Test
    void an_identifier_prints_as_its_value() {
        assertThat(TestCaseId.of("tc-1")).hasToString("tc-1");
    }

    @Test
    void a_blank_identifier_is_refused() {
        assertThatIllegalArgumentException().isThrownBy(() -> TestCaseId.of(" "));
    }
}
