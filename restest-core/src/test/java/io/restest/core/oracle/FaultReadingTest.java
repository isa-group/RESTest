package io.restest.core.oracle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.restest.core.settings.SettingKey;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class FaultReadingTest {

    private static final List<FaultCategory> REPORTED = List.of(
            WfcFault.HTTP_STATUS_500, WfcFault.HTTP_OTHER_STATUS_5XX,
            WfcFault.SCHEMA_INVALID_RESPONSE, WfcFault.SCHEMA_STATUS_NO_501_IF_IMPLEMENTED,
            WfcFault.SCHEMA_VALIDATION_BYPASS, WfcFault.SECURITY_CALL_TIMEOUT,
            RestestFault.UNDECLARED_STATUS_CODE, RestestFault.UNDECLARED_CONTENT_TYPE);

    private static final Pattern A_SETTING = Pattern.compile("\\b([a-z]+)\\.([a-z][A-Za-z]+)\\b");

    @Test
    void status_5xx_validation_bypass_and_call_timeout_are_errors() {
        assertThat(Stream.of(WfcFault.HTTP_STATUS_500, WfcFault.HTTP_OTHER_STATUS_5XX,
                        WfcFault.SCHEMA_VALIDATION_BYPASS, WfcFault.SECURITY_CALL_TIMEOUT)
                .map(FaultReading::of))
                .allSatisfy(reading -> assertThat(reading.severity()).isEqualTo(Severity.ERROR));
    }

    @Test
    void schema_and_undeclared_status_or_content_type_faults_are_warnings() {
        assertThat(Stream.of(WfcFault.SCHEMA_INVALID_RESPONSE,
                        WfcFault.SCHEMA_STATUS_NO_501_IF_IMPLEMENTED,
                        RestestFault.UNDECLARED_STATUS_CODE, RestestFault.UNDECLARED_CONTENT_TYPE)
                .map(FaultReading::of))
                .allSatisfy(reading -> assertThat(reading.severity()).isEqualTo(Severity.WARNING));
    }

    @Test
    void each_reported_kind_has_a_unique_title_not_its_descriptive_name() {
        assertThat(REPORTED).allSatisfy(kind ->
                assertThat(FaultReading.of(kind).title()).isNotEqualTo(kind.descriptiveName()));
        assertThat(REPORTED.stream().map(kind -> FaultReading.of(kind).title()))
                .doesNotHaveDuplicates();
        assertThat(FaultReading.of(WfcFault.HTTP_STATUS_500).title())
                .isEqualTo("Internal server error");
        assertThat(FaultReading.of(WfcFault.SCHEMA_INVALID_RESPONSE).title())
                .isEqualTo("Reply off schema");
    }

    @Test
    void each_reported_kind_has_advice_in_lower_case_without_a_full_stop() {
        assertThat(REPORTED).allSatisfy(kind -> assertThat(FaultReading.of(kind).advice())
                .hasValueSatisfying(advice -> {
                    assertThat(advice).isNotBlank();
                    assertThat(Character.isLowerCase(advice.charAt(0))).isTrue();
                    assertThat(advice).doesNotEndWith(".");
                }));
    }

    @Test
    void every_setting_named_in_an_advice_exists() {
        List<String> named = REPORTED.stream()
                .flatMap(kind -> FaultReading.of(kind).advice().stream())
                .flatMap(advice -> A_SETTING.matcher(advice).results())
                .map(found -> found.group(1) + "." + found.group(2))
                .toList();

        assertThat(named).contains("engine.readTimeout");
        assertThat(named).allSatisfy(name -> assertThat(SettingKey.named(name))
                .describedAs("an advice names %s, and there is no such setting", name)
                .isPresent());
    }

    @Test
    void an_unknown_kind_is_an_error_under_its_own_name() {
        FaultCategory somebodyElses = new FaultCategory() {
            @Override
            public int code() {
                return 950;
            }

            @Override
            public String descriptiveName() {
                return "Somebody Else's Kind";
            }

            @Override
            public String testCaseLabel() {
                return "somebodyElses";
            }
        };

        assertThat(FaultReading.of(somebodyElses))
                .isEqualTo(new FaultReading(Severity.ERROR, "Somebody Else's Kind",
                        Optional.empty()));
    }

    @Test
    void an_unknown_kind_with_no_name_is_called_by_its_number() {
        for (String name : new String[] {"", "  ", null}) {
            FaultCategory nameless = new FaultCategory() {
                @Override
                public int code() {
                    return 951;
                }

                @Override
                public String descriptiveName() {
                    return name;
                }

                @Override
                public String testCaseLabel() {
                    return "nameless";
                }
            };

            assertThat(FaultReading.of(nameless))
                    .isEqualTo(new FaultReading(Severity.ERROR, "F951", Optional.empty()));
        }
    }

    @Test
    void a_wfc_fault_no_rule_reports_reads_as_an_unknown_kind() {
        assertThat(FaultReading.of(WfcFault.HTTP_NONWORKING_DELETE))
                .isEqualTo(new FaultReading(Severity.ERROR,
                        WfcFault.HTTP_NONWORKING_DELETE.descriptiveName(), Optional.empty()));
    }

    @Test
    void a_reading_with_a_blank_title_is_refused() {
        assertThatThrownBy(() -> new FaultReading(Severity.ERROR, " ", Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void each_severity_has_a_word() {
        assertThat(Severity.ERROR.word()).isEqualTo("error");
        assertThat(Severity.WARNING.word()).isEqualTo("warning");
    }
}
