/*
 * Copyright 2026 ISA Research Group, Universidad de Sevilla.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Every number somebody decided about how RESTest behaves, gathered into one value a run is handed.
 *
 * <p>Three promises are checked here, and they are the ones everything built on settings depends
 * on. A name that is not a setting is refused rather than ignored; a value that could not be used
 * is refused with the reason; and the order values were typed in never decides whether they are
 * accepted.
 */
class SettingsTest {

    static List<SettingKey> everySetting() {
        return SettingKey.all();
    }

    @Nested
    @DisplayName("what a run does when nobody has said otherwise")
    class Defaults {

        @Test
        @DisplayName("there is a usable answer for every group without anybody configuring one")
        void every_group_has_defaults() {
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
        @DisplayName("every check is made unless somebody switches it off, and only errors fail "
                + "the run")
        void every_check_is_on_by_default() {
            assertThat(Settings.defaults().checks())
                    .isEqualTo(new CheckSettings(true, true, true, true, true, true, true, true,
                            false));
        }

        @Test
        @DisplayName("ten of the faults on the screen may be warnings, and the rest are kept for "
                + "errors")
        void ten_warnings_on_the_screen() {
            assertThat(Settings.defaults().report().faultsShownOnTheConsole()).isEqualTo(50);
            assertThat(Settings.defaults().report().warningsShownOnTheConsole()).isEqualTo(10);
        }

        @Test
        @DisplayName("naming nothing is the same as naming nothing in particular")
        void naming_nothing_gives_the_defaults() {
            assertThat(Settings.from(Map.of())).isEqualTo(Settings.defaults());
        }

        @ParameterizedTest
        @MethodSource("io.restest.core.settings.SettingsTest#everySetting")
        @DisplayName("every setting has a value, and it is the one the code decided")
        void every_setting_has_a_default(SettingKey key) {
            assertThat(Settings.defaults().written(key))
                    .describedAs("%s has no value to print", key.fullName())
                    .isNotBlank();
        }

        @Test
        @DisplayName("an optional property goes in eight times in ten and an optional body nine, "
                + "and a body that makes something is filled afresh three times in ten")
        void what_a_body_carries_by_default() {
            GenerationSettings generation = Settings.defaults().generation();

            assertThat(generation.optionalPropertyChance()).isEqualTo(0.8);
            assertThat(generation.optionalBodyChance()).isEqualTo(0.9);
            assertThat(generation.freshWhereMade()).isTrue();
            assertThat(generation.freshWhereMadeChance()).isEqualTo(0.3);
        }
    }

    @Nested
    @DisplayName("what the settings say together")
    class Together {

        @Test
        @DisplayName("the wait for stragglers outlasts the engine's own timeout for one request, "
                + "so a reply the engine would still turn into an answer is not left behind")
        void the_wait_for_stragglers_outlasts_the_call_timeout() {
            assertThat(Settings.defaults().howLongToWaitForStragglers())
                    .describedAs("a minute for the engine, plus the grace")
                    .isEqualTo(Duration.ofSeconds(70));

            Settings shorter = Settings.from(Map.of(
                    "engine.callTimeout", "5s",
                    "schedule.stragglerGrace", "1s"));

            assertThat(shorter.howLongToWaitForStragglers()).isEqualTo(Duration.ofSeconds(6));
        }
    }

    @Nested
    @DisplayName("the list of settings and the settings themselves agree")
    class NothingIsUnreachable {

        /**
         * Every value inside every group is reachable by a name somebody can type.
         *
         * <p>This is the test that stops the list of settings drifting away from the settings. A
         * number added to a group without a key beside it would be configurable by nobody and
         * invisible to {@code --print-settings}, and nothing else in the build would notice.
         */
        @Test
        @DisplayName("every value inside every group has a name somebody can type")
        void every_value_has_a_key() {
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
        @DisplayName("and every name somebody can type is a value inside a group")
        void every_key_is_a_value(SettingKey key) {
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
    @DisplayName("values somebody named")
    class ValuesGiven {

        // Setting given -> the one setting worked out from it. Others, such as connectTimeout and
        // maxConcurrency, also move a setting, but not with the values otherThan gives them.
        private static final Map<String, String> WORKED_OUT_FROM = Map.of(
                "engine.readTimeout", "engine.callTimeout",
                "engine.mostRequestsPerMinute", "engine.limitTheRate");

        @Test
        @DisplayName("a value given is the value used, and everything else is left alone")
        void one_value_changes_one_thing() {
            Settings changed = Settings.from(Map.of("engine.maxConcurrency", "32"));

            assertThat(changed.engine().maxConcurrency()).isEqualTo(32);
            assertThat(changed.engine().minConcurrency())
                    .isEqualTo(Settings.defaults().engine().minConcurrency());
            assertThat(changed.report()).isEqualTo(Settings.defaults().report());
        }

        @ParameterizedTest
        @MethodSource("io.restest.core.settings.SettingsTest#everySetting")
        @DisplayName("a value given to a setting is the one it has and the one written back, and "
                + "no other setting changes, except the one worked out from it")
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
        @DisplayName("a length of time is read in the spelling people write, and a yes-or-no in "
                + "either case")
        void kinds_are_read_as_they_are_written() {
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
        @DisplayName("a whole request is given twice the longest wait inside it unless somebody "
                + "says otherwise, so raising the read timeout for a slow API works as typed")
        void the_whole_request_follows_the_waits_inside_it() {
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
        @DisplayName("and a shorter whole request is one line too: the waits nobody named shrink to "
                + "fit inside it")
        void a_short_whole_request_is_one_line() {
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
        @DisplayName("a whole request of no time at all is refused in its own name, not in the name "
                + "of a wait nobody typed")
        void a_whole_request_of_no_time_names_itself() {
            assertThatThrownBy(() -> Settings.from(Map.of("engine.callTimeout", "0s")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageContaining("callTimeout must be greater than zero");
        }

        @Test
        @DisplayName("a wait the HTTP engine cannot count to is refused, and twice a long wait stops "
                + "at the longest the engine can wait")
        void waits_stay_within_what_the_engine_can_hold() {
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
        @DisplayName("but a wait named outright that is longer than a whole request named outright "
                + "is refused, naming both")
        void a_wait_that_cannot_fit_is_refused() {
            assertThatThrownBy(() -> Settings.from(Map.of("engine.callTimeout", "1m",
                    "engine.readTimeout", "2m")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageContaining("readTimeout (2m) is longer than callTimeout (1m)");
        }

        @Test
        @DisplayName("one request at a time is one line, which is the simplest thing anybody will "
                + "ask these settings for")
        void one_request_at_a_time() {
            Settings careful = Settings.from(Map.of("engine.maxConcurrency", "1"));

            assertThat(careful.engine())
                    .describedAs("where the engine starts is where to begin inside the range, so "
                            + "moving the range moves it too")
                    .isEqualTo(Settings.defaults().engine().withoutConcurrency());
        }

        @Test
        @DisplayName("raising the fewest requests in flight moves the starting number up with it")
        void raising_the_floor_moves_the_start() {
            Settings busy = Settings.from(Map.of(
                    "engine.minConcurrency", "8",
                    "engine.maxConcurrency", "32"));

            assertThat(busy.engine().initialConcurrency()).isEqualTo(8);
        }

        @Test
        @DisplayName("a starting number named outright is still refused when it lies outside the "
                + "range, because that is a value somebody stated rather than one worked out")
        void a_start_named_outright_is_still_checked() {
            assertThatThrownBy(() -> Settings.from(Map.of(
                    "engine.maxConcurrency", "4",
                    "engine.initialConcurrency", "9")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageContaining("initialConcurrency (9)")
                    .hasMessageContaining("1 to 4");
        }

        @Test
        @DisplayName("a rate is promised in one line: naming the most requests a minute limits the "
                + "rate, unless the switch is named as well and says not to")
        void naming_a_rate_limits_it() {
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
        @DisplayName("the switch alone keeps to ten requests a second")
        void the_switch_alone_keeps_to_ten_a_second() {
            Settings limited = Settings.from(Map.of("engine.limitTheRate", "true"));

            assertThat(limited.engine().timeBetweenRequests()).contains(Duration.ofMillis(100));
        }

        @ParameterizedTest
        @ValueSource(strings = {"0", "-5"})
        @DisplayName("a rate of no requests is refused, saying that the switch is how the rate is "
                + "left alone")
        void a_rate_of_nothing_is_refused(String said) {
            assertThatThrownBy(() -> Settings.from(Map.of("engine.mostRequestsPerMinute", said)))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageStartingWith("engine: ")
                    .hasMessageContaining("limitTheRate=false");
        }

        @ParameterizedTest
        @ValueSource(strings = {"1.5", "ten", "99999999999"})
        @DisplayName("a rate a minute is a whole number a machine can hold")
        void a_rate_is_a_whole_number(String said) {
            assertThatThrownBy(() -> Settings.from(Map.of("engine.mostRequestsPerMinute", said)))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageContaining("engine.mostRequestsPerMinute");
        }

        /**
         * The reason every value is applied before any of them is checked.
         *
         * <p>Raising the fewest requests in flight above the current most is refused on its own and
         * fine alongside a new most. Applied one at a time, whether these three were accepted would
         * depend on the order they happened to be read in - which changes between a file, the
         * environment and the command line.
         */
        @Test
        @DisplayName("values are checked against one another only once all of them are in")
        void the_order_they_were_typed_in_does_not_decide() {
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
        @DisplayName("filling a body that makes something afresh is switched off in one line, and "
                + "how often is a number of its own")
        void fresh_where_made_is_read() {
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
    @DisplayName("a check switched off")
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
        @DisplayName("is switched off in one line, and the other checks stay on")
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
        @DisplayName("warnings are made to fail the run in one line, and every check stays on")
        void warnings_fail_the_run_when_asked() {
            Settings changed = Settings.from(Map.of("checks.failOnWarnings", "true"));

            assertThat(changed.checks()).isEqualTo(new CheckSettings(true, true, true, true, true,
                    true, true, true, true));
            assertThat(changed.written(SettingKey.named("checks.failOnWarnings").orElseThrow()))
                    .isEqualTo("true");
        }

        @Test
        @DisplayName("and nothing but true or false is taken for it")
        void warnings_fail_only_on_true_or_false() {
            assertThatThrownBy(() -> Settings.from(Map.of("checks.failOnWarnings", "maybe")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageContaining("checks.failOnWarnings takes true or false");
        }
    }

    @Nested
    @DisplayName("what is refused")
    class Refusals {

        @ParameterizedTest
        @ValueSource(strings = {"-0.1", "1.5"})
        @DisplayName("how often a body is filled afresh is a share, so one below 0 or above 1 is "
                + "refused, naming it")
        void a_chance_outside_a_share(String said) {
            assertThatThrownBy(() -> Settings.from(Map.of("generation.freshWhereMadeChance", said)))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageStartingWith("generation: freshWhereMadeChance")
                    .hasMessageContaining("between 0 and 1");
        }

        @Test
        @DisplayName("a name that is not a setting is refused, with the one it most looks like")
        void a_misspelt_name_names_the_real_one() {
            assertThatThrownBy(() -> Settings.from(Map.of("engine.maxConcurrancy", "8")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageContaining("there is no setting called 'engine.maxConcurrancy'")
                    .hasMessageContaining("engine.maxConcurrency");
        }

        @Test
        @DisplayName("a name nothing looks like is refused with where the real ones are listed")
        void an_unrecognisable_name_points_at_the_list() {
            assertThatThrownBy(() -> Settings.from(Map.of("engine.threads", "8")))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageContaining("there is no setting called 'engine.threads'")
                    .hasMessageContaining("--print-settings");
        }

        @ParameterizedTest
        @ValueSource(strings = {"eight", "8.5", "", " ", "0x8"})
        @DisplayName("a value of the wrong kind is refused, and the refusal says which kind it "
                + "wanted")
        void a_value_of_the_wrong_kind(String said) {
            assertThatThrownBy(() -> Settings.from(Map.of("engine.maxConcurrency", said)))
                    .isInstanceOf(SettingsException.class)
                    .hasMessageContaining("engine.maxConcurrency takes a whole number");
        }

        @Test
        @DisplayName("each kind of value is refused in its own words")
        void every_kind_refuses_in_its_own_words() {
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
        @DisplayName("a value outside its range is refused with the range, and says which group")
        void a_value_outside_its_range() {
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

        /**
         * The values that used to get past every check and then kill the run.
         *
         * <p>Each of these is an ordinary thing to type. A number larger than the machine can hold
         * became infinity and satisfied "greater than one"; a length of time longer than
         * milliseconds can count wrapped round; a number written in eleven characters became a
         * thousand million when written out. All three were accepted, and the run then died with a
         * stack trace somewhere far away from the line that caused it.
         */
        @Test
        @DisplayName("a value too large for the machine to hold is refused here, rather than "
                + "accepted and then killing the run somewhere else")
        void values_too_large_to_hold() {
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
        @DisplayName("two values that disagree with each other are refused naming both")
        void two_values_that_disagree() {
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
        @DisplayName("of two wrong values in different groups, the one in the earlier group is "
                + "refused, whichever was typed first")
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
    @DisplayName("reading a setting back out")
    class Written {

        @ParameterizedTest
        @MethodSource("io.restest.core.settings.SettingsTest#everySetting")
        @DisplayName("every setting can be written out and read straight back in, which is what "
                + "makes a printed file one the tool accepts")
        void every_setting_survives_the_round_trip(SettingKey key) {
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
        @DisplayName("a number is written the way somebody would type it, without an exponent")
        void numbers_are_written_plainly() {
            Settings small = Settings.from(Map.of("generation.optionalPropertyChance", "0.0001"));

            assertThat(small.written(SettingKey.named("generation.optionalPropertyChance")
                    .orElseThrow())).isEqualTo("0.0001");
        }

    }

    @Nested
    @DisplayName("one group changed at a time")
    class Replacing {

        @Test
        @DisplayName("each group can be replaced without disturbing the others")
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
