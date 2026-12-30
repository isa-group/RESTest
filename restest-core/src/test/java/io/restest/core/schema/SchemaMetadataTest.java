package io.restest.core.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import io.restest.core.json.JsonValue;
import io.restest.core.schema.SchemaMetadata.Access;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class SchemaMetadataTest {

    @Test
    void none_is_read_write_and_states_no_other_fact() {
        SchemaMetadata none = SchemaMetadata.none();

        assertThat(none.description()).isEmpty();
        assertThat(none.nullable()).isFalse();
        assertThat(none.enumeration()).isEmpty();
        assertThat(none.defaultValue()).isEmpty();
        assertThat(none.deprecated()).isFalse();
        assertThat(none.access()).isEqualTo(Access.READ_WRITE);
        assertThat(none.isEnumerated()).isFalse();
    }

    @Test
    void with_access_write_only_replaces_read_only() {
        SchemaMetadata readOnly = SchemaMetadata.none().withAccess(Access.READ_ONLY);

        assertThat(readOnly.access()).isEqualTo(Access.READ_ONLY);
        assertThat(readOnly.withAccess(Access.WRITE_ONLY).access()).isEqualTo(Access.WRITE_ONLY);
    }

    @Test
    void each_with_method_keeps_the_values_set_before() {
        SchemaMetadata metadata = SchemaMetadata.none()
                .withDescription("the pet's status")
                .withNullable(true)
                .withEnumeration(List.of(JsonValue.of("sold")))
                .withDefault(JsonValue.of("sold"))
                .withExamples(List.of(JsonValue.of("pending")));

        assertThat(metadata.description()).contains("the pet's status");
        assertThat(metadata.nullable()).isTrue();
        assertThat(metadata.enumeration()).containsExactly(JsonValue.of("sold"));
        assertThat(metadata.defaultValue()).contains(JsonValue.of("sold"));
        assertThat(metadata.examples()).containsExactly(JsonValue.of("pending"));
    }

    @Test
    void examples_are_empty_until_with_examples_gives_some() {
        assertThat(SchemaMetadata.none().examples()).isEmpty();
        assertThat(SchemaMetadata.none().withExamples(List.of(JsonValue.of("Davis"))).examples())
                .containsExactly(JsonValue.of("Davis"));
    }

    @Test
    void the_examples_are_copied_and_unmodifiable() {
        List<JsonValue> values = new ArrayList<>(List.of(JsonValue.of("Davis")));

        SchemaMetadata metadata = SchemaMetadata.none().withExamples(values);
        values.add(JsonValue.of("Roe"));

        assertThat(metadata.examples()).hasSize(1);
        assertThatExceptionOfType(UnsupportedOperationException.class)
                .isThrownBy(() -> metadata.examples().add(JsonValue.of("Roe")));
    }

    @Test
    void the_enumeration_is_copied_and_unmodifiable() {
        List<JsonValue> values = new ArrayList<>(List.of(JsonValue.of("sold")));

        SchemaMetadata metadata = SchemaMetadata.none().withEnumeration(values);
        values.add(JsonValue.of("pending"));

        assertThat(metadata.enumeration()).hasSize(1);
        assertThatExceptionOfType(UnsupportedOperationException.class)
                .isThrownBy(() -> metadata.enumeration().add(JsonValue.of("pending")));
    }
}
