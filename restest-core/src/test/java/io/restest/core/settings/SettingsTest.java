package io.restest.core.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.restest.core.exec.EngineSettings;
import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class SettingsTest {

    static List<SettingKey> everySetting() {
        return SettingKey.all();
    }

    @Nested
    class Defaults {

        @Test
        void defaults_hold_engine_schedule_generation_memory_document_checks_report() {
            Settings settings = Settings.defaults();

            assertThat(settings.engine()).isNotNull();
            assertThat(settings.schedule()).isNotNull();
            assertThat(settings.generation()).isNotNull();
            assertThat(settings.memory()).isNotNull();
            assertThat(settings.document()).isNotNull();
            assertThat(settings.checks()).isNotNull();
            assertThat(settings.report()).isNotNull();
        }

        @Test
        void defaults_turn_every_check_on_and_fail_on_warnings_off() {
            assertThat(Settings.defaults().checks())
                    .isEqualTo(new CheckSettings(true, true, true, true, true, true, true, true,
                            false));
        }

        @Test
        void defaults_show_50_faults_and_10_warnings_on_the_console() {
            assertThat(Settings.defaults().report().faultsShownOnTheConsole()).isEqualTo(50);
            assertThat(Settings.defaults().report().warningsShownOnTheConsole()).isEqualTo(10);
        }

        @Test
        void naming_nothing_gives_the_defaults() {
            assertThat(Settings.from(Map.of())).isEqualTo(Settings.defaults());
        }

        @ParameterizedTest
        @MethodSource("io.restest.core.settings.SettingsTest#everySetting")
        void every_setting_has_a_default(SettingKey key) {
            assertThat(Settings.defaults().written(key))
                    .describedAs("%s has no value to print", key.fullName())
                    .isNotBlank();
        }

        @Test
        void generation_defaults_set_the_chances_of_optional_parts_and_fresh_where_made() {
            GenerationSettings generation = Settings.defaults().generation();

            assertThat(generation.optionalPropertyChance()).isEqualTo(0.8);
            assertThat(generation.optionalBodyChance()).isEqualTo(0.9);
            assertThat(generation.freshWhereMade()).isTrue();
            assertThat(generation.freshWhereMadeChance()).isEqualTo(0.3);
        }
    }

    @Nested
    class Together {

        @Test
        void straggler_timeout_is_call_timeout_plus_straggler_grace() {
            assertThat(Settings.defaults().stragglerTimeout())
                    .describedAs("a minute for the engine, plus the grace")
                    .isEqualTo(Duration.ofSeconds(70));

            Settings shorter = Settings.from(Map.of(
                    "engine.callTimeout", "5s",
                    "schedule.stragglerGrace", "1s"));

            assertThat(shorter.stragglerTimeout()).isEqualTo(Duration.ofSeconds(6));
        }
    }

    @Nested
    class NothingIsUnreachable {

        @Test
        void every_value_of_a_group_is_a_setting() {
            Map<String, List<String>> missing = new LinkedHashMap<>();
            groups().forEach((group, held) -> {
                for (RecordComponent value : held.getRecordComponents()) {
                    if (SettingKey.named(group + "." + value.getName()).isEmpty()) {
                        missing.computeIfAbsent(group, ignored -> new ArrayList<>())
                                .add(value.getName());
                    }
                }
            });
            assertThat(missing)
                    .describedAs("a number inside a group with no key beside it can be changed by "
                            + "nobody, and --print-settings would never mention it")
                    .isEmpty();
        }

        @ParameterizedTest
        @MethodSource("io.restest.core.settings.SettingsTest#everySetting")
        void every_setting_is_a_value_of_a_group(SettingKey key) {
            Class<?> held = groups().get(key.group());
            assertThat(held)
                    .describedAs("%s names a group that does not exist", key.fullName())
                    .isNotNull();
            assertThat(List.of(held.getRecordComponents()))
                    .describedAs("%s is listed as a setting and is not one", key.fullName())
                    .anySatisfy(value -> assertThat(value.getName()).isEqualTo(key.name()));
        }

        private Map<String, Class<?>> groups() {
            Map<String, Class<?>> byName = new LinkedHashMap<>();
            for (RecordComponent group : Settings.class.getRecordComponents()) {
                byName.put(group.getName(), group.getType());
            }
            return byName;
        }
    }

    @Nested
    class ValuesGiven {

        // Setting given -> the one setting worked out from it. Others, such as connectTimeout and
        // maxConcurrency, also move a setting, but not with the values otherThan gives them.
        private static final Map<String, String> WORKED_OUT_FROM = Map.of(
                "engine.readTimeout", "engine.callTimeout",
                "engine.mostRequestsPerMinute", "engine.limitTheRate");

        @Test
        void engine_max_concurrency_given_is_used_and_min_concurrency_and_report_kept() {
            Settings changed = Settings.from(Map.of("engine.maxConcurrency", "32"));

            assertThat(changed.engine().maxConcurrency()).isEqualTo(32);
            assertThat(changed.engine().minConcurrency())
                    .isEqualTo(Settings.defaults().engine().minConcurrency());
            assertThat(changed.report()).isEqualTo(Settings.defaults().report());
        }

        @ParameterizedTest
        @MethodSource("io.restest.core.settings.SettingsTest#everySetting")
        void a_value_given_changes_no_other_setting_except_the_one_worked_out_from_it(
                SettingKey key) throws ReflectiveOperationException {
            Map<String, Object> expected = valuesByName(Settings.defaults());
            Object other = otherThan(expected.get(key.fullName()));
            // Given its default, a setting that ignores what is typed would pass.
            assertThat(other).isNotEqualTo(expected.get(key.fullName()));
            String typed = other instanceof Duration length
                    ? LengthOfTime.written(length)
                    : String.valueOf(other);

            Settings changed = Settings.from(Map.of(key.fullName(), typed));

            Map<String, Object> actual = valuesByName(changed);
            String workedOut = WORKED_OUT_FROM.get(key.fullName());
            if (workedOut != null) {
                Object before = expected.remove(workedOut);
                Object after = actual.remove(workedOut);
                assertThat(after).isNotEqualTo(before);
            }
            expected.put(key.fullName(), other);
            assertThat(actual)
                    .describedAs("every setting once %s is given as '%s'", key.fullName(), typed)
                    .containsExactlyInAnyOrderEntriesOf(expected);
            assertThat(changed.written(key)).isEqualTo(typed);
        }

        @Test
        void from_reads_lengths_of_time_true_in_capitals_text_and_numbers() {
            Settings changed = Settings.from(Map.of(
                    "engine.readTimeout", "2m",
                    "schedule.stragglerGrace", "500ms",
                    "schedule.interruptGrace", "250ms",
                    "engine.followRedirects", "TRUE",
                    "engine.userAgent", "mine/1.0",
                    "engine.slowdownFactor", "1.5",
                    "generation.roomAboveIt", "12345.5"));

            assertThat(changed.engine().readTimeout()).isEqualTo(Duration.ofMinutes(2));
            assertThat(changed.schedule().stragglerGrace()).isEqualTo(Duration.ofMillis(500));
            assertThat(changed.schedule().interruptGrace()).isEqualTo(Duration.ofMillis(250));
            assertThat(changed.engine().followRedirects()).isTrue();
            assertThat(changed.engine().userAgent()).isEqualTo("mine/1.0");
            assertThat(changed.engine().slowdownFactor()).isEqualTo(1.5);
            assertThat(changed.generation().roomAboveIt().doubleValue()).isEqualTo(12345.5);
        }

        @Test
        void call_timeout_is_twice_the_longest_other_timeout_by_default() {
            assertThat(Settings.from(Map.of()).engine().callTimeout())
                    .isEqualTo(Settings.defaults().engine().callTimeout())
                    .isEqualTo(Duration.ofSeconds(60));
            assertThat(Settings.from(Map.of("engine.readTimeout", "2m")).engine().callTimeout())
                    .isEqualTo(Duration.ofMinutes(4));
            assertThat(Settings.from(Map.of("engine.connectTimeout", "45s")).engine()
                    .callTimeout())
                    .describedAs("the longest of the three, whichever it is")
                    .isEqualTo(Duration.ofSeconds(90));
        }

        @Test
        void a_short_call_timeout_shrinks_the_other_timeouts_to_fit() {
            EngineSettings quick = Settings.from(Map.of("engine.callTimeout", "5s")).engine();

            assertThat(quick.callTimeout()).isEqualTo(Duration.ofSeconds(5));
            assertThat(quick.readTimeout()).isEqualTo(Duration.ofSeconds(5));
            assertThat(quick.connectTimeout()).isEqualTo(Duration.ofSeconds(5));
            assertThat(quick.writeTimeout()).isEqualTo(Duration.ofSeconds(5));
            assertThat(Settings.from(Map.of("engine.callTimeout", "20s")).engine()
                    .connectTimeout())
                    .describedAs("a wait that already fits is left as it is")
                    .isEqualTo(Duration.ofSeconds(10));
        }

        @Test
        void a_call_timeout_of_zero_is_refused_naming_call_timeout() {
            assertThatThrownBy(() -> Settings.from(Map.of("engine.callTimeout", "0s")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageContaining("callTimeout must be greater than zero");
        }

        @Test
        void a_timeout_past_longest_wait_is_refused_and_call_timeout_capped_at_it() {
            assertThat(Settings.from(Map.of("engine.readTimeout", "300h")).engine().callTimeout())
                    .describedAs("twice 300 hours is more than the engine can count")
                    .isEqualTo(EngineSettings.LONGEST_WAIT);
            assertThatThrownBy(() -> Settings.from(Map.of("engine.callTimeout", "1000h")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageContaining("callTimeout (1000h) is longer than the HTTP engine can "
                            + "wait");
            assertThatThrownBy(() -> Settings.from(Map.of("engine.readTimeout", "1000h")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageContaining("readTimeout (1000h) is longer than the HTTP engine can "
                            + "wait");
        }

        @Test
        void a_read_timeout_longer_than_a_given_call_timeout_is_refused() {
            assertThatThrownBy(() -> Settings.from(Map.of("engine.callTimeout", "1m",
                    "engine.readTimeout", "2m")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageContaining("readTimeout (2m) is longer than callTimeout (1m)");
        }

        @Test
        void engine_max_concurrency_1_is_without_concurrency() {
            Settings careful = Settings.from(Map.of("engine.maxConcurrency", "1"));

            assertThat(careful.engine())
                    .describedAs("where the engine starts is where to begin inside the range, so "
                            + "moving the range moves it too")
                    .isEqualTo(Settings.defaults().engine().withoutConcurrency());
        }

        @Test
        void raising_min_concurrency_raises_initial_concurrency() {
            Settings busy = Settings.from(Map.of(
                    "engine.minConcurrency", "8",
                    "engine.maxConcurrency", "32"));

            assertThat(busy.engine().initialConcurrency()).isEqualTo(8);
        }

        @Test
        void an_initial_concurrency_given_outside_the_range_is_refused() {
            assertThatThrownBy(() -> Settings.from(Map.of(
                    "engine.maxConcurrency", "4",
                    "engine.initialConcurrency", "9")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageContaining("initialConcurrency (9)")
                    .hasMessageContaining("1 to 4");
        }

        @Test
        void most_requests_per_minute_turns_limit_the_rate_on_unless_given_false() {
            Settings promised = Settings.from(Map.of("engine.mostRequestsPerMinute", "300"));

            assertThat(promised.engine().limitTheRate()).isTrue();
            assertThat(promised.engine().timeBetweenRequests()).contains(Duration.ofMillis(200));

            Settings notNow = Settings.from(Map.of(
                    "engine.mostRequestsPerMinute", "300",
                    "engine.limitTheRate", "false"));

            assertThat(notNow.engine().limitTheRate()).isFalse();
            assertThat(notNow.engine().mostRequestsPerMinute()).isEqualTo(300);
        }

        @Test
        void limit_the_rate_alone_sets_100_ms_between_requests() {
            Settings limited = Settings.from(Map.of("engine.limitTheRate", "true"));

            assertThat(limited.engine().timeBetweenRequests()).contains(Duration.ofMillis(100));
        }

        @ParameterizedTest
        @ValueSource(strings = {"0", "-5"})
        void most_requests_per_minute_below_one_is_refused_pointing_at_limit_the_rate(String said) {
            assertThatThrownBy(() -> Settings.from(Map.of("engine.mostRequestsPerMinute", said)))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageStartingWith("engine: ")
                    .hasMessageContaining("limitTheRate=false");
        }

        @ParameterizedTest
        @ValueSource(strings = {"1.5", "ten", "99999999999"})
        void most_requests_per_minute_refuses_what_is_not_a_whole_number_it_can_hold(String said) {
            assertThatThrownBy(() -> Settings.from(Map.of("engine.mostRequestsPerMinute", said)))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageContaining("engine.mostRequestsPerMinute");
        }

        @Test
        void values_are_checked_together_whatever_order_they_are_given_in() {
            Map<String, String> raised = new LinkedHashMap<>();
            raised.put("engine.minConcurrency", "8");
            raised.put("engine.initialConcurrency", "8");
            raised.put("engine.maxConcurrency", "32");

            assertThat(Settings.from(raised).engine().minConcurrency()).isEqualTo(8);

            Map<String, String> otherWayRound = new LinkedHashMap<>();
            otherWayRound.put("engine.maxConcurrency", "32");
            otherWayRound.put("engine.initialConcurrency", "8");
            otherWayRound.put("engine.minConcurrency", "8");

            assertThat(Settings.from(otherWayRound)).isEqualTo(Settings.from(raised));
        }

        @Test
        void fresh_where_made_and_its_chance_are_read_and_written() {
            Settings changed = Settings.from(Map.of(
                    "generation.freshWhereMade", "false",
                    "generation.freshWhereMadeChance", "0.75"));

            assertThat(changed.generation().freshWhereMade()).isFalse();
            assertThat(changed.generation().freshWhereMadeChance()).isEqualTo(0.75);
            assertThat(changed.written(SettingKey.named("generation.freshWhereMade")
                    .orElseThrow())).isEqualTo("false");
            assertThat(changed.written(SettingKey.named("generation.freshWhereMadeChance")
                    .orElseThrow())).isEqualTo("0.75");
        }

        private static Object otherThan(Object value) {
            return switch (value) {
                case Boolean yesOrNo -> !yesOrNo;
                case Integer number -> number + 1;
                case Long number -> number + 1;
                // Half way to 1 keeps a chance at most 1, and the slowdown factor above 1.
                case Double number -> (number + 1) / 2;
                case BigDecimal number -> number.add(BigDecimal.ONE);
                case Duration length -> length.plusMillis(1);
                case String text -> text + "x";
                default -> throw new AssertionError("no other value known for " + value);
            };
        }

        private static Map<String, Object> valuesByName(Settings settings)
                throws ReflectiveOperationException {
            Map<String, Object> values = new LinkedHashMap<>();
            for (RecordComponent group : Settings.class.getRecordComponents()) {
                Object held = group.getAccessor().invoke(settings);
                for (RecordComponent value : group.getType().getRecordComponents()) {
                    values.put(group.getName() + "." + value.getName(),
                            value.getAccessor().invoke(held));
                }
            }
            return values;
        }
    }

    @Nested
    class ChecksGiven {

        @ParameterizedTest
        @CsvSource({
                "checks.internalServerError, false, true, true, true, true, true, true, true",
                "checks.otherServerError, true, false, true, true, true, true, true, true",
                "checks.replyOffSchema, true, true, false, true, true, true, true, true",
                "checks.notImplemented, true, true, true, false, true, true, true, true",
                "checks.invalidDataAccepted, true, true, true, true, false, true, true, true",
                "checks.noReplyInTime, true, true, true, true, true, false, true, true",
                "checks.undeclaredStatusCode, true, true, true, true, true, true, false, true",
                "checks.undeclaredContentType, true, true, true, true, true, true, true, false"})
        void one_check_is_switched_off_alone(String key, boolean internalServerError,
                boolean otherServerError, boolean replyOffSchema, boolean notImplemented,
                boolean invalidDataAccepted, boolean noReplyInTime, boolean undeclaredStatusCode,
                boolean undeclaredContentType) {
            Settings changed = Settings.from(Map.of(key, "false"));

            assertThat(changed.checks()).isEqualTo(new CheckSettings(internalServerError,
                    otherServerError, replyOffSchema, notImplemented, invalidDataAccepted,
                    noReplyInTime, undeclaredStatusCode, undeclaredContentType, false));
            assertThat(changed.written(SettingKey.named(key).orElseThrow())).isEqualTo("false");
        }

        @Test
        void checks_fail_on_warnings_is_switched_on_alone() {
            Settings changed = Settings.from(Map.of("checks.failOnWarnings", "true"));

            assertThat(changed.checks()).isEqualTo(new CheckSettings(true, true, true, true, true,
                    true, true, true, true));
            assertThat(changed.written(SettingKey.named("checks.failOnWarnings").orElseThrow()))
                    .isEqualTo("true");
        }

        @Test
        void fail_on_warnings_takes_only_true_or_false() {
            assertThatThrownBy(() -> Settings.from(Map.of("checks.failOnWarnings", "maybe")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageContaining("checks.failOnWarnings takes true or false");
        }
    }

    @Nested
    class Refusals {

        @ParameterizedTest
        @ValueSource(strings = {"-0.1", "1.5"})
        void a_fresh_where_made_chance_outside_0_to_1_is_refused(String said) {
            assertThatThrownBy(() -> Settings.from(Map.of("generation.freshWhereMadeChance", said)))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageStartingWith("generation: freshWhereMadeChance")
                    .hasMessageContaining("between 0 and 1");
        }

        @Test
        void a_misspelt_setting_is_refused_naming_the_nearest() {
            assertThatThrownBy(() -> Settings.from(Map.of("engine.maxConcurrancy", "8")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageContaining("there is no setting called 'engine.maxConcurrancy'")
                    .hasMessageContaining("engine.maxConcurrency");
        }

        @Test
        void a_setting_with_no_nearest_is_refused_pointing_at_print_settings() {
            assertThatThrownBy(() -> Settings.from(Map.of("engine.threads", "8")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageContaining("there is no setting called 'engine.threads'")
                    .hasMessageContaining("--print-settings");
        }

        @ParameterizedTest
        @ValueSource(strings = {"eight", "8.5", "", " ", "0x8"})
        void a_value_of_the_wrong_kind_is_refused_naming_the_kind(String said) {
            assertThatThrownBy(() -> Settings.from(Map.of("engine.maxConcurrency", said)))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageContaining("engine.maxConcurrency takes a whole number");
        }

        @Test
        void each_setting_kind_refuses_a_value_in_its_own_words() {
            assertThatThrownBy(() -> Settings.from(Map.of("report.mostBodyBytesKept", "lots")))
                    .hasMessageContaining("takes a whole number");
            assertThatThrownBy(() -> Settings.from(Map.of("engine.slowdownFactor", "quite a bit")))
                    .hasMessageContaining("takes a number");
            assertThatThrownBy(() -> Settings.from(Map.of("engine.followRedirects", "yes")))
                    .hasMessageContaining("takes true or false");
            assertThatThrownBy(() -> Settings.from(Map.of("engine.readTimeout", "a while")))
                    .hasMessageContaining("is not a length of time");
        }

        @Test
        void a_value_outside_its_range_is_refused_naming_its_group() {
            assertThatThrownBy(() -> Settings.from(Map.of("engine.maxConcurrency", "0")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageStartingWith("engine: ")
                    .hasMessageContaining("below minConcurrency");

            assertThatThrownBy(() -> Settings.from(Map.of("engine.userAgent", "  ")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageStartingWith("engine: ")
                    .hasMessageContaining("User-Agent");

            assertThatThrownBy(() -> Settings.from(Map.of("generation.optionalNestingDepth", "0")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageStartingWith("generation: ")
                    .hasMessageContaining("at least 1");

            assertThatThrownBy(() -> Settings.from(Map.of("memory.mostNames", "-1")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageStartingWith("memory: ")
                    .hasMessageContaining("cannot be negative");

            assertThatThrownBy(() -> Settings.from(Map.of("document.fetchTimeout", "0s")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageStartingWith("document: ")
                    .hasMessageContaining("greater than zero");

            assertThatThrownBy(() -> Settings.from(Map.of("report.writeUpsInTotal", "-1")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageStartingWith("report: ")
                    .hasMessageContaining("cannot be negative");

            // Not a limit on what is quoted, so not one that zero turns off: a run always has some
            // time, and cutting it into no stretches at all shows nothing.
            assertThatThrownBy(() -> Settings.from(Map.of("report.timelineIntervals", "0")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageStartingWith("report: ")
                    .hasMessageContaining("at least 1");
            // A few zeros too many would fill the report, and the memory, with empty slices.
            assertThatThrownBy(() -> Settings.from(Map.of("report.timelineIntervals", "10001")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageStartingWith("report: ")
                    .hasMessageContaining("at most 10000");
            assertThat(Settings.from(Map.of("report.timelineIntervals", "10000")).report()
                    .timelineIntervals()).isEqualTo(10_000);

            assertThatThrownBy(() -> Settings.from(Map.of("schedule.workAheadFactor", "0")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageStartingWith("schedule: ")
                    .hasMessageContaining("at least 1");

            assertThatThrownBy(() -> new ScheduleSettings(2, 1_000, Duration.ofSeconds(10),
                    Duration.ofSeconds(2), true, Duration.ofSeconds(-1), false, 1_000,
                    Duration.ofSeconds(5), Duration.ofSeconds(1), true, true, Duration.ofSeconds(1),
                    Duration.ofSeconds(60)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("openingLapPatience cannot be negative");
            assertThatThrownBy(() -> new ScheduleSettings(2, 1_000, Duration.ofSeconds(10),
                    Duration.ofSeconds(-1), true, Duration.ofSeconds(2), false, 1_000,
                    Duration.ofSeconds(5), Duration.ofSeconds(1), true, true, Duration.ofSeconds(1),
                    Duration.ofSeconds(60)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("interruptGrace cannot be negative");
            assertThatThrownBy(() -> Settings.from(Map.of("schedule.requestsBeforeStopping", "0")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageStartingWith("schedule: ")
                    .hasMessageContaining("at least 1");
            assertThatThrownBy(() -> new ScheduleSettings(2, 1_000, Duration.ofSeconds(10),
                    Duration.ofSeconds(2), true, Duration.ofSeconds(2), true, 10,
                    Duration.ofSeconds(-1), Duration.ofSeconds(1), true, true, Duration.ofSeconds(1),
                    Duration.ofSeconds(60)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("interruptWritingGrace cannot be negative");
            assertThatThrownBy(() -> Settings.from(Map.of("schedule.firstGuessedWait", "0s")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageStartingWith("schedule: ")
                    .hasMessageContaining("firstGuessedWait must be longer than no time at all");
            assertThatThrownBy(() -> Settings.from(Map.of("schedule.firstGuessedWait", "2m")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageContaining("longestGuessedWait (PT1M) is shorter than "
                            + "firstGuessedWait (PT2M)");
            assertThat(Settings.from(Map.of("schedule.firstGuessedWait", "2m",
                    "schedule.longestGuessedWait", "2m")).schedule().longestGuessedWait())
                    .isEqualTo(Duration.ofMinutes(2));
        }

        @Test
        void a_value_too_large_or_too_fine_to_hold_is_refused() {
            assertThatThrownBy(() -> Settings.from(Map.of("engine.slowdownFactor", "1e400")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageContaining("written down");

            assertThatThrownBy(() -> Settings.from(
                    Map.of("engine.readTimeout", "9223372036854775807")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageContaining("longer than any length of time");

            assertThatThrownBy(() -> Settings.from(
                    Map.of("engine.readTimeout", "9223372036854775807h")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageContaining("longer than any length of time");

            assertThatThrownBy(() -> Settings.from(
                    Map.of("generation.lowestNumber", "1e999999999")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageContaining("characters to write down");

            assertThatThrownBy(() -> Settings.from(Map.of("engine.readTimeout", "PT0.0005S")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageContaining("finer than a millisecond");
        }

        @Test
        void two_values_that_disagree_are_refused_naming_both() {
            assertThatThrownBy(() -> Settings.from(Map.of(
                    "generation.usualLongestString", "500",
                    "generation.longestString", "100")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageContaining("longestString (100)")
                    .hasMessageContaining("usualLongestString (500)");
        }

        @ParameterizedTest
        @CsvSource({
                "engine.maxConcurrency, schedule.openingLap",
                "schedule.openingLap, generation.mostItems",
                "generation.mostItems, mutation.violations",
                "mutation.violations, sequences.safeGet",
                "sequences.safeGet, memory.mostNames",
                "memory.mostNames, document.fetchTimeout",
                "document.fetchTimeout, checks.notImplemented",
                "checks.notImplemented, report.html"})
        void the_wrong_value_of_the_earlier_group_is_refused(String earlier, String later) {
            LinkedHashMap<String, String> typed = new LinkedHashMap<>();
            typed.put(earlier, "wrong");
            typed.put(later, "wrong");

            assertThatThrownBy(() -> Settings.from(typed))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageStartingWith(earlier);
            assertThatThrownBy(() -> Settings.from(typed.reversed()))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageStartingWith(earlier);
        }
    }

    @Nested
    class Written {

        @ParameterizedTest
        @MethodSource("io.restest.core.settings.SettingsTest#everySetting")
        void every_default_written_out_reads_back_as_itself(SettingKey key) {
            String written = Settings.defaults().written(key);
            // Naming a rate is how a rate is promised, so it limits the rate even at the value it
            // already had; the switch, named beside it, is how that is undone.
            Settings expected = key.fullName().equals("engine.mostRequestsPerMinute")
                    ? Settings.defaults().withEngine(Settings.defaults().engine()
                            .withMostRequestsPerMinute(Integer.parseInt(written)))
                    : Settings.defaults();

            assertThat(Settings.from(Map.of(key.fullName(), written)))
                    .describedAs("%s printed as '%s' did not read back as itself",
                            key.fullName(), written)
                    .isEqualTo(expected);
        }

        @Test
        void written_gives_a_small_number_without_an_exponent() {
            Settings small = Settings.from(Map.of("generation.optionalPropertyChance", "0.0001"));

            assertThat(small.written(SettingKey.named("generation.optionalPropertyChance")
                    .orElseThrow())).isEqualTo("0.0001");
        }

    }

    @Nested
    class Replacing {

        @Test
        void each_group_can_be_replaced() {
            Settings from = Settings.defaults();

            assertThat(from.withEngine(from.engine().withoutConcurrency()).engine()
                    .maxConcurrency()).isEqualTo(1);
            assertThat(from.withSchedule(new ScheduleSettings(3, 10, Duration.ofSeconds(1),
                    Duration.ofSeconds(2), true, Duration.ofSeconds(2), false, 1_000,
                    Duration.ofSeconds(5), Duration.ofSeconds(1), true, true, Duration.ofSeconds(1),
                    Duration.ofSeconds(60)))
                    .schedule().workAheadFactor()).isEqualTo(3);
            assertThat(from.withGeneration(GenerationSettings.defaults()).generation())
                    .isEqualTo(GenerationSettings.defaults());
            assertThat(from.withMutation(from.mutation().withNothingChanged()).mutation()
                    .violations()).isFalse();
            assertThat(from.withMutation(from.mutation().withNothingChanged()).generation())
                    .isEqualTo(from.generation());
            assertThat(from.withSequences(SequenceSettings.noneSent()).sequences().anyOn())
                    .isFalse();
            assertThat(from.withSequences(SequenceSettings.noneSent()).mutation())
                    .isEqualTo(from.mutation());
            assertThat(from.withMemory(new MemorySettings(0, 0, 0, 0, 0, false, false, false,
                    false, false)).memory().mostNames()).isZero();
            assertThat(from.withDocument(new DocumentSettings(Duration.ofSeconds(1), 10))
                    .document().mostBytesRead()).isEqualTo(10);
            assertThat(from.withReport(new ReportSettings(0, 0, 0, 0, 0, 0, 0, 0, 1, true)).report()
                    .writeUpsInTotal()).isZero();
            assertThat(from.withReport(from.report()))
                    .describedAs("replacing a group with itself changes nothing at all")
                    .isEqualTo(from);
        }
    }
}
