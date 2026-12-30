package io.restest.core.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class SchemaConstraintsTest {

    @Nested
    class Strings {

        @Test
        void a_min_length_above_the_max_length_is_refused_naming_both() {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> new StringSchema(SchemaMetadata.none(), Optional.of(5),
                            Optional.of(3), Optional.empty(), Optional.empty()))
                    .withMessageContaining("minLength (5)")
                    .withMessageContaining("maxLength (3)");
        }

        @Test
        void a_negative_min_length_is_refused() {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> new StringSchema(SchemaMetadata.none(), Optional.of(-1),
                            Optional.empty(), Optional.empty(), Optional.empty()));
        }

        @Test
        void a_min_length_below_the_max_length_is_accepted() {
            StringSchema name = new StringSchema(SchemaMetadata.none(), Optional.of(2),
                    Optional.of(64), Optional.empty(), Optional.empty());

            assertThat(name.minLength()).contains(2);
            assertThat(name.maxLength()).contains(64);
        }

        @Test
        void a_pattern_is_kept_as_written() {
            StringSchema schema = new StringSchema(SchemaMetadata.none(), Optional.empty(),
                    Optional.empty(), Optional.of("^\\p{L}+(?<!x)$"), Optional.empty());

            assertThat(schema.pattern()).contains("^\\p{L}+(?<!x)$");
        }

        @Test
        void a_min_length_or_a_max_length_alone_is_accepted() {
            StringSchema onlyMinimum = new StringSchema(SchemaMetadata.none(), Optional.of(1),
                    Optional.empty(), Optional.empty(), Optional.empty());
            StringSchema onlyMaximum = new StringSchema(SchemaMetadata.none(), Optional.empty(),
                    Optional.of(64), Optional.empty(), Optional.empty());

            assertThat(onlyMinimum.minLength()).contains(1);
            assertThat(onlyMaximum.maxLength()).contains(64);
        }

        @Test
        void an_unknown_format_is_kept() {
            assertThat(StringSchema.ofFormat("iban").format()).contains("iban");
        }
    }

    @Nested
    class Numbers {

        @Test
        void a_minimum_above_the_maximum_is_refused() {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> NumberSchema.between(NumberKind.NUMBER,
                            new BigDecimal("10"), new BigDecimal("1")))
                    .withMessageContaining("minimum (10)");
        }

        @Test
        void an_exclusive_minimum_holds_its_value() {
            NumberSchema above5 = new NumberSchema(SchemaMetadata.none(), NumberKind.NUMBER,
                    Optional.empty(), Optional.of(new BigDecimal("5")), Optional.empty(),
                    Optional.empty(), Optional.empty(), Optional.empty());

            assertThat(above5.exclusiveMinimum()).contains(new BigDecimal("5"));
            assertThat(above5.minimum()).isEmpty();
            assertThat(above5.maximum()).isEmpty();
            assertThat(above5.exclusiveMaximum()).isEmpty();
        }

        @Test
        void equal_bounds_are_accepted_unless_one_is_exclusive() {
            assertThat(NumberSchema.between(NumberKind.INTEGER, new BigDecimal("5"),
                    new BigDecimal("5")).minimum()).contains(new BigDecimal("5"));

            assertThatIllegalArgumentException().isThrownBy(() -> new NumberSchema(
                    SchemaMetadata.none(), NumberKind.INTEGER, Optional.empty(),
                    Optional.of(new BigDecimal("5")), Optional.of(new BigDecimal("5")),
                    Optional.empty(), Optional.empty(), Optional.empty()));
        }

        @Test
        void a_multiple_of_zero_or_below_is_refused() {
            assertThatIllegalArgumentException().isThrownBy(() -> multipleOf(BigDecimal.ZERO));
            assertThatIllegalArgumentException().isThrownBy(() -> multipleOf(new BigDecimal("-2")));
        }

        @Test
        void a_minimum_alone_is_accepted() {
            NumberSchema onlyMinimum = new NumberSchema(SchemaMetadata.none(), NumberKind.NUMBER,
                    Optional.of(new BigDecimal("0")), Optional.empty(), Optional.empty(),
                    Optional.empty(), Optional.of(new BigDecimal("0.5")), Optional.of("double"));

            assertThat(onlyMinimum.minimum()).contains(new BigDecimal("0"));
            assertThat(onlyMinimum.multipleOf()).contains(new BigDecimal("0.5"));
            assertThat(onlyMinimum.maximum()).isEmpty();
        }

        @Test
        void an_exclusive_minimum_below_an_exclusive_maximum_is_accepted() {
            NumberSchema between = new NumberSchema(SchemaMetadata.none(), NumberKind.NUMBER,
                    Optional.empty(), Optional.of(new BigDecimal("0")), Optional.empty(),
                    Optional.of(new BigDecimal("1")), Optional.empty(), Optional.empty());

            assertThat(between.exclusiveMinimum()).contains(new BigDecimal("0"));
            assertThat(between.exclusiveMaximum()).contains(new BigDecimal("1"));
        }

        @Test
        void an_integer_range_no_integer_fits_is_accepted() {
            NumberSchema noIntegerFits = new NumberSchema(SchemaMetadata.none(),
                    NumberKind.INTEGER, Optional.of(new BigDecimal("1.2")), Optional.empty(),
                    Optional.of(new BigDecimal("1.8")), Optional.empty(), Optional.empty(),
                    Optional.empty());

            assertThat(noIntegerFits.kind()).isEqualTo(NumberKind.INTEGER);
        }

        @Test
        void a_maximum_beyond_double_precision_is_kept_exactly() {
            NumberSchema schema = NumberSchema.between(NumberKind.INTEGER,
                    new BigDecimal("-9007199254740993"), new BigDecimal("9007199254740993"));

            assertThat(schema.maximum().orElseThrow().toPlainString())
                    .isEqualTo("9007199254740993");
        }

        @Test
        void a_number_schema_keeps_its_number_kind() {
            assertThat(NumberSchema.of(NumberKind.INTEGER).kind()).isEqualTo(NumberKind.INTEGER);
            assertThat(NumberSchema.of(NumberKind.NUMBER).kind()).isEqualTo(NumberKind.NUMBER);
        }

        private static NumberSchema multipleOf(BigDecimal factor) {
            return new NumberSchema(SchemaMetadata.none(), NumberKind.INTEGER, Optional.empty(),
                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(factor),
                    Optional.empty());
        }
    }

    @Nested
    class Arrays {

        @Test
        void min_items_above_max_items_is_refused() {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> new ArraySchema(SchemaMetadata.none(), StringSchema.of(),
                            Optional.of(4), Optional.of(2), false));
        }

        @Test
        void max_items_alone_is_accepted() {
            ArraySchema atMostThree = new ArraySchema(SchemaMetadata.none(), StringSchema.of(),
                    Optional.empty(), Optional.of(3), true);

            assertThat(atMostThree.maxItems()).contains(3);
            assertThat(atMostThree.uniqueItems()).isTrue();
        }

        @Test
        void an_array_schema_keeps_its_items() {
            assertThat(ArraySchema.of(StringSchema.of()).items()).isEqualTo(StringSchema.of());
        }
    }

    @Nested
    class Objects {

        @Test
        void properties_keep_declaration_order() {
            Map<String, CanonicalSchema> declared = new LinkedHashMap<>();
            declared.put("zebra", StringSchema.of());
            declared.put("aardvark", StringSchema.of());
            declared.put("moose", StringSchema.of());

            ObjectSchema schema = ObjectSchema.of(declared);

            assertThat(schema.properties().keySet())
                    .containsExactly("zebra", "aardvark", "moose");
        }

        @Test
        void properties_are_copied() {
            Map<String, CanonicalSchema> declared = new LinkedHashMap<>();
            declared.put("name", StringSchema.of());

            ObjectSchema schema = ObjectSchema.of(declared);
            declared.put("age", NumberSchema.of(NumberKind.INTEGER));

            assertThat(schema.properties()).containsOnlyKeys("name");
        }

        @Test
        void a_required_name_without_a_property_is_kept() {
            ObjectSchema schema = ObjectSchema.of(Map.of("name", StringSchema.of()),
                    Set.of("name", "nickname"));

            assertThat(schema.isRequired("nickname")).isTrue();
            assertThat(schema.property("nickname")).isEmpty();
        }

        @Test
        void a_null_property_name_property_or_required_name_is_refused() {
            Map<String, CanonicalSchema> withNullValue = new LinkedHashMap<>();
            withNullValue.put("name", null);
            Set<String> withNullName = new java.util.LinkedHashSet<>();
            withNullName.add(null);

            Map<String, CanonicalSchema> withNullKey = new LinkedHashMap<>();
            withNullKey.put(null, StringSchema.of());

            assertThatExceptionOfType(NullPointerException.class)
                    .isThrownBy(() -> ObjectSchema.of(withNullValue));
            assertThatExceptionOfType(NullPointerException.class)
                    .isThrownBy(() -> ObjectSchema.of(withNullKey));
            assertThatExceptionOfType(NullPointerException.class)
                    .isThrownBy(() -> ObjectSchema.of(Map.of(), withNullName));
        }

        @Test
        void closed_sets_additional_properties_to_nothing() {
            ObjectSchema closed = ObjectSchema.of(Map.of("name", StringSchema.of())).closed();

            assertThat(closed.isClosed()).isTrue();
            assertThat(closed.additionalProperties()).contains(NothingSchema.of());
        }

        @Test
        void an_object_with_absent_or_shaped_additional_properties_is_not_closed() {
            ObjectSchema silent = ObjectSchema.of(Map.of("name", StringSchema.of()));
            ObjectSchema shaped = new ObjectSchema(SchemaMetadata.none(),
                    Map.of("name", StringSchema.of()), Set.of(),
                    Optional.of(StringSchema.of()), Optional.empty(), Optional.empty());

            assertThat(silent.isClosed()).isFalse();
            assertThat(silent.additionalProperties()).isEmpty();
            assertThat(shaped.isClosed()).isFalse();
            assertThat(shaped.additionalProperties()).contains(StringSchema.of());
        }

        @Test
        void properties_are_unmodifiable() {
            ObjectSchema schema = ObjectSchema.of(Map.of("name", StringSchema.of()));

            assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(
                    () -> schema.properties().put("age", NumberSchema.of(NumberKind.INTEGER)));
        }

        @Test
        void min_properties_above_max_properties_is_refused() {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> new ObjectSchema(SchemaMetadata.none(), Map.of(), Set.of(),
                            Optional.empty(), Optional.of(3), Optional.of(1)));
        }
    }
}
