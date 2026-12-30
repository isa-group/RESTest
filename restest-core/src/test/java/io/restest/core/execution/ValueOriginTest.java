package io.restest.core.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.List;
import org.junit.jupiter.api.Test;

class ValueOriginTest {

    private static final List<ValueOrigin> EVERY_KIND = List.of(
            ValueOrigin.DECLARED,
            new ValueOrigin.Generated("random"),
            new ValueOrigin.Derived(InteractionId.of("i-1"), "response body field 'id'"));

    @Test
    void a_switch_tells_every_kind_of_origin_apart_without_a_default() {
        assertThat(EVERY_KIND).map(ValueOriginTest::describe)
                .containsExactly("declared", "generated: random", "derived from i-1");
    }

    @Test
    void declared_without_a_statement_equals_the_declared_constant() {
        assertThat(new ValueOrigin.Declared(java.util.Optional.empty()))
                .isEqualTo(ValueOrigin.DECLARED);
    }

    @Test
    void declared_names_its_statement() {
        assertThat(ValueOrigin.declared(ValueOrigin.Declared.Statement.EXAMPLE).statement())
                .contains(ValueOrigin.Declared.Statement.EXAMPLE);
        assertThat(ValueOrigin.declared(ValueOrigin.Declared.Statement.EXAMPLE))
                .isNotEqualTo(ValueOrigin.declared(ValueOrigin.Declared.Statement.DEFAULT))
                .isNotEqualTo(ValueOrigin.DECLARED);
    }

    @Test
    void generated_with_a_blank_source_is_refused() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ValueOrigin.Generated(" "))
                .withMessageContaining("name what generated it");
    }

    @Test
    void derived_with_a_blank_description_is_refused_naming_the_interaction() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ValueOrigin.Derived(InteractionId.of("i-1"), " "))
                .withMessageContaining("i-1");
    }

    @Test
    void derived_names_the_interaction_it_was_read_from() {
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
