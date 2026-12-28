package io.restest.spec;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.type;

import io.restest.core.json.JsonValue;
import io.restest.core.schema.AnySchema;
import io.restest.core.schema.ArraySchema;
import io.restest.core.schema.BooleanSchema;
import io.restest.core.schema.CanonicalSchema;
import io.restest.core.schema.ChoiceSchema;
import io.restest.core.schema.NothingSchema;
import io.restest.core.schema.NullSchema;
import io.restest.core.schema.NumberKind;
import io.restest.core.schema.NumberSchema;
import io.restest.core.schema.ObjectSchema;
import io.restest.core.schema.SchemaMetadata;
import io.restest.core.schema.SchemaReference;
import io.restest.core.schema.StringSchema;
import io.restest.core.schema.UnsupportedSchema;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class AllOfMergerTest {

    @Test
    void properties_of_both_halves_are_kept_in_one_object() {
        ObjectSchema named = object(Map.of("name", string()), Set.of("name"));
        ObjectSchema identified = object(Map.of("id", string()), Set.of());

        assertThat(AllOfMerger.merge(named, identified)).asInstanceOf(type(ObjectSchema.class))
                .satisfies(merged -> {
                    assertThat(merged.properties()).containsOnlyKeys("name", "id");
                    assertThat(merged.required()).containsExactly("name");
                });
    }

    @Test
    void a_property_described_twice_is_combined() {
        ObjectSchema loose = object(Map.of("telephone",
                new StringSchema(SchemaMetadata.none(), Optional.empty(), Optional.of(50),
                        Optional.empty(), Optional.empty())), Set.of());
        ObjectSchema strict = object(Map.of("telephone",
                new StringSchema(SchemaMetadata.none(), Optional.empty(), Optional.of(20),
                        Optional.empty(), Optional.empty())), Set.of());

        CanonicalSchema merged = AllOfMerger.merge(loose, strict);

        assertThat(((ObjectSchema) merged).properties().get("telephone"))
                .asInstanceOf(type(StringSchema.class))
                .extracting(StringSchema::maxLength).isEqualTo(Optional.of(20));
    }

    @Test
    void the_stricter_bound_wins() {
        StringSchema atLeastTwo = new StringSchema(SchemaMetadata.none(), Optional.of(2),
                Optional.of(50), Optional.empty(), Optional.empty());
        StringSchema atMostTwenty = new StringSchema(SchemaMetadata.none(), Optional.of(1),
                Optional.of(20), Optional.empty(), Optional.empty());

        assertThat(AllOfMerger.merge(atLeastTwo, atMostTwenty)).asInstanceOf(type(StringSchema.class))
                .satisfies(merged -> {
                    assertThat(merged.minLength()).isEqualTo(Optional.of(2));
                    assertThat(merged.maxLength()).isEqualTo(Optional.of(20));
                });
    }

    @Test
    void contradictory_bounds_leave_nothing() {
        StringSchema atLeastFive = new StringSchema(SchemaMetadata.none(), Optional.of(5),
                Optional.empty(), Optional.empty(), Optional.empty());
        StringSchema atMostThree = new StringSchema(SchemaMetadata.none(), Optional.empty(),
                Optional.of(3), Optional.empty(), Optional.empty());

        assertThat(AllOfMerger.merge(atLeastFive, atMostThree)).isInstanceOf(NothingSchema.class);
    }

    @Test
    void two_patterns_are_reported_rather_than_picked_between() {
        StringSchema lowercase = new StringSchema(SchemaMetadata.none(), Optional.empty(),
                Optional.empty(), Optional.of("^[a-z]+$"), Optional.empty());
        StringSchema threeLong = new StringSchema(SchemaMetadata.none(), Optional.empty(),
                Optional.empty(), Optional.of("^.{3}$"), Optional.empty());

        assertThat(AllOfMerger.merge(lowercase, threeLong)).asInstanceOf(type(UnsupportedSchema.class))
                .extracting(UnsupportedSchema::reason).asString()
                .contains("^[a-z]+$").contains("^.{3}$");
    }

    @Test
    void two_different_types_leave_nothing() {
        assertThat(AllOfMerger.merge(string(), NumberSchema.of(NumberKind.INTEGER)))
                .isInstanceOf(NothingSchema.class);
    }

    @Test
    void numeric_bounds_are_narrowed_and_an_integer_is_the_stricter_kind() {
        NumberSchema wide = NumberSchema.between(NumberKind.NUMBER, BigDecimal.ZERO,
                BigDecimal.valueOf(100));
        NumberSchema narrow = NumberSchema.between(NumberKind.INTEGER, BigDecimal.TEN,
                BigDecimal.valueOf(50));

        assertThat(AllOfMerger.merge(wide, narrow)).asInstanceOf(type(NumberSchema.class))
                .satisfies(merged -> {
                    assertThat(merged.kind()).isEqualTo(NumberKind.INTEGER);
                    assertThat(merged.minimum()).isEqualTo(Optional.of(BigDecimal.TEN));
                    assertThat(merged.maximum()).isEqualTo(Optional.of(BigDecimal.valueOf(50)));
                });
    }

    @Test
    void numeric_bounds_that_cross_leave_nothing() {
        NumberSchema atLeastTwoHundred = NumberSchema.between(NumberKind.INTEGER,
                BigDecimal.valueOf(200), BigDecimal.valueOf(300));
        NumberSchema atMostOneHundred = NumberSchema.between(NumberKind.INTEGER, BigDecimal.ZERO,
                BigDecimal.valueOf(100));

        assertThat(AllOfMerger.merge(atLeastTwoHundred, atMostOneHundred))
                .isInstanceOf(NothingSchema.class);
    }

    @Test
    void enumerations_are_narrowed_to_what_both_halves_allow_or_to_nothing() {
        StringSchema first = enumerated("a", "b", "c");
        StringSchema second = enumerated("b", "c", "d");

        assertThat(AllOfMerger.merge(first, second).metadata().enumeration())
                .containsExactly(JsonValue.of("b"), JsonValue.of("c"));
        assertThat(AllOfMerger.merge(enumerated("a"), enumerated("z")))
                .isInstanceOf(NothingSchema.class);
    }

    @Test
    void null_survives_only_if_both_halves_allow_it() {
        StringSchema accepts = new StringSchema(SchemaMetadata.none().withNullable(true),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());

        assertThat(AllOfMerger.merge(accepts, accepts).metadata().nullable()).isTrue();
        assertThat(AllOfMerger.merge(accepts, string()).metadata().nullable()).isFalse();
    }

    @Test
    void the_stricter_rule_for_unnamed_properties_wins() {
        ObjectSchema silent = object(Map.of(), Set.of());
        ObjectSchema closed = new ObjectSchema(SchemaMetadata.none(), Map.of(), Set.of(),
                Optional.of(NothingSchema.of()), Optional.empty(), Optional.empty());

        assertThat(AllOfMerger.merge(silent, closed)).asInstanceOf(type(ObjectSchema.class))
                .extracting(ObjectSchema::additionalProperties)
                .isEqualTo(Optional.of(NothingSchema.of()));
    }

    @Test
    void arrays_combine_their_element_shapes_and_keep_the_narrower_length() {
        ArraySchema first = new ArraySchema(SchemaMetadata.none(), string(), Optional.of(1),
                Optional.of(10), false);
        ArraySchema second = new ArraySchema(SchemaMetadata.none(),
                object(Map.of(), Set.of()), Optional.of(2), Optional.of(5), true);

        assertThat(AllOfMerger.merge(first, second)).asInstanceOf(type(ArraySchema.class))
                .satisfies(merged -> {
                    assertThat(merged.minItems()).isEqualTo(Optional.of(2));
                    assertThat(merged.maxItems()).isEqualTo(Optional.of(5));
                    assertThat(merged.uniqueItems()).isTrue();
                    assertThat(merged.items()).isInstanceOf(NothingSchema.class);
                });
    }

    @Test
    void a_half_without_a_type_contributes_only_its_facts() {
        AnySchema nullable = new AnySchema(SchemaMetadata.none().withNullable(true));
        StringSchema bounded = new StringSchema(SchemaMetadata.none().withNullable(true),
                Optional.of(3), Optional.empty(), Optional.empty(), Optional.empty());

        assertThat(AllOfMerger.merge(nullable, bounded)).asInstanceOf(type(StringSchema.class))
                .satisfies(merged -> {
                    assertThat(merged.minLength()).isEqualTo(Optional.of(3));
                    assertThat(merged.metadata().nullable()).isTrue();
                });
    }

    @Test
    void a_half_without_a_type_does_not_deny_null() {
        AnySchema silent = new AnySchema(SchemaMetadata.none());
        StringSchema acceptsNull = new StringSchema(SchemaMetadata.none().withNullable(true),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());

        assertThat(AllOfMerger.merge(silent, acceptsNull).metadata().nullable())
                .describedAs("the half that names the type is the one that says whether null is "
                        + "accepted; the other says nothing")
                .isTrue();
        assertThat(AllOfMerger.merge(acceptsNull, silent).metadata().nullable()).isTrue();
    }

    @Test
    void an_unreadable_half_carries_its_reason_outwards() {
        UnsupportedSchema unreadable = UnsupportedSchema.of("a tuple-form array");

        assertThat(AllOfMerger.merge(string(), unreadable)).asInstanceOf(type(UnsupportedSchema.class))
                .extracting(UnsupportedSchema::reason).isEqualTo("a tuple-form array");
    }

    @Test
    void named_halves_are_kept_only_when_they_agree() {
        SchemaReference pet = new SchemaReference(SchemaMetadata.none(), "Pet");
        SchemaReference owner = new SchemaReference(SchemaMetadata.none(), "Owner");

        assertThat(AllOfMerger.merge(pet, pet)).isEqualTo(pet);
        assertThat(AllOfMerger.merge(pet, owner)).isInstanceOf(UnsupportedSchema.class);
    }

    @Test
    void folding_no_halves_accepts_anything() {
        assertThat(AllOfMerger.fold(List.of())).isInstanceOf(AnySchema.class);
    }

    @Test
    void folding_one_half_changes_nothing_about_it() {
        StringSchema acceptsNull = new StringSchema(SchemaMetadata.none().withNullable(true),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());

        assertThat(AllOfMerger.fold(List.of(acceptsNull))).isEqualTo(acceptsNull);
    }

    @Test
    void more_than_two_halves_are_folded_in_turn() {
        CanonicalSchema folded = AllOfMerger.fold(List.of(
                object(Map.of("a", string()), Set.of()),
                object(Map.of("b", string()), Set.of()),
                object(Map.of("c", string()), Set.of("c"))));

        assertThat(folded).asInstanceOf(type(ObjectSchema.class)).satisfies(merged -> {
            assertThat(merged.properties()).containsOnlyKeys("a", "b", "c");
            assertThat(merged.required()).containsExactly("c");
        });
    }

    @Test
    void a_half_no_value_satisfies_makes_the_combination_nothing() {
        assertThat(AllOfMerger.merge(NothingSchema.of(), new BooleanSchema(SchemaMetadata.none())))
                .isInstanceOf(NothingSchema.class);
    }

    @Test
    void a_rule_for_unnamed_properties_reaches_the_other_halfs_properties() {
        ObjectSchema closedAroundName = new ObjectSchema(SchemaMetadata.none(),
                Map.of("name", string()), Set.of(), Optional.of(NothingSchema.of()),
                Optional.empty(), Optional.empty());
        ObjectSchema alsoWantsAnIdentifier = new ObjectSchema(SchemaMetadata.none(),
                Map.of("id", string()), Set.of("id"), Optional.empty(), Optional.empty(),
                Optional.empty());

        // The first half forbids every property it does not name, so the second's required 'id'
        // cannot exist.
        assertThat(AllOfMerger.merge(closedAroundName, alsoWantsAnIdentifier))
                .isInstanceOf(NothingSchema.class);

        ObjectSchema wordsForUnnamedProperties = new ObjectSchema(SchemaMetadata.none(), Map.of(),
                Set.of(), Optional.of(string()), Optional.empty(), Optional.empty());
        ObjectSchema wantsANumberedAge = new ObjectSchema(SchemaMetadata.none(),
                Map.of("age", NumberSchema.of(NumberKind.INTEGER)), Set.of(), Optional.empty(),
                Optional.empty(), Optional.empty());

        assertThat(AllOfMerger.merge(wordsForUnnamedProperties, wantsANumberedAge))
                .asInstanceOf(type(ObjectSchema.class))
                .extracting(merged -> merged.properties().get("age"))
                .isInstanceOf(NothingSchema.class);
    }

    @Test
    void an_impossible_required_property_makes_the_object_impossible() {
        ObjectSchema wantsA = new ObjectSchema(SchemaMetadata.none(),
                Map.of("status", enumerated("a")), Set.of("status"), Optional.empty(),
                Optional.empty(), Optional.empty());
        ObjectSchema wantsB = new ObjectSchema(SchemaMetadata.none(),
                Map.of("status", enumerated("b")), Set.of(), Optional.empty(), Optional.empty(),
                Optional.empty());

        assertThat(AllOfMerger.merge(wantsA, wantsB)).isInstanceOf(NothingSchema.class);
    }

    @Test
    void a_default_the_combination_forbids_is_dropped() {
        StringSchema withLongDefault = new StringSchema(
                SchemaMetadata.none().withDefault(JsonValue.of("abcdefghij")), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty());
        StringSchema atMostThree = new StringSchema(SchemaMetadata.none(), Optional.empty(),
                Optional.of(3), Optional.empty(), Optional.empty());

        assertThat(AllOfMerger.merge(withLongDefault, atMostThree).metadata().defaultValue())
                .isEmpty();
    }

    @Test
    void a_default_that_still_fits_is_kept() {
        StringSchema withShortDefault = new StringSchema(
                SchemaMetadata.none().withDefault(JsonValue.of("ab")), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty());
        StringSchema atMostThree = new StringSchema(SchemaMetadata.none(), Optional.empty(),
                Optional.of(3), Optional.empty(), Optional.empty());

        assertThat(AllOfMerger.merge(withShortDefault, atMostThree).metadata().defaultValue())
                .contains(JsonValue.of("ab"));
    }

    @Test
    void access_does_not_depend_on_the_order_of_the_halves() {
        StringSchema onlyReturned = new StringSchema(
                SchemaMetadata.none().withAccess(SchemaMetadata.Access.READ_ONLY), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty());
        StringSchema onlySent = new StringSchema(
                SchemaMetadata.none().withAccess(SchemaMetadata.Access.WRITE_ONLY), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty());

        assertThat(AllOfMerger.merge(onlyReturned, onlySent).metadata().access())
                .isEqualTo(AllOfMerger.merge(onlySent, onlyReturned).metadata().access())
                .isEqualTo(SchemaMetadata.Access.READ_ONLY);
    }

    @Test
    void two_multiples_or_two_formats_are_unsupported_not_picked_between() {
        NumberSchema everyThird = new NumberSchema(SchemaMetadata.none(), NumberKind.INTEGER,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.of(BigDecimal.valueOf(3)), Optional.empty());
        NumberSchema everyFifth = new NumberSchema(SchemaMetadata.none(), NumberKind.INTEGER,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.of(BigDecimal.valueOf(5)), Optional.empty());

        assertThat(AllOfMerger.merge(everyThird, everyFifth))
                .asInstanceOf(type(UnsupportedSchema.class))
                .extracting(UnsupportedSchema::reason).asString().contains("multiple");

        NumberSchema small = new NumberSchema(SchemaMetadata.none(), NumberKind.INTEGER,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.of("int32"));
        NumberSchema large = new NumberSchema(SchemaMetadata.none(), NumberKind.INTEGER,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.of("int64"));

        // Every int32 is an int64: a combination declined, not one no value satisfies.
        assertThat(AllOfMerger.merge(small, large)).asInstanceOf(type(UnsupportedSchema.class))
                .extracting(UnsupportedSchema::reason).asString()
                .contains("not supported yet").doesNotContain("no value can be");
    }

    @Test
    void a_named_half_and_a_written_out_half_are_reported() {
        assertThat(AllOfMerger.merge(new SchemaReference(SchemaMetadata.none(), "Pet"), string()))
                .isInstanceOf(UnsupportedSchema.class);
    }

    @Test
    void property_counts_that_cross_leave_nothing() {
        ObjectSchema atLeastThree = new ObjectSchema(SchemaMetadata.none(), Map.of(), Set.of(),
                Optional.empty(), Optional.of(3), Optional.empty());
        ObjectSchema atMostOne = new ObjectSchema(SchemaMetadata.none(), Map.of(), Set.of(),
                Optional.empty(), Optional.empty(), Optional.of(1));

        assertThat(AllOfMerger.merge(atLeastThree, atMostOne)).isInstanceOf(NothingSchema.class);
    }

    @Test
    void exclusive_bounds_that_touch_leave_nothing() {
        NumberSchema aboveFive = new NumberSchema(SchemaMetadata.none(), NumberKind.INTEGER,
                Optional.empty(), Optional.of(BigDecimal.valueOf(5)), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty());
        NumberSchema atMostFive = new NumberSchema(SchemaMetadata.none(), NumberKind.INTEGER,
                Optional.empty(), Optional.empty(), Optional.of(BigDecimal.valueOf(5)),
                Optional.empty(), Optional.empty(), Optional.empty());

        assertThat(AllOfMerger.merge(aboveFive, atMostFive)).isInstanceOf(NothingSchema.class);
    }

    @Test
    void a_choice_as_a_half_is_unsupported_not_impossible() {
        ChoiceSchema numberOrWord = ChoiceSchema.of(List.of(
                NumberSchema.of(NumberKind.INTEGER), string()));

        // A choice once fell through to the answer "no value satisfies this".
        assertThat(AllOfMerger.merge(numberOrWord, string()))
                .asInstanceOf(type(UnsupportedSchema.class))
                .extracting(UnsupportedSchema::reason).asString().contains("choice between shapes");
        assertThat(AllOfMerger.merge(string(), numberOrWord))
                .isInstanceOf(UnsupportedSchema.class);
    }

    @Test
    void a_choice_survives_being_combined_with_a_half_that_accepts_anything() {
        ChoiceSchema numberOrWord = ChoiceSchema.of(List.of(
                NumberSchema.of(NumberKind.INTEGER), string()));

        assertThat(AllOfMerger.merge(AnySchema.of(), numberOrWord)).isEqualTo(numberOrWord);
    }

    @Test
    void examples_from_both_halves_are_kept() {
        StringSchema named = new StringSchema(
                SchemaMetadata.none().withExamples(List.of(JsonValue.of("Davis"))),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
        StringSchema alsoNamed = new StringSchema(
                SchemaMetadata.none().withExamples(List.of(JsonValue.of("Roe"))),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());

        assertThat(AllOfMerger.merge(named, alsoNamed).metadata().examples())
                .containsExactly(JsonValue.of("Davis"), JsonValue.of("Roe"));
    }

    @Test
    void an_example_the_combination_rules_out_is_dropped() {
        StringSchema withExamples = new StringSchema(
                SchemaMetadata.none().withExamples(List.of(
                        JsonValue.of("a much longer word"), JsonValue.of("ok"))),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
        StringSchema atMostFour = new StringSchema(SchemaMetadata.none(), Optional.empty(),
                Optional.of(4), Optional.empty(), Optional.empty());

        assertThat(AllOfMerger.merge(withExamples, atMostFour).metadata().examples())
                .describedAs("we made this contradiction by putting the halves together, so "
                        + "removing it restores what the document said")
                .containsExactly(JsonValue.of("ok"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("typedPairs")
    void every_ordered_pair_of_typed_halves_has_one_answer(Case pair) {
        CanonicalSchema merged = AllOfMerger.merge(pair.first(), pair.second());

        assertThat(merged).isExactlyInstanceOf(pair.answer().kind());
        pair.answer().reason().ifPresent(reason -> assertThat(merged)
                .asInstanceOf(type(UnsupportedSchema.class))
                .extracting(UnsupportedSchema::reason).isEqualTo(reason));
    }

    static List<Case> typedPairs() {
        Map<String, CanonicalSchema> kinds = new LinkedHashMap<>();
        kinds.put("object", object(Map.of(), Set.of()));
        kinds.put("string", string());
        kinds.put("number", NumberSchema.of(NumberKind.NUMBER));
        kinds.put("array", ArraySchema.of(string()));
        kinds.put("boolean", BooleanSchema.of());
        kinds.put("null", NullSchema.of());
        kinds.put("Pet", SchemaReference.to("Pet"));
        Answer objects = new Answer(ObjectSchema.class, Optional.empty());
        Answer strings = new Answer(StringSchema.class, Optional.empty());
        Answer numbers = new Answer(NumberSchema.class, Optional.empty());
        Answer arrays = new Answer(ArraySchema.class, Optional.empty());
        Answer booleans = new Answer(BooleanSchema.class, Optional.empty());
        Answer nulls = new Answer(NullSchema.class, Optional.empty());
        Answer named = new Answer(SchemaReference.class, Optional.empty());
        Answer nothing = new Answer(NothingSchema.class, Optional.empty());
        Answer mixed = new Answer(UnsupportedSchema.class, Optional.of("this has to be both a "
                + "shape named elsewhere and one written out in place, and combining those is not "
                + "supported yet"));
        // A row for each first half and a column for each second, both in the order of kinds.
        List<List<Answer>> answers = List.of(
                List.of(objects, nothing, nothing, nothing, nothing, nothing, mixed),
                List.of(nothing, strings, nothing, nothing, nothing, nothing, mixed),
                List.of(nothing, nothing, numbers, nothing, nothing, nothing, mixed),
                List.of(nothing, nothing, nothing, arrays, nothing, nothing, mixed),
                List.of(nothing, nothing, nothing, nothing, booleans, nothing, mixed),
                List.of(nothing, nothing, nothing, nothing, nothing, nulls, mixed),
                List.of(mixed, mixed, mixed, mixed, mixed, mixed, named));

        List<String> names = List.copyOf(kinds.keySet());
        List<Case> pairs = new ArrayList<>();
        for (int row = 0; row < names.size(); row++) {
            for (int column = 0; column < names.size(); column++) {
                pairs.add(new Case(names.get(row) + " and " + names.get(column),
                        kinds.get(names.get(row)), kinds.get(names.get(column)),
                        answers.get(row).get(column)));
            }
        }
        pairs.add(new Case("Pet and Order", SchemaReference.to("Pet"),
                SchemaReference.to("Order"), new Answer(UnsupportedSchema.class,
                        Optional.of("this has to be both 'Pet' and 'Order' at once, and combining "
                                + "two shapes named elsewhere is not supported yet"))));
        return pairs;
    }

    @Test
    void two_stated_values_are_reported_in_the_order_written() {
        assertThat(reasonOf(patterned("^[a-z]+$"), patterned("^.{3}$"))).isEqualTo(
                "this has to match two different patterns at once ('^[a-z]+$' and '^.{3}$'), and "
                        + "working out what satisfies both is not supported yet");
        assertThat(reasonOf(formatted("date"), formatted("date-time"))).isEqualTo(
                "this is written in two different formats at once ('date' and 'date-time'), and "
                        + "working out what satisfies both is not supported yet");
        assertThat(reasonOf(numberFormatted("int32"), numberFormatted("int64"))).isEqualTo(
                "this is written in two different formats at once ('int32' and 'int64'), and "
                        + "working out what satisfies both is not supported yet");
        assertThat(reasonOf(everyMultipleOf(new BigDecimal("0.5")), everyMultipleOf(BigDecimal.valueOf(3))))
                .isEqualTo("this has to be a multiple of two different numbers at once (0.5 and "
                        + "3), and working out what satisfies both is not supported yet");
    }

    @Test
    void a_pattern_and_a_format_from_either_half_are_kept() {
        StringSchema lowercase = patterned("^[a-z]+$");
        StringSchema email = formatted("email");

        assertThat(AllOfMerger.merge(lowercase, email)).asInstanceOf(type(StringSchema.class))
                .satisfies(merged -> {
                    assertThat(merged.pattern()).contains("^[a-z]+$");
                    assertThat(merged.format()).contains("email");
                });
        assertThat(AllOfMerger.merge(email, lowercase)).asInstanceOf(type(StringSchema.class))
                .satisfies(merged -> {
                    assertThat(merged.pattern()).contains("^[a-z]+$");
                    assertThat(merged.format()).contains("email");
                });
        assertThat(AllOfMerger.merge(lowercase, lowercase)).asInstanceOf(type(StringSchema.class))
                .extracting(StringSchema::pattern).isEqualTo(Optional.of("^[a-z]+$"));
        assertThat(AllOfMerger.merge(email, email)).asInstanceOf(type(StringSchema.class))
                .extracting(StringSchema::format).isEqualTo(Optional.of("email"));
    }

    @Test
    void a_number_format_from_either_half_is_kept() {
        NumberSchema large = numberFormatted("int64");
        NumberSchema whole = NumberSchema.of(NumberKind.INTEGER);

        assertThat(AllOfMerger.merge(large, whole)).asInstanceOf(type(NumberSchema.class))
                .extracting(NumberSchema::format).isEqualTo(Optional.of("int64"));
        assertThat(AllOfMerger.merge(whole, large)).asInstanceOf(type(NumberSchema.class))
                .extracting(NumberSchema::format).isEqualTo(Optional.of("int64"));
        assertThat(AllOfMerger.merge(large, large)).asInstanceOf(type(NumberSchema.class))
                .extracting(NumberSchema::format).isEqualTo(Optional.of("int64"));
    }

    private record Case(String name, CanonicalSchema first, CanonicalSchema second,
            Answer answer) {

        @Override
        public String toString() {
            return name;
        }
    }

    private record Answer(Class<? extends CanonicalSchema> kind, Optional<String> reason) {
    }

    private static String reasonOf(CanonicalSchema first, CanonicalSchema second) {
        CanonicalSchema merged = AllOfMerger.merge(first, second);
        assertThat(merged).isInstanceOf(UnsupportedSchema.class);
        return ((UnsupportedSchema) merged).reason();
    }

    private static StringSchema patterned(String pattern) {
        return new StringSchema(SchemaMetadata.none(), Optional.empty(), Optional.empty(),
                Optional.of(pattern), Optional.empty());
    }

    private static StringSchema formatted(String format) {
        return new StringSchema(SchemaMetadata.none(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.of(format));
    }

    private static NumberSchema numberFormatted(String format) {
        return new NumberSchema(SchemaMetadata.none(), NumberKind.INTEGER, Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.of(format));
    }

    private static NumberSchema everyMultipleOf(BigDecimal multiple) {
        return new NumberSchema(SchemaMetadata.none(), NumberKind.NUMBER, Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(multiple),
                Optional.empty());
    }

    private static StringSchema string() {
        return new StringSchema(SchemaMetadata.none(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty());
    }

    private static StringSchema enumerated(String... values) {
        List<JsonValue> allowed = List.of(values).stream()
                .<JsonValue>map(JsonValue::of).toList();
        return new StringSchema(SchemaMetadata.none().withEnumeration(allowed), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty());
    }

    private static ObjectSchema object(Map<String, CanonicalSchema> properties, Set<String> required) {
        return new ObjectSchema(SchemaMetadata.none(), properties, required, Optional.empty(),
                Optional.empty(), Optional.empty());
    }
}
