package io.restest.core.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ValueOriginTest {

    private static final List<ValueOrigin> EVERY_KIND = List.of(
            ValueOrigin.DECLARED,
            new ValueOrigin.Generated("random"),
            new ValueOrigin.Derived(InteractionId.of("i-1"), "response body field 'id'"));

    @Test
    @DisplayName("every kind of origin can be told apart without a default case")
    void the_hierarchy_is_exhaustive() {
        assertThat(EVERY_KIND).map(ValueOriginTest::describe)
                .containsExactly("declared", "generated: random", "derived from i-1");
    }

    @Test
    @DisplayName("a declared origin that does not say which statement produced it is the shared one")
    void declared_without_a_statement_is_a_single_value() {
        assertThat(new ValueOrigin.Declared(java.util.Optional.empty()))
                .isEqualTo(ValueOrigin.DECLARED);
    }

    @Test
    @DisplayName("a declared origin names which of the document's statements produced the value")
    void declared_names_its_statement() {
        assertThat(ValueOrigin.declared(ValueOrigin.Declared.Statement.EXAMPLE).statement())
                .contains(ValueOrigin.Declared.Statement.EXAMPLE);
        assertThat(ValueOrigin.declared(ValueOrigin.Declared.Statement.EXAMPLE))
                .isNotEqualTo(ValueOrigin.declared(ValueOrigin.Declared.Statement.DEFAULT))
                .isNotEqualTo(ValueOrigin.DECLARED);
    }

    @Test
    @DisplayName("a generated value must name what generated it")
    void generated_requires_a_source() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ValueOrigin.Generated(" "))
                .withMessageContaining("name what generated it");
    }

    @Test
    @DisplayName("a derived value must say what was taken from the interaction it depends on")
    void derived_requires_a_description() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ValueOrigin.Derived(InteractionId.of("i-1"), " "))
                .withMessageContaining("i-1");
    }

    @Test
    @DisplayName("a derived value names the interaction it was read from")
    void derived_points_at_an_interaction_identifier() {
        InteractionId sourceInteraction = InteractionId.generate();

        ValueOrigin.Derived derived = new ValueOrigin.Derived(sourceInteraction, "the created id");

        assertThat(derived.from()).isEqualTo(sourceInteraction);
    }

    private static String describe(ValueOrigin origin) {
        return switch (origin) {
            case ValueOrigin.Declared ignored -> "declared";
            case ValueOrigin.Generated generated -> "generated: " + generated.source();
            case ValueOrigin.Derived derived -> "derived from " + derived.from();
        };
    }
}
