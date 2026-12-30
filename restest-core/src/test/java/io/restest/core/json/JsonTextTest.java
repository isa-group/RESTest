package io.restest.core.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class JsonTextTest {

    static List<JsonValue> values() {
        return List.of(
                JsonValue.NULL,
                JsonValue.TRUE,
                JsonValue.FALSE,
                JsonValue.of(""),
                JsonValue.of("a widget"),
                JsonValue.of("quotes \" backslashes \\ newlines \n tabs \t"),
                JsonValue.of("café — éàü, emoji 🐛"),
                JsonValue.of(0),
                JsonValue.of(-1),
                JsonValue.of(Long.MAX_VALUE),
                JsonValue.of(new BigDecimal("0.1")),
                JsonValue.of(new BigDecimal("-12345678901234567890.0987654321")),
                JsonValue.array(),
                JsonValue.array(JsonValue.of(1), JsonValue.NULL, JsonValue.of("two")),
                JsonValue.object(Map.of()),
                nested());
    }

    private static JsonValue nested() {
        Map<String, JsonValue> inner = new LinkedHashMap<>();
        inner.put("id", JsonValue.of("w-1"));
        inner.put("tags", JsonValue.array(JsonValue.of("a"), JsonValue.of("b")));
        Map<String, JsonValue> outer = new LinkedHashMap<>();
        outer.put("widget", JsonValue.object(inner));
        outer.put("count", JsonValue.of(2));
        outer.put("missing", JsonValue.NULL);
        return JsonValue.object(outer);
    }

    @ParameterizedTest
    @MethodSource("values")
    void a_value_survives_being_written_and_read(JsonValue value) {
        assertThat(JsonText.read(JsonText.write(value))).isEqualTo(value);
    }

    @Test
    void a_large_number_is_not_rounded() {
        JsonValue identifier = JsonValue.of(new BigDecimal("90071992547409911"));

        JsonValue.JsonNumber read = (JsonValue.JsonNumber) JsonText.read(JsonText.write(identifier));

        assertThat(read.value().toPlainString())
                .describedAs("an identifier read back as a slightly different number would make a "
                        + "stored run describe a request nobody sent")
                .isEqualTo("90071992547409911");
    }

    @Test
    void members_are_read_back_in_the_order_written() {
        assertThat(((JsonValue.JsonObject) JsonText.read(JsonText.write(nested()))).members().keySet())
                .containsExactly("widget", "count", "missing");
    }

    @Test
    void text_that_is_not_json_is_refused() {
        assertThatExceptionOfType(JsonException.class)
                .isThrownBy(() -> JsonText.read("{\"unfinished\": "));
        assertThatExceptionOfType(JsonException.class)
                .isThrownBy(() -> JsonText.read(""))
                .withMessageContaining("Empty");
    }

    @Test
    void anything_after_the_value_is_refused() {
        // Each is what a broken API sends: a payload written twice, an error page appended, a warning.
        assertThatExceptionOfType(JsonException.class)
                .isThrownBy(() -> JsonText.read("{\"a\": 1}{\"a\": 2}"))
                .withMessageContaining("carried on");
        assertThatExceptionOfType(JsonException.class)
                .isThrownBy(() -> JsonText.read("{\"a\": 1}\n<html>Fatal error</html>"));
        assertThatExceptionOfType(JsonException.class)
                .isThrownBy(() -> JsonText.read("1 2"));
        assertThatExceptionOfType(JsonException.class)
                .isThrownBy(() -> JsonText.read("12 Monkeys"));

        assertThat(JsonText.read("  {\"a\": 1}  ")).isEqualTo(JsonText.read("{\"a\":1}"));
    }

    @Test
    void check_one_value_accepts_exactly_what_read_accepts() {
        List<String> texts = List.of("{\"a\": 1}", "[1, 2, 3]", "\"just a string\"", "17", "null",
                "  {\"a\": 1}  ", "{\"a\": 1}{\"a\": 2}", "{\"a\": 1} then junk", "12 Monkeys",
                "1 2", "", "{\"unfinished\": ", "<html>no</html>");

        for (String text : texts) {
            boolean readable = true;
            try {
                JsonText.read(text);
            } catch (JsonException notOneValue) {
                readable = false;
            }
            boolean checkable = true;
            try {
                JsonText.checkOneValue(text);
            } catch (JsonException notOneValue) {
                checkable = false;
            }
            assertThat(checkable).describedAs("checking '%s'", text).isEqualTo(readable);
        }
    }
}
