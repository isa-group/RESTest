package io.restest.core.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.restest.core.json.JsonValue;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CanonicalSchemaTest {

    private static final List<CanonicalSchema> EVERY_KIND = List.of(
            StringSchema.of(),
            NumberSchema.of(NumberKind.INTEGER),
            BooleanSchema.of(),
            NullSchema.of(),
            AnySchema.of(),
            NothingSchema.of(),
            ArraySchema.of(StringSchema.of()),
            ObjectSchema.of(Map.of("name", StringSchema.of()), Set.of("name")),
            SchemaReference.to("Pet"),
            UnsupportedSchema.of("a keyword this model does not read"));

    @Test
    void a_switch_over_canonical_schemas_needs_no_default_case() {
        assertThat(EVERY_KIND).map(CanonicalSchemaTest::describe).containsExactly(
                "string", "number", "boolean", "null", "any", "nothing", "array", "object",
                "reference", "unsupported");
    }

    @Test
    void every_kind_of_schema_built_by_of_has_metadata_none() {
        assertThat(EVERY_KIND).allSatisfy(
                schema -> assertThat(schema.metadata()).isEqualTo(SchemaMetadata.none()));
    }

    @Test
    void an_unsupported_schema_carries_its_reason() {
        UnsupportedSchema schema = UnsupportedSchema.of("$ref 'Pet' does not resolve");

        assertThat(schema.reason()).isEqualTo("$ref 'Pet' does not resolve");
    }

    @Test
    void an_unsupported_schema_with_a_blank_reason_is_refused() {
        assertThatIllegalArgumentException().isThrownBy(() -> UnsupportedSchema.of("  "));
    }

    @Test
    void any_nothing_and_unsupported_are_distinct_kinds_of_schema() {
        assertThat(describe(AnySchema.of())).isEqualTo("any");
        assertThat(describe(NothingSchema.of())).isEqualTo("nothing");
        assertThat(describe(UnsupportedSchema.of("a reason"))).isEqualTo("unsupported");
    }

    @Test
    void a_recursive_schema_is_built_with_a_schema_reference() {
        ObjectSchema node = new ObjectSchema(SchemaMetadata.none(),
                Map.of("children", ArraySchema.of(SchemaReference.to("Node"))),
                Set.of(), java.util.Optional.empty(), java.util.Optional.empty(),
                java.util.Optional.empty());

        ArraySchema children = (ArraySchema) node.property("children").orElseThrow();
        assertThat(children.items()).isEqualTo(SchemaReference.to("Node"));
    }

    @Test
    void a_schema_reference_keeps_its_name_and_refuses_a_blank_one() {
        assertThat(SchemaReference.to("Pet").name()).isEqualTo("Pet");
        assertThatIllegalArgumentException().isThrownBy(() -> SchemaReference.to(" "));
    }

    @Test
    void an_unsupported_schema_can_sit_inside_another_schema() {
        ObjectSchema pet = ObjectSchema.of(Map.of("tags",
                ArraySchema.of(UnsupportedSchema.of("an unread keyword, in an array"))));

        ArraySchema tags = (ArraySchema) pet.property("tags").orElseThrow();
        assertThat(tags.items()).isInstanceOf(UnsupportedSchema.class);
        assertThat(((UnsupportedSchema) tags.items()).reason()).contains("in an array");
    }

    @Test
    void a_nullable_string_schema_is_not_a_null_schema() {
        StringSchema nullableString = new StringSchema(
                SchemaMetadata.none().withNullable(true),
                java.util.Optional.empty(), java.util.Optional.empty(),
                java.util.Optional.empty(), java.util.Optional.empty());

        assertThat(nullableString.metadata().nullable()).isTrue();
        assertThat(NullSchema.of().metadata().nullable()).isFalse();
    }

    @Test
    void an_enumeration_in_metadata_applies_to_string_and_number_schemas() {
        SchemaMetadata enumerated = SchemaMetadata.none()
                .withEnumeration(List.of(JsonValue.of("sold"), JsonValue.of("pending")));

        CanonicalSchema asString = new StringSchema(enumerated, java.util.Optional.empty(),
                java.util.Optional.empty(), java.util.Optional.empty(), java.util.Optional.empty());
        CanonicalSchema asNumber = new NumberSchema(enumerated, NumberKind.INTEGER,
                java.util.Optional.empty(), java.util.Optional.empty(), java.util.Optional.empty(),
                java.util.Optional.empty(), java.util.Optional.empty(), java.util.Optional.empty());

        assertThat(asString.metadata().isEnumerated()).isTrue();
        assertThat(asNumber.metadata().enumeration()).hasSize(2);
    }

    private static String describe(CanonicalSchema schema) {
        return switch (schema) {
            case StringSchema ignored -> "string";
            case NumberSchema ignored -> "number";
            case BooleanSchema ignored -> "boolean";
            case NullSchema ignored -> "null";
            case AnySchema ignored -> "any";
            case NothingSchema ignored -> "nothing";
            case ArraySchema ignored -> "array";
            case ObjectSchema ignored -> "object";
            case ChoiceSchema ignored -> "choice";
            case SchemaReference ignored -> "reference";
            case UnsupportedSchema ignored -> "unsupported";
        };
    }
}
