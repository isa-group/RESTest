package io.restest.core.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import io.restest.core.json.JsonValue.JsonArray;
import io.restest.core.json.JsonValue.JsonBoolean;
import io.restest.core.json.JsonValue.JsonNull;
import io.restest.core.json.JsonValue.JsonNumber;
import io.restest.core.json.JsonValue.JsonObject;
import io.restest.core.json.JsonValue.JsonString;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class JsonValueTest {

    @Nested
    class Numbers {

        @Test
        void trailing_zeros_do_not_make_a_different_number() {
            assertThat(JsonValue.of(new BigDecimal("1.00")))
                    .isEqualTo(JsonValue.of(new BigDecimal("1.0")))
                    .isEqualTo(JsonValue.of(1L));
        }

        @Test
        void zero_with_a_scale_equals_zero() {
            assertThat(JsonValue.of(new BigDecimal("0.00"))).isEqualTo(JsonValue.of(0L));
        }

        @Test
        void a_number_keeps_digits_beyond_a_double() {
            BigDecimal beyondDouble = new BigDecimal("9007199254740993");

            assertThat(JsonValue.of(beyondDouble).value().toPlainString())
                    .isEqualTo("9007199254740993");
        }

        @Test
        void a_json_number_refuses_null() {
            assertThatNullPointerException().isThrownBy(() -> new JsonNumber(null));
        }
    }

    @Nested
    class Composites {

        @Test
        void an_array_copies_what_it_is_given() {
            List<JsonValue> source = new ArrayList<>(List.of(JsonValue.of("a")));

            JsonArray array = JsonValue.array(source);
            source.add(JsonValue.of("b"));

            assertThat(array.elements()).containsExactly(JsonValue.of("a"));
        }

        @Test
        void an_array_copies_a_list_of_a_subtype() {
            JsonObject first = JsonValue.object(Map.of("name", JsonValue.of("Bruno")));
            JsonObject second = JsonValue.object(Map.of("name", JsonValue.of("Luna")));
            List<JsonObject> source = new ArrayList<>(List.of(first, second));

            JsonArray array = JsonValue.array(source);
            source.set(0, second);
            source.add(first);

            assertThat(array.elements()).containsExactly(first, second);
        }

        @Test
        void an_array_refuses_a_null_element() {
            List<JsonValue> source = new ArrayList<>();
            source.add(JsonValue.of("a"));
            source.add(null);

            assertThatNullPointerException().isThrownBy(() -> JsonValue.array(source));
        }

        @Test
        void an_array_refuses_a_null_list_naming_elements() {
            assertThatNullPointerException()
                    .isThrownBy(() -> JsonValue.array((List<JsonObject>) null))
                    .withMessage("elements");
        }

        @Test
        void an_array_hands_back_an_unmodifiable_list() {
            JsonArray array = JsonValue.array(JsonValue.of("a"));

            assertThatExceptionOfType(UnsupportedOperationException.class)
                    .isThrownBy(() -> array.elements().add(JsonValue.of("b")));
        }

        @Test
        void an_object_keeps_declaration_order() {
            Map<String, JsonValue> source = new LinkedHashMap<>();
            source.put("zebra", JsonValue.of(1L));
            source.put("aardvark", JsonValue.of(2L));
            source.put("moose", JsonValue.of(3L));

            JsonObject object = JsonValue.object(source);

            assertThat(object.members().keySet()).containsExactly("zebra", "aardvark", "moose");
        }

        @Test
        void an_object_copies_what_it_is_given() {
            Map<String, JsonValue> source = new LinkedHashMap<>();
            source.put("name", JsonValue.of("Bruno"));

            JsonObject object = JsonValue.object(source);
            source.put("age", JsonValue.of(3L));

            assertThat(object.members()).containsOnlyKeys("name");
        }

        @Test
        void an_object_finds_a_member_by_name_and_none_for_an_absent_one() {
            JsonObject object = JsonValue.object(Map.of("name", JsonValue.of("Bruno")));

            assertThat(object.member("name")).contains(JsonValue.of("Bruno"));
            assertThat(object.member("absent")).isEmpty();
        }

        @Test
        void an_object_refuses_a_null_member() {
            Map<String, JsonValue> source = new LinkedHashMap<>();
            source.put("name", null);

            assertThatNullPointerException().isThrownBy(() -> JsonValue.object(source));
        }
    }

    @Test
    void true_and_false_are_shared_and_every_null_is_equal() {
        assertThat(JsonValue.NULL).isEqualTo(new JsonNull());
        assertThat(JsonValue.of(true)).isSameAs(JsonValue.TRUE);
        assertThat(JsonValue.of(false)).isSameAs(JsonValue.FALSE);
        assertThat(JsonValue.TRUE).isNotEqualTo(JsonValue.FALSE);
    }

    @Test
    void a_switch_over_json_value_needs_no_default() {
        List<JsonValue> everyKind = List.of(
                JsonValue.NULL,
                JsonValue.of(true),
                JsonValue.of(42L),
                JsonValue.of("text"),
                JsonValue.array(JsonValue.of(1L)),
                JsonValue.object(Map.of("a", JsonValue.of(1L))));

        assertThat(everyKind).map(JsonValueTest::describe)
                .containsExactly("null", "boolean", "number", "string", "array", "object");
    }

    private static String describe(JsonValue value) {
        return switch (value) {
            case JsonNull ignored -> "null";
            case JsonBoolean ignored -> "boolean";
            case JsonNumber ignored -> "number";
            case JsonString ignored -> "string";
            case JsonArray ignored -> "array";
            case JsonObject ignored -> "object";
        };
    }
}
