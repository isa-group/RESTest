package io.restest.report;

import static io.restest.report.JsonMembers.array;
import static io.restest.report.JsonMembers.document;
import static io.restest.report.JsonMembers.number;
import static io.restest.report.JsonMembers.object;
import static io.restest.report.JsonMembers.objects;
import static io.restest.report.JsonMembers.text;
import static io.restest.report.Runs.fixedClock;
import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.event.RunEvent;
import io.restest.core.json.JsonValue;
import io.restest.core.oracle.Finding;
import io.restest.core.settings.Settings;
import io.restest.core.settings.SettingsInEffect;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class JsonReportFaultsTest {

    @Test
    void how_many_write_ups_are_written_is_a_setting() {
        Settings told = Settings.from(Map.of("report.writeUpsPerOperationAndKind", "2"));
        JsonReport report = JsonReport.inMemory(fixedClock(),
                SettingsInEffect.of(told));
        for (int found = 0; found < 20; found++) {
            report.on(new RunEvent.FaultFound(Instant.EPOCH, Runs.fellOver("GET /pets")));
        }
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofSeconds(10), Runs.engine()));
        JsonValue.JsonObject written = document(report);

        assertThat(array(written, "findings").elements())
                .describedAs("at the usual setting this would be five")
                .hasSize(2);
        assertThat(number(object(written, "limits"), "writeUpsPerOperationAndKind")).isEqualTo(2);
        assertThat(number(object(written, "totals"), "faults"))
                .describedAs("and every one of them is still counted")
                .isEqualTo(20);
    }

    @Test
    void write_ups_are_allowed_per_operation_and_kind() {
        JsonReport report = JsonReport.inMemory();
        // The first operation misbehaves five hundred times before the second is even tried, which
        // is exactly the order that used to consume the whole file.
        for (int found = 0; found < 500; found++) {
            report.on(new RunEvent.FaultFound(Instant.EPOCH, Runs.fellOver("GET /pets")));
        }
        report.on(new RunEvent.FaultFound(Instant.EPOCH, Runs.fellOver("GET /shelters")));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofSeconds(10), Runs.engine()));
        JsonValue.JsonObject written = document(report);

        assertThat(objects(written, "findings").stream()
                .map(finding -> text(finding, "operation"))
                .distinct())
                .describedAs("the operation that faulted once still gets its attempt written out; "
                        + "a reader must not have to guess what went wrong there")
                .containsExactlyInAnyOrder("GET /pets", "GET /shelters");
    }

    @Test
    void look_alike_faults_are_never_merged() {
        JsonValue.JsonObject written = afterFinding(40, Runs::fellOver);

        assertThat(number(object(written, "totals"), "faults"))
                .describedAs("deciding that two failures are the same underlying problem is "
                        + "inference this version does not do. Forty identical-looking faults are "
                        + "forty faults, and this test exists to fail the day that changes")
                .isEqualTo(40);
        assertThat(number(objects(written, "faultsByOperation").get(0), "count"))
                .isEqualTo(40);
        assertThat(number(objects(written, "faultsByCategory").get(0), "count")).isEqualTo(40);
    }

    @Test
    void a_fault_says_what_came_back() {
        JsonValue.JsonObject written = afterFinding(1, Runs::fellOver);

        JsonValue.JsonObject finding = objects(written, "findings").get(0);
        assertThat(number(finding, "status")).isEqualTo(500);
        assertThat(text(finding, "statusClass")).isEqualTo("5xx");
    }

    @Test
    void a_request_with_no_reply_in_time_says_what_was_awaited() {
        JsonValue.JsonObject written = afterFinding(1, Runs::satOn);

        JsonValue.JsonObject finding = objects(written, "findings").get(0);
        JsonValue.JsonObject outcome = object(object(finding, "interaction"), "outcome");
        assertThat(finding.member("status")).isEmpty();
        assertThat(text(finding, "statusClass")).isEqualTo("noReply");
        assertThat(text(outcome, "kind")).isEqualTo("failed");
        assertThat(text(outcome, "timedOutWaitingFor")).isEqualTo("reply");
    }

    private static JsonValue.JsonObject afterFinding(
            int howMany, Function<String, Finding> maker) {
        JsonReport report = JsonReport.inMemory();
        for (int found = 0; found < howMany; found++) {
            report.on(new RunEvent.FaultFound(Instant.EPOCH, maker.apply("GET /pets")));
        }
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofSeconds(10), Runs.engine()));
        return document(report);
    }
}
