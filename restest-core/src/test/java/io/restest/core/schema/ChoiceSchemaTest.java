package io.restest.core.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ChoiceSchemaTest {

    @Test
    void a_choice_schema_without_alternatives_is_refused() {
        assertThatThrownBy(() -> ChoiceSchema.of(List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least one shape");
    }

    @Test
    void a_choice_schema_with_one_alternative_is_allowed() {
        assertThat(ChoiceSchema.of(List.of(StringSchema.of())).alternatives()).hasSize(1);
    }

    @Test
    void the_alternatives_are_copied_and_unmodifiable() {
        List<CanonicalSchema> given = new ArrayList<>(List.of(StringSchema.of()));
        ChoiceSchema choice = ChoiceSchema.of(given);

        given.add(NumberSchema.of(NumberKind.INTEGER));

        assertThat(choice.alternatives()).hasSize(1);
        assertThatThrownBy(() -> choice.alternatives().add(StringSchema.of()))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void a_choice_schema_keeps_the_description_in_its_metadata() {
        ChoiceSchema choice = new ChoiceSchema(
                SchemaMetadata.none().withDescription("either a number or a name"),
                List.of(StringSchema.of()));

        assertThat(choice.metadata().description()).contains("either a number or a name");
    }
}
