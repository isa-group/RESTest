package io.restest.core.settings;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.json.JsonValue;
import io.restest.core.json.YamlText;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class SettingsInEffectTest {

    static java.util.List<SettingKey> everySetting() {
        return SettingKey.all();
    }

    private static final SettingKey MAX_CONCURRENCY =
            SettingKey.named("engine.maxConcurrency").orElseThrow();

    private static final SettingKey READ_TIMEOUT =
            SettingKey.named("engine.readTimeout").orElseThrow();

    @Test
    void every_row_of_the_defaults_has_source_default() {
        SettingsInEffect nothing = SettingsInEffect.of(Settings.defaults());

        assertThat(nothing.sourceOf(MAX_CONCURRENCY)).isEqualTo(SettingSource.DEFAULT);
        assertThat(nothing.rows()).allSatisfy(row ->
                assertThat(row.source()).isEqualTo(SettingSource.DEFAULT));
    }

    @Test
    void a_named_setting_has_its_source_and_its_neighbours_default() {
        SettingsInEffect configured = new SettingsInEffect(
                Settings.from(Map.of("engine.maxConcurrency", "8")),
                Map.of("engine.maxConcurrency", SettingSource.COMMAND_LINE));

        assertThat(configured.sourceOf(MAX_CONCURRENCY)).isEqualTo(SettingSource.COMMAND_LINE);
        assertThat(configured.sourceOf(READ_TIMEOUT))
                .describedAs("its neighbours are still what the code decided")
                .isEqualTo(SettingSource.DEFAULT);
    }

    @Test
    void engine_initial_concurrency_worked_out_is_printed_as_worked_out() {
        SettingKey start = SettingKey.named("engine.initialConcurrency").orElseThrow();
        SettingsInEffect careful = new SettingsInEffect(
                Settings.from(Map.of("engine.maxConcurrency", "1")),
                Map.of("engine.maxConcurrency", SettingSource.COMMAND_LINE,
                        "engine.initialConcurrency", SettingSource.WORKED_OUT));

        assertThat(careful.settings().engine().initialConcurrency()).isEqualTo(1);
        assertThat(careful.sourceOf(start)).isEqualTo(SettingSource.WORKED_OUT);
        assertThat(careful.asAFile()).contains("initialConcurrency: 1")
                .contains("# worked out");
    }

    @Test
    void of_marks_engine_initial_concurrency_default_even_when_it_is_derived() {
        SettingKey start = SettingKey.named("engine.initialConcurrency").orElseThrow();

        assertThat(SettingsInEffect.of(Settings.defaults()).sourceOf(start))
                .isEqualTo(SettingSource.DEFAULT);
        assertThat(SettingsInEffect.of(Settings.from(Map.of("engine.maxConcurrency", "1")))
                .sourceOf(start))
                .describedAs("working out which values were derived needs to know what somebody "
                        + "gave, and this is handed settings rather than what was given - so it "
                        + "says what it knows rather than guessing")
                .isEqualTo(SettingSource.DEFAULT);
    }

    @ParameterizedTest
    @MethodSource("everySetting")
    void every_setting_gets_a_row(SettingKey key) {
        assertThat(SettingsInEffect.of(Settings.defaults()).rows())
                .anySatisfy(row -> assertThat(row.key()).isEqualTo(key));
    }

    @ParameterizedTest
    @MethodSource("everySetting")
    void every_value_a_setting_accepts_is_read_back_as_itself(SettingKey key) {
        for (String awkward : AWKWARD) {
            Settings accepted;
            try {
                accepted = Settings.from(Map.of(key.fullName(), awkward));
            } catch (SettingsException refused) {
                continue;
            }
            SettingsInEffect printed = SettingsInEffect.of(accepted);
            assertThat(Settings.from(readBack(printed)))
                    .describedAs("%s accepted '%s' and then could not read back what it printed:"
                            + "%n%s", key.fullName(), awkward, printed.asAFile())
                    .isEqualTo(accepted);
        }
    }

    private static final List<String> AWKWARD = List.of(
            "0", "1", "-1", "2", "1000000",
            "1e400", "1E+2", "1.50", "0.000001", "1e999999999",
            "9223372036854775807", "9223372036854775808", "-9223372036854775809",
            "true", "false", "TRUE",
            "0s", "1ms", "30s", "5m", "2h", "PT0.0005S", "9223372036854775807h", "PT1M30S",
            "a word", "two\nlines", "a\ttab", "a \"quote\"", "a\\backslash",
            "acontrol", "a\uD800half a pair", "reserved ￾", "an emoji 😀",
            " leading and trailing ", "#hash", "- dash", "yes:", "");

    @Test
    void rows_are_in_printing_order() {
        assertThat(SettingsInEffect.of(Settings.defaults()).rows())
                .extracting(SettingsInEffect.Row::key)
                .containsExactlyElementsOf(SettingKey.all());
    }

    @Test
    void as_a_file_groups_settings_with_meaning_source_and_ways_to_change_them() {
        Map<String, SettingSource> from = new LinkedHashMap<>();
        from.put("engine.maxConcurrency", SettingSource.ENVIRONMENT);
        String printed = new SettingsInEffect(
                Settings.from(Map.of("engine.maxConcurrency", "8")), from).asAFile();

        assertThat(printed)
                .contains("engine:")
                .contains("report:")
                .contains("maxConcurrency: 8")
                .describedAs("the note says which of the four places decided this one")
                .contains("# environment")
                .describedAs("and every setting says what it does, since this file is also the "
                        + "list of what can be changed at all")
                .contains("# " + MAX_CONCURRENCY.meaning())
                .describedAs("with a word on how to change one")
                .contains("--settings")
                .contains("--set engine.maxConcurrency=8")
                .contains("RESTEST_ENGINE_MAX_CONCURRENCY=8");
    }

    @Test
    void as_a_file_quotes_lengths_of_time_and_text_but_not_numbers_or_booleans() {
        String printed = SettingsInEffect.of(Settings.defaults()).asAFile();

        assertThat(printed)
                .contains("readTimeout: \"30s\"")
                .contains("userAgent: \"RESTest/2.0\"")
                .describedAs("and nothing else is, because a number written as text would be "
                        + "read back as text")
                .contains("maxConcurrency: 16")
                .contains("followRedirects: false");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {
            "a \"quoted\" name\\here",
            "two\nlines",
            "a\ttab and a\rreturn",
            "an invisible \u0001 character",
            "trailing space ",
    })
    void engine_user_agent_with_awkward_text_reads_back_exactly(String awkward) {
        Settings odd = Settings.from(Map.of("engine.userAgent", awkward));

        assertThat(readBack(SettingsInEffect.of(odd)).get("engine.userAgent"))
                .describedAs("a line break written as itself would split one setting across two "
                        + "lines, and come back with the break turned into a space")
                .isEqualTo(awkward);
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
            "generation.lowestNumber, 1E+2",
            "generation.roomAboveIt, 1.50",
            "generation.lowestNumber, 0.000001",
            "engine.slowdownFactor, 1.500",
            "engine.readTimeout, 3600s",
            "engine.maxRetainedResponseBytes, 9223372036854775807",
    })
    void a_number_reads_back_with_the_places_it_was_written_to(String key, String typed) {
        Settings asked = Settings.from(Map.of(key, typed));

        assertThat(Settings.from(Map.of(key, readBack(SettingsInEffect.of(asked)).get(key))))
                .describedAs("%s written as %s came back as something else", key, typed)
                .isEqualTo(asked);
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {
            "a\uD800lone half of a pair",
            "one of the two YAML reserves \uFFFE",
            "an emoji \uD83D\uDE00, which is a pair and is fine",
    })
    void engine_user_agent_with_a_letter_yaml_will_not_carry_reads_back_exactly(String awkward) {
        Settings odd = Settings.from(Map.of("engine.userAgent", awkward));

        assertThat(readBack(SettingsInEffect.of(odd)).get("engine.userAgent"))
                .isEqualTo(awkward);
    }

    @ParameterizedTest
    @MethodSource("everySetting")
    void every_default_reads_back_from_the_printed_file(SettingKey key) {
        SettingsInEffect printed = SettingsInEffect.of(Settings.defaults());
        if (Settings.followsOthers(key)) {
            assertThat(printed.asAFile())
                    .describedAs("a setting that follows others is written as a comment, so that "
                            + "a file handed back leaves it to follow them")
                    .contains("  # " + key.name() + ": ");
            assertThat(Settings.from(readBack(printed)).written(key))
                    .isEqualTo(Settings.defaults().written(key));
        } else {
            assertThat(readBack(printed).get(key.fullName()))
                    .isEqualTo(Settings.defaults().written(key));
        }
    }

    @Test
    void only_call_timeout_and_initial_concurrency_are_written_as_comments() {
        String printed = SettingsInEffect.of(Settings.defaults()).asAFile();

        assertThat(SettingKey.all())
                .filteredOn(key -> printed.contains("\n  # " + key.name() + ": "))
                .extracting(SettingKey::fullName)
                .containsExactly("engine.callTimeout", "engine.initialConcurrency");
    }

    @Test
    void a_following_setting_is_written_out_when_it_no_longer_follows() {
        SettingsInEffect given = new SettingsInEffect(
                Settings.from(Map.of("engine.callTimeout", "1m")),
                Map.of("engine.callTimeout", SettingSource.COMMAND_LINE));
        SettingsInEffect builtByAProgram = SettingsInEffect.of(
                Settings.from(Map.of("engine.initialConcurrency", "2")));

        assertThat(readBack(given))
                .describedAs("named outright, so a file handed back keeps it named")
                .containsEntry("engine.callTimeout", "1m");
        assertThat(readBack(builtByAProgram))
                .describedAs("leaving it out would give 4, so leaving it out would lose it")
                .containsEntry("engine.initialConcurrency", "2");
    }

    private static Map<String, String> readBack(SettingsInEffect printed) {
        JsonValue read = YamlText.read(printed.asAFile(), "a printed file");
        Map<String, String> values = new LinkedHashMap<>();
        ((JsonValue.JsonObject) read).members().forEach((group, held) ->
                ((JsonValue.JsonObject) held).members().forEach((key, value) ->
                        values.put(group + "." + key, written(value))));
        return values;
    }

    private static String written(JsonValue value) {
        return switch (value) {
            case JsonValue.JsonString text -> text.value();
            case JsonValue.JsonNumber number -> number.value().toPlainString();
            case JsonValue.JsonBoolean yesOrNo -> String.valueOf(yesOrNo.value());
            default -> throw new AssertionError("a printed file held " + value);
        };
    }
}
