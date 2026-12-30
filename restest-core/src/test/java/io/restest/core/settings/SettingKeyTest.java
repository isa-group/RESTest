package io.restest.core.settings;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

class SettingKeyTest {

    static List<SettingKey> everySetting() {
        return SettingKey.all();
    }

    @Test
    void every_group_has_a_setting() {
        assertThat(SettingKey.all()).isNotEmpty();
        assertThat(SettingKey.groups()).isNotEmpty();
        assertThat(SettingKey.all()).extracting(SettingKey::group)
                .containsAll(SettingKey.groups());
    }

    @Test
    void every_setting_is_in_a_printed_group() {
        assertThat(SettingKey.all()).allSatisfy(key ->
                assertThat(SettingKey.groups())
                        .describedAs("%s is in a group --print-settings never writes out",
                                key.fullName())
                        .contains(key.group()));
    }

    @ParameterizedTest
    @MethodSource("everySetting")
    void every_setting_is_found_by_its_full_name(SettingKey key) {
        assertThat(SettingKey.named(key.fullName())).contains(key);
    }

    @ParameterizedTest
    @MethodSource("everySetting")
    void every_setting_has_a_meaning_of_more_than_three_words(SettingKey key) {
        assertThat(key.meaning()).isNotBlank();
        assertThat(key.meaning().split(" ").length)
                .describedAs("%s explains itself in one line, not in one word", key.fullName())
                .isGreaterThan(3);
    }

    @ParameterizedTest
    @CsvSource({
            "engine.maxConcurrency, RESTEST_ENGINE_MAX_CONCURRENCY",
            "engine.userAgent, RESTEST_ENGINE_USER_AGENT",
            "memory.asDeepAsAReplyIsRead, RESTEST_MEMORY_AS_DEEP_AS_A_REPLY_IS_READ",
            "report.writeUpsInTotal, RESTEST_REPORT_WRITE_UPS_IN_TOTAL",
            "document.mostBytesRead, RESTEST_DOCUMENT_MOST_BYTES_READ",
    })
    void the_environment_name_is_restest_then_the_full_name_in_upper_snake_case(String fullName, String expected) {
        assertThat(SettingKey.named(fullName)).get()
                .extracting(SettingKey::environmentName)
                .isEqualTo(expected);
    }

    @ParameterizedTest
    @MethodSource("everySetting")
    void environment_names_are_distinct(SettingKey key) {
        assertThat(SettingKey.all().stream()
                .filter(other -> other.environmentName().equals(key.environmentName()))
                .toList())
                .describedAs("%s shares its environment name with another setting",
                        key.fullName())
                .hasSize(1);
    }

    @ParameterizedTest
    @MethodSource("everySetting")
    void every_environment_name_is_the_prefix_then_capitals_digits_or_underscores(SettingKey key) {
        assertThat(key.environmentName())
                .startsWith(SettingKey.ENVIRONMENT_PREFIX)
                .isEqualTo(key.environmentName().toUpperCase(Locale.ROOT))
                .matches("[A-Z0-9_]+");
    }

    @Test
    void nearest_to_a_misspelt_name_is_the_setting_it_most_looks_like() {
        assertThat(SettingKey.nearestTo("engine.maxConcurrancy")).get()
                .extracting(SettingKey::fullName).isEqualTo("engine.maxConcurrency");
        assertThat(SettingKey.nearestTo("engine.maxconcurrency")).get()
                .extracting(SettingKey::fullName).isEqualTo("engine.maxConcurrency");
        assertThat(SettingKey.nearestTo("report.writeUpsInTotals")).get()
                .extracting(SettingKey::fullName).isEqualTo("report.writeUpsInTotal");
    }

    @Test
    void nearest_to_a_name_close_to_no_setting_is_empty() {
        assertThat(SettingKey.nearestTo("engine.threads")).isEmpty();
        assertThat(SettingKey.nearestTo("")).isEmpty();
        assertThat(SettingKey.nearestTo(null)).isEmpty();
        assertThat(SettingKey.nearestTo("what.on.earth.is.this")).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("everySetting")
    void nearest_to_the_full_name_of_a_setting_is_that_setting(SettingKey key) {
        assertThat(SettingKey.nearestTo(key.fullName())).contains(key);
    }

    @Test
    void an_unknown_name_is_not_a_setting() {
        assertThat(SettingKey.named("engine.somethingElse")).isEmpty();
        assertThat(SettingKey.named("")).isEmpty();
    }
}
