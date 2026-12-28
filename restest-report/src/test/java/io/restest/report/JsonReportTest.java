package io.restest.report;

import static io.restest.report.JsonMembers.array;
import static io.restest.report.JsonMembers.document;
import static io.restest.report.JsonMembers.number;
import static io.restest.report.JsonMembers.object;
import static io.restest.report.JsonMembers.objects;
import static io.restest.report.JsonMembers.text;
import static io.restest.report.Runs.REPORT_TIME;
import static io.restest.report.Runs.fixedClock;
import static io.restest.report.Runs.sendARunTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.restest.core.auth.Place;
import io.restest.core.event.RunEvent;
import io.restest.core.event.Unauthorized;
import io.restest.core.event.Waited;
import io.restest.core.exec.EngineStatistics;
import io.restest.core.execution.Interaction;
import io.restest.core.json.JsonText;
import io.restest.core.json.JsonValue;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.SpecificationIssue;
import io.restest.core.oracle.Finding;
import io.restest.core.settings.Settings;
import io.restest.core.settings.SettingsInEffect;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class JsonReportTest {

    @Test
    void the_report_names_the_tool_the_catalogue_the_time_and_the_api() {
        JsonValue.JsonObject report = sendARunTo(JsonReport.inMemory(fixedClock()));

        assertThat(text(object(report, "tool"), "name")).isEqualTo("RESTest");
        assertThat(text(object(report, "faultCatalogue"), "name"))
                .isEqualTo("Web Fuzzing Commons");
        assertThat(text(object(report, "faultCatalogue"), "version")).isEqualTo("0.9.0");
        assertThat(text(report, "createdAt")).isEqualTo("2026-09-13T10:30:00Z");
        assertThat(text(object(report, "api"), "title")).isEqualTo("Pets");
        assertThat(text(object(report, "api"), "baseUrl")).isEqualTo(Runs.BASE);
    }

    @Test
    void the_members_are_written_in_a_fixed_order() {
        JsonValue.JsonObject report = sendARunTo(JsonReport.inMemory(fixedClock()));

        // The order is named, not compared across two runs: a map of these objects written the short
        // way changes its order once per process, so two runs in one test would agree.
        assertThat(object(report, "tool").members().keySet())
                .containsExactly("name", "version");
        assertThat(object(report, "faultCatalogue").members().keySet())
                .containsExactly("name", "version");
        assertThat(object(report, "api").members().keySet())
                .containsExactly("title", "baseUrl");
        assertThat(report.members().keySet())
                .describedAs("how the run was started beside what was tested; whether it was cut "
                        + "short, what it amounts to and whether the API stopped it, before any "
                        + "number they qualify")
                .startsWith("tool", "faultCatalogue", "createdAt", "api", "run", "cutShort",
                        "verdict", "unauthorized", "toldToWait", "totals");
        assertThat(report.members().keySet())
                .describedAs("every operation, then what could not be tried, read or checked")
                .containsSubsequence("operations", "skippedOperations", "documentIssues",
                        "keysNotGiven", "notChecked", "dictionaries");
        assertThat(object(report, "run").members().keySet())
                .containsExactly("plan", "settingsFile", "stored");
        assertThat(report.members().keySet())
                .describedAs("the timeline straight after its phases, which are marked on it")
                .containsSubsequence("phases", "timeline", "replies");
        assertThat(object(report, "timeline").members().keySet())
                .containsExactly("startedAt", "budget", "interval", "intervals");
    }

    @Test
    void a_run_told_to_wait_says_who_and_for_how_long() {
        assertThat(sendARunTo(JsonReport.inMemory(fixedClock())).member("toldToWait"))
                .describedAs("a run that does not wait when told to")
                .contains(JsonValue.NULL);

        JsonValue.JsonObject never = waitedRun(Waited.never());
        assertThat(JsonText.write(never.member("toldToWait").orElseThrow()))
                .isEqualTo("{\"idle\":\"PT0S\",\"wholeApi\":{\"times\":0,\"waited\":\"PT0S\"},"
                        + "\"operations\":[]}");

        JsonValue.JsonObject told = waitedRun(new Waited(Duration.ofMillis(2500),
                new Waited.WholeApi(1, Duration.ofSeconds(3)),
                List.of(new Waited.ForOperation(OperationId.of("POST /tans"), 9, 1,
                        Duration.ofSeconds(57), 54260))));
        assertThat(JsonText.write(told.member("toldToWait").orElseThrow()))
                .isEqualTo("{\"idle\":\"PT2.5S\",\"wholeApi\":{\"times\":1,\"waited\":\"PT3S\"},"
                        + "\"operations\":[{\"operation\":\"POST /tans\",\"times\":9,\"stated\":1,"
                        + "\"waited\":\"PT57S\",\"turnsSkipped\":54260}]}");
        assertThat(text(told, "verdict")).describedAs("waiting changes no verdict")
                .isEqualTo(text(never, "verdict"));
    }

    @Test
    void a_run_stopped_from_outside_says_so() {
        assertThat(sendARunTo(JsonReport.inMemory(fixedClock())).member("cutShort"))
                .contains(JsonValue.of(false));

        JsonReport stopped = JsonReport.inMemory(fixedClock());
        stopped.on(Runs.started(REPORT_TIME));
        stopped.on(new RunEvent.InteractionCompleted(REPORT_TIME, Runs.attempt("GET /pets", "/pets", 200)));
        stopped.on(new RunEvent.RunFinished(REPORT_TIME, Duration.ofSeconds(3), Runs.engine(), true));
        JsonValue.JsonObject written = document(stopped);

        assertThat(written.member("cutShort")).contains(JsonValue.of(true));
        assertThat(number(object(written, "totals"), "requests"))
                .describedAs("and what it counts is what it found until then")
                .isEqualTo(1);
    }

    @Test
    void a_run_the_api_refused_says_so() {
        JsonValue.JsonObject ordinary = sendARunTo(JsonReport.inMemory(fixedClock()));
        assertThat(ordinary.member("unauthorized")).contains(JsonValue.NULL);

        Unauthorized stop = new Unauthorized(REPORT_TIME, 2);
        JsonValue.JsonObject refused = refusedRun(false, stop);
        assertThat(text(refused, "verdict")).isEqualTo("unauthorized");
        JsonValue.JsonObject block = object(refused, "unauthorized");
        assertThat(block.members().keySet()).containsExactly("at", "lapRequests", "keysHeld");
        assertThat(text(block, "at")).isEqualTo(REPORT_TIME.toString());
        assertThat(number(block, "lapRequests")).isEqualTo(2);
        assertThat(JsonText.write(block.member("keysHeld").orElseThrow()))
                .isEqualTo("[{\"in\":\"header\",\"name\":\"X-Shelter-Key\"}]");
        assertThat(refused.member("cutShort")).contains(JsonValue.of(false));

        JsonValue.JsonObject both = refusedRun(true, stop);
        assertThat(text(both, "verdict"))
                .describedAs("stopped from outside while it waited for its last answers")
                .isEqualTo("stopped");
        assertThat(both.member("unauthorized")).isPresent().get()
                .isNotEqualTo(JsonValue.NULL);
    }

    private static JsonValue.JsonObject refusedRun(boolean thenCutShort, Unauthorized stop) {
        JsonReport report = JsonReport.inMemory(fixedClock(),
                SettingsInEffect.of(Settings.defaults()),
                new JsonReport.Invocation(Optional.empty(), Optional.empty(), false, List.of(),
                        List.of(new Place(Place.Where.HEADER, "X-Shelter-Key"))));
        report.on(Runs.started(REPORT_TIME));
        report.on(new RunEvent.InteractionCompleted(REPORT_TIME, Runs.attempt("GET /pets", "/pets", 401)));
        report.on(new RunEvent.InteractionCompleted(REPORT_TIME,
                Runs.attempt("GET /pets/{petId}", "/pets/1", 401)));
        report.on(new RunEvent.RunFinished(REPORT_TIME, Duration.ofSeconds(1), Runs.engine(),
                thenCutShort, Optional.of(stop)));
        return document(report);
    }

    @Test
    void server_errors_are_counted_and_the_counting_is_stated() {
        JsonReport report = JsonReport.inMemory(fixedClock());
        for (int again = 0; again < 50; again++) {
            report.on(new RunEvent.InteractionCompleted(REPORT_TIME,
                    Runs.attempt("GET /pets", "/pets", 500)));
        }
        report.on(new RunEvent.InteractionCompleted(REPORT_TIME,
                Runs.attempt("GET /shelters", "/shelters", 503)));
        report.on(new RunEvent.InteractionCompleted(REPORT_TIME, Runs.attempt("GET /vets", "/vets", 200)));
        report.on(new RunEvent.RunFinished(REPORT_TIME, Duration.ofSeconds(10), Runs.engine()));

        JsonValue.JsonObject errors = object(document(report), "serverErrors");

        assertThat(number(errors, "operationsAnswering500")).isEqualTo(1);
        assertThat(number(errors, "operationsAnsweringAny5xx")).isEqualTo(2);
        assertThat(text(errors, "countedOver")).isEqualTo("replies");
        assertThat(text(errors, "distinctBy")).isEqualTo("operation");
    }

    @Test
    void what_could_not_be_checked_is_written() {
        JsonReport report = JsonReport.inMemory(fixedClock());
        report.on(new RunEvent.InteractionCompleted(REPORT_TIME, Runs.attempt("GET /pets", "/pets", 200)));
        report.on(Runs.notJudged("GET /vets", Runs.NO_SHAPE));
        report.on(Runs.notJudged("GET /pets", Runs.NO_SHAPE, Runs.NO_TYPE));
        report.on(Runs.notJudged("GET /pets", Runs.NO_SHAPE));
        report.on(Runs.notJudged("GET /owners", Runs.NO_TYPE));
        report.on(new RunEvent.RunFinished(REPORT_TIME, Duration.ofSeconds(10), Runs.engine()));

        List<JsonValue.JsonObject> notChecked = objects(document(report), "notChecked");

        assertThat(notChecked).hasSize(2);
        JsonValue.JsonObject shape = notChecked.get(0);
        assertThat(shape.members().keySet()).containsExactly("code", "id", "label", "what",
                "reason", "why", "replies", "operations");
        assertThat(number(shape, "code")).isEqualTo(200);
        assertThat(text(shape, "id")).isEqualTo("SCHEMA_INVALID_RESPONSE");
        assertThat(text(shape, "what")).isEqualTo("the shape");
        assertThat(text(shape, "reason")).isEqualTo("noShapeDeclared");
        assertThat(text(shape, "why")).isEqualTo("the document gives no shape");
        assertThat(number(shape, "replies")).isEqualTo(3);
        assertThat(array(shape, "operations").elements())
                .describedAs("most replies first")
                .containsExactly(
                        JsonValue.object(Map.of("operation", JsonValue.of("GET /pets"),
                                "replies", JsonValue.of(2))),
                        JsonValue.object(Map.of("operation", JsonValue.of("GET /vets"),
                                "replies", JsonValue.of(1))));
        JsonValue.JsonObject type = notChecked.get(1);
        assertThat(number(type, "code")).isEqualTo(921);
        assertThat(text(type, "reason")).isEqualTo("noContentTypeDeclared");
        assertThat(objects(type, "operations"))
                .describedAs("as many on each, so by name")
                .extracting(operation -> text(operation, "operation"))
                .containsExactly("GET /owners", "GET /pets");
    }

    @ParameterizedTest
    @ValueSource(strings = {"notChecked", "skippedOperations", "phases"})
    void a_run_with_nothing_to_list_writes_an_empty_list(String member) {
        assertThat(array(sendARunTo(JsonReport.inMemory(fixedClock())), member).elements()).isEmpty();
    }

    @Test
    void the_totals_are_counted() {
        JsonValue.JsonObject totals = object(sendARunTo(JsonReport.inMemory(fixedClock())), "totals");

        assertThat(number(totals, "requests")).isEqualTo(2);
        assertThat(number(totals, "operations")).isEqualTo(2);
        assertThat(number(totals, "faults")).isEqualTo(2);
        assertThat(text(totals, "elapsed")).isEqualTo("PT10S");
    }

    @Test
    void every_skipped_operation_is_named_with_its_reason() {
        JsonReport report = JsonReport.inMemory(fixedClock());
        report.on(Runs.started(REPORT_TIME));
        // Not in alphabetical order, so that an order made up on the way would show.
        report.on(new RunEvent.OperationSkipped(REPORT_TIME, OperationId.of("uploadPhoto"),
                "its body can only be sent as multipart/form-data"));
        report.on(new RunEvent.OperationSkipped(REPORT_TIME, OperationId.of("filterPets"),
                "its parameter 'filter' is written in the deepObject style"));
        report.on(new RunEvent.RunFinished(REPORT_TIME, Duration.ofSeconds(10), Runs.engine()));

        List<JsonValue.JsonObject> skipped = objects(document(report), "skippedOperations");

        assertThat(skipped).extracting(each -> text(each, "operation"))
                .containsExactly("uploadPhoto", "filterPets");
        assertThat(skipped).extracting(each -> text(each, "reason")).containsExactly(
                "its body can only be sent as multipart/form-data",
                "its parameter 'filter' is written in the deepObject style");
        assertThat(skipped.get(0).members().keySet())
                .describedAs("in one fixed order, like every other object here")
                .containsExactly("operation", "reason");
    }

    @Test
    void every_skipped_operation_is_named_whatever_the_console_shows() {
        Settings told = Settings.from(Map.of("report.skippedOperationsShownOnTheConsole", "1"));
        JsonReport report = JsonReport.inMemory(fixedClock(),
                SettingsInEffect.of(told));
        for (int operation = 0; operation < 12; operation++) {
            report.on(new RunEvent.OperationSkipped(REPORT_TIME, OperationId.of("operation" + operation),
                    "a reason"));
        }
        report.on(new RunEvent.RunFinished(REPORT_TIME, Duration.ofSeconds(10), Runs.engine()));

        assertThat(array(document(report),
                "skippedOperations").elements()).hasSize(12);
    }

    @Test
    void the_dictionaries_read_and_refused_are_named() {
        JsonReport report = JsonReport.inMemory(fixedClock());
        report.on(Runs.started(REPORT_TIME));
        report.on(new RunEvent.DictionaryRead(REPORT_TIME, "fuzzing", "built in"));
        report.on(new RunEvent.DictionaryRead(REPORT_TIME, "petshop-ids", "dictionaries/ids.yaml"));
        report.on(new RunEvent.DictionaryRefused(REPORT_TIME, "dictionaries/broken.yaml",
                "dictionaries/broken.yaml could not be read: unclosed list"));
        report.on(new RunEvent.RunFinished(REPORT_TIME, Duration.ofSeconds(10), Runs.engine()));

        JsonValue.JsonObject dictionaries = object(document(report), "dictionaries");

        List<JsonValue.JsonObject> read = objects(dictionaries, "read");
        assertThat(read).extracting(each -> text(each, "name"))
                .containsExactly("fuzzing", "petshop-ids");
        assertThat(read).extracting(each -> text(each, "from"))
                .describedAs("by file as well as by name, since a name can be shared and a file "
                        + "is what whoever ran it knows")
                .containsExactly("built in", "dictionaries/ids.yaml");
        assertThat(read.get(0).members().keySet()).containsExactly("name", "from");
        List<JsonValue.JsonObject> refused = objects(dictionaries, "refused");
        assertThat(refused).singleElement().satisfies(each -> {
            assertThat(text(each, "from")).isEqualTo("dictionaries/broken.yaml");
            assertThat(text(each, "reason")).contains("unclosed list");
            assertThat(each.members().keySet()).containsExactly("from", "reason");
        });
        assertThat(dictionaries.members().keySet()).containsExactly("read", "refused");
    }

    @Test
    void a_run_that_refused_no_dictionary_writes_an_empty_list() {
        JsonValue.JsonObject dictionaries =
                object(sendARunTo(JsonReport.inMemory(fixedClock())), "dictionaries");

        assertThat(array(dictionaries, "refused").elements()).isEmpty();
    }

    @Test
    void the_engine_statistics_are_reported() {
        JsonValue.JsonObject engine = object(sendARunTo(JsonReport.inMemory(fixedClock())), "engine");

        assertThat(number(engine, "requestsSent")).isEqualTo(20);
        assertThat(text(engine, "wallClock")).isEqualTo("PT10S");
        assertThat(text(engine, "idle")).isEqualTo("PT3S");
        assertThat(text(engine, "idleKeepingToTheRate"))
                .describedAs("an engine that kept to no rate").isEqualTo("PT0S");
        assertThat(number(engine, "peakConcurrency")).isEqualTo(4);
    }

    @Test
    void the_report_is_written_to_a_file(@TempDir Path directory) throws IOException {
        Path file = directory.resolve("report.json");

        sendARunTo(JsonReport.to(file));

        assertThat(file).exists();
        JsonValue written = JsonText.read(Files.readString(file));
        assertThat(((JsonValue.JsonObject) written).member("findings")).isPresent();
        assertThat(JsonReport.whileBeingWritten(file))
                .describedAs("the file it was written into before it was given its name is gone")
                .isEqualTo(directory.resolve("report.json.partial"))
                .doesNotExist();
    }

    @Test
    void a_report_is_whole_or_absent(@TempDir Path directory) throws IOException {
        Path earlier = directory.resolve("earlier").resolve("report.json");
        Files.createDirectories(earlier.getParent());
        Files.writeString(earlier, "{\"an\": \"earlier report\"}");
        sendARunTo(JsonReport.to(earlier));
        assertThat(((JsonValue.JsonObject) JsonText.read(Files.readString(earlier)))
                .member("findings")).describedAs("one already there is replaced whole").isPresent();

        // A name that cannot be given, because a directory holding something already has it.
        Path taken = directory.resolve("taken").resolve("report.json");
        Files.createDirectories(taken);
        Files.writeString(taken.resolve("something"), "not ours");
        assertThatThrownBy(() -> sendARunTo(JsonReport.to(taken)))
                .isInstanceOf(UncheckedIOException.class)
                .hasMessageContaining("the report could not be written to " + taken);
        assertThat(JsonReport.whileBeingWritten(taken))
                .describedAs("what could not be given its name is not left behind either")
                .doesNotExist();
    }

    @Test
    void nothing_is_written_before_the_end() {
        JsonReport report = JsonReport.inMemory(fixedClock());
        report.on(Runs.started(REPORT_TIME));

        assertThat(report.document()).isEmpty();
        assertThat(report.asText()).isEmpty();
    }

    @Test
    void a_clean_run_still_reports() {
        JsonReport report = JsonReport.inMemory(fixedClock());
        report.on(Runs.started(REPORT_TIME));
        report.on(new RunEvent.RunFinished(REPORT_TIME, Duration.ofSeconds(1), Runs.engine()));

        JsonValue.JsonObject written = document(report);
        assertThat(array(written, "findings").elements()).isEmpty();
        assertThat(number(object(written, "totals"), "faults")).isZero();
        assertThat(report.asText()).isPresent();
    }

    @Test
    void each_phase_is_written_with_its_time_and_counts() {
        JsonReport report = JsonReport.inMemory(fixedClock());
        Runs.runWithALap(REPORT_TIME, Runs::neverAnswering).forEach(report::on);

        JsonValue.JsonObject written = document(report);
        List<JsonValue.JsonObject> phases = objects(written, "phases");
        assertThat(phases).hasSize(1);
        JsonValue.JsonObject lap = phases.get(0);
        assertThat(text(lap, "name")).isEqualTo("opening lap");
        assertThat(text(lap, "startedAt")).isEqualTo(REPORT_TIME.toString());
        assertThat(text(lap, "finishedAt")).isEqualTo(REPORT_TIME.plusMillis(850).toString());
        assertThat(text(lap, "elapsed")).isEqualTo("PT0.85S");
        assertThat(lap.member("cutShort")).contains(JsonValue.of(false));
        assertThat(number(lap, "requests")).isEqualTo(2);
        assertThat(number(lap, "operations")).isEqualTo(2);
        assertThat(number(lap, "operationsAnswering2xx")).isEqualTo(1);
        JsonValue.JsonObject byClass = object(object(lap, "replies"), "byClass");
        assertThat(number(byClass, "2xx")).isEqualTo(1);
        assertThat(number(byClass, "noReply")).isEqualTo(1);
    }

    @Test
    void the_timeline_is_written_and_its_intervals_add_up_to_the_replies() {
        Instant start = Instant.parse("2026-10-25T10:00:00Z");
        JsonReport report = JsonReport.inMemory(fixedClock());
        report.on(Runs.started(start, Duration.ofMinutes(1)));
        for (Interaction attempt : List.of(
                Runs.sentAt(start.plusMillis(1_200), 200),
                Runs.sentAt(start.plusMillis(1_400), 404),
                Runs.sentAt(start.plusSeconds(30), 500),
                Runs.unansweredSentAt(start.plusSeconds(59)))) {
            report.on(new RunEvent.InteractionCompleted(attempt.sentAt(), attempt));
        }
        report.on(new RunEvent.RunFinished(start.plusSeconds(61), Duration.ofSeconds(61),
                Runs.engine()));

        JsonValue.JsonObject written = document(report);
        JsonValue.JsonObject timeline = object(written, "timeline");
        assertThat(text(timeline, "startedAt")).isEqualTo("2026-10-25T10:00:00Z");
        assertThat(text(timeline, "budget")).isEqualTo("PT1M");
        assertThat(text(timeline, "interval")).isEqualTo("PT1S");
        List<JsonValue.JsonObject> intervals = objects(timeline, "intervals");
        assertThat(intervals).hasSize(60);
        assertThat(intervals.get(1))
                .isEqualTo(JsonText.read("{\"byClass\": {\"2xx\": 1, \"4xx\": 1}}"));

        Map<String, Integer> added = new TreeMap<>();
        intervals.forEach(interval -> {
            JsonValue.JsonObject byClass = object(interval, "byClass");
            byClass.members().keySet().forEach(statusClass ->
                    added.merge(statusClass, number(byClass, statusClass), Integer::sum));
        });
        JsonValue.JsonObject wholeRun = object(object(written, "replies"), "byClass");
        assertThat(added).containsOnlyKeys(wholeRun.members().keySet())
                .allSatisfy((statusClass, count) -> assertThat(count)
                        .isEqualTo(number(wholeRun, statusClass)));
    }

    @Test
    void how_many_intervals_the_timeline_has_is_a_setting() {
        JsonReport report = JsonReport.inMemory(fixedClock(),
                SettingsInEffect.of(Settings.from(Map.of("report.timelineIntervals", "4"))));
        report.on(Runs.started(REPORT_TIME, Duration.ofMinutes(1)));
        report.on(new RunEvent.RunFinished(REPORT_TIME.plusSeconds(60), Duration.ofSeconds(60),
                Runs.engine()));

        JsonValue.JsonObject timeline = object(document(report), "timeline");
        assertThat(text(timeline, "interval")).isEqualTo("PT15S");
        assertThat(array(timeline, "intervals").elements()).hasSize(4);
    }

    @Test
    void every_operation_is_listed_with_what_happened_to_it() {
        JsonReport report = JsonReport.inMemory(fixedClock());
        report.on(Runs.started(REPORT_TIME));
        report.on(new RunEvent.DocumentRead(REPORT_TIME, List.of(
                new Operation(OperationId.synthesised(HttpMethod.GET, "/pets"), HttpMethod.GET,
                        "/pets", List.of(), List.of(), Optional.empty(), List.of(), List.of(),
                        Optional.of("List the pets"), Optional.empty(), false, Optional.empty()),
                Operation.of(HttpMethod.POST, "/pets"),
                Operation.of(HttpMethod.DELETE, "/pets"),
                Operation.of(HttpMethod.GET, "/owners")), List.of()));
        report.on(new RunEvent.OperationSkipped(REPORT_TIME, OperationId.of("POST /pets"),
                "a file upload, which RESTest cannot send yet"));
        report.on(new RunEvent.OperationSkipped(REPORT_TIME, OperationId.of("FOO /x"),
                "the document could not be read for it"));
        report.on(new RunEvent.OperationSetAside(REPORT_TIME, OperationId.of("DELETE /pets")));
        report.on(new RunEvent.InteractionCompleted(REPORT_TIME, Runs.attempt("GET /pets", "/pets", 500)));
        report.on(new RunEvent.InteractionCompleted(REPORT_TIME, Runs.attempt("GET /pets", "/pets", 200)));
        report.on(new RunEvent.RunFinished(REPORT_TIME, Duration.ofSeconds(10), Runs.engine()));
        JsonValue.JsonObject written = document(report);

        List<JsonValue.JsonObject> operations = objects(written, "operations");
        assertThat(operations).extracting(row -> text(row, "operation"))
                .containsExactly("GET /pets", "POST /pets", "DELETE /pets", "GET /owners",
                        "FOO /x");
        assertThat(operations).extracting(row -> text(row, "state"))
                .containsExactly("tested", "couldNotBeTested", "leftAloneByThePlan", "notReached",
                        "couldNotBeTested");
        JsonValue.JsonObject tested = operations.get(0);
        assertThat(text(tested, "method")).isEqualTo("GET");
        assertThat(text(tested, "path")).isEqualTo("/pets");
        assertThat(text(tested, "summary")).isEqualTo("List the pets");
        assertThat(number(tested, "requests")).isEqualTo(2);
        assertThat(object(object(tested, "replies"), "byClass").members())
                .containsOnlyKeys("2xx", "5xx");
        assertThat(text(operations.get(1), "reason"))
                .isEqualTo("a file upload, which RESTest cannot send yet");
        assertThat(operations.get(3).members()).doesNotContainKey("summary");
        assertThat(operations.get(4).members())
                .describedAs("what could not be read has no method or path to give")
                .doesNotContainKeys("method", "path");
        assertThat(operations.stream().mapToInt(row -> number(row, "requests")).sum())
                .describedAs("the requests of every operation add up to the requests of the run")
                .isEqualTo(number(object(written, "totals"), "requests"));
        Map<String, Integer> classes = new TreeMap<>();
        operations.forEach(row -> classesOf(object(row, "replies"))
                .forEach((statusClass, count) -> classes.merge(statusClass, count, Integer::sum)));
        assertThat(classes).describedAs("and their classes add up to the run's")
                .isEqualTo(classesOf(object(written, "replies")));
    }

    private static Map<String, Integer> classesOf(JsonValue.JsonObject replies) {
        Map<String, Integer> classes = new TreeMap<>();
        object(replies, "byClass").members().forEach((statusClass, count) -> classes.put(
                statusClass, ((JsonValue.JsonNumber) count).value().intValueExact()));
        return classes;
    }

    @Test
    void operations_add_up_without_the_document() {
        JsonReport report = JsonReport.inMemory(fixedClock());
        report.on(Runs.started(REPORT_TIME));
        report.on(new RunEvent.OperationSkipped(REPORT_TIME, OperationId.of("FOO /x"),
                "the document could not be read for it"));
        report.on(new RunEvent.InteractionCompleted(REPORT_TIME,
                Runs.attempt("GET /zebras", "/zebras", 200)));
        report.on(new RunEvent.InteractionCompleted(REPORT_TIME, Runs.attempt("GET /ants", "/ants", 500)));
        report.on(new RunEvent.InteractionCompleted(REPORT_TIME,
                Runs.attempt("GET /zebras", "/zebras", 404)));
        report.on(new RunEvent.RunFinished(REPORT_TIME, Duration.ofSeconds(10), Runs.engine()));
        JsonValue.JsonObject written = document(report);

        List<JsonValue.JsonObject> operations = objects(written, "operations");
        assertThat(operations).extracting(row -> text(row, "operation"))
                .containsExactly("FOO /x", "GET /zebras", "GET /ants");
        assertThat(operations).extracting(row -> text(row, "state"))
                .containsExactly("couldNotBeTested", "tested", "tested");
        assertThat(operations).extracting(row -> number(row, "requests")).containsExactly(0, 2, 1);
        assertThat(operations).allSatisfy(row -> assertThat(row.members())
                .doesNotContainKeys("method", "path"));
    }

    @Test
    void every_document_issue_is_written_with_its_location_and_effect() {
        JsonReport report = JsonReport.inMemory(fixedClock());
        report.on(Runs.started(REPORT_TIME));
        report.on(new RunEvent.DocumentRead(REPORT_TIME, List.of(), List.of(
                SpecificationIssue.document("info", "attribute info.license.extensions is "
                        + "unexpected"),
                SpecificationIssue.skipped("paths./x.foo", OperationId.of("FOO /x"),
                        "FOO is not a method RESTest can send"))));
        report.on(new RunEvent.RunFinished(REPORT_TIME, Duration.ofSeconds(10), Runs.engine()));
        JsonValue.JsonObject written = document(report);

        List<JsonValue.JsonObject> issues = objects(written, "documentIssues");
        assertThat(issues).extracting(row -> text(row, "effect"))
                .containsExactly("document", "operationSkipped");
        assertThat(text(issues.get(0), "location")).isEqualTo("info");
        assertThat(issues.get(0).members()).doesNotContainKey("operation");
        assertThat(text(issues.get(1), "operation")).isEqualTo("FOO /x");
        assertThat(text(issues.get(1), "message")).isEqualTo("FOO is not a method RESTest can send");
    }

    @Test
    void how_the_run_was_started_is_written() {
        JsonValue.JsonObject handed = sendARunTo(JsonReport.inMemory(fixedClock(),
                SettingsInEffect.of(Settings.defaults()),
                new JsonReport.Invocation(Optional.of("plans/no-deletes.yaml"),
                        Optional.of("restest.yaml"), true,
                        List.of(new JsonReport.KeyNotGiven("api_key",
                                new Place(Place.Where.HEADER, "X-API-Key"), 3)))));
        JsonValue.JsonObject run = object(handed, "run");
        assertThat(text(run, "plan")).isEqualTo("plans/no-deletes.yaml");
        assertThat(text(run, "settingsFile")).isEqualTo("restest.yaml");
        assertThat(run.member("stored")).contains(JsonValue.of(true));
        JsonValue.JsonObject key = objects(handed, "keysNotGiven").getFirst();
        assertThat(text(key, "scheme")).isEqualTo("api_key");
        assertThat(text(key, "in")).isEqualTo("header");
        assertThat(text(key, "name")).isEqualTo("X-API-Key");
        assertThat(number(key, "operations")).isEqualTo(3);

        JsonValue.JsonObject plain = sendARunTo(JsonReport.inMemory(fixedClock()));
        assertThat(object(plain, "run").member("plan")).contains(JsonValue.NULL);
        assertThat(object(plain, "run").member("settingsFile")).contains(JsonValue.NULL);
        assertThat(object(plain, "run").member("stored")).contains(JsonValue.of(false));
        assertThat(array(plain, "keysNotGiven").elements()).isEmpty();
    }

    @Test
    void the_verdict_says_what_the_run_amounts_to() {
        assertThat(verdictOf(JsonReport.inMemory(fixedClock()), true, false))
                .isEqualTo("errorsFound");
        assertThat(verdictOf(JsonReport.inMemory(fixedClock()), false, false))
                .isEqualTo("noErrorsFound");
        assertThat(verdictOf(JsonReport.inMemory(fixedClock(), SettingsInEffect.of(
                Settings.from(Map.of("checks.failOnWarnings", "true")))), false, false))
                .isEqualTo("failedOnWarnings");
        assertThat(verdictOf(JsonReport.inMemory(fixedClock()), true, true))
                .isEqualTo("stopped");

        JsonReport unanswered = JsonReport.inMemory(fixedClock());
        unanswered.on(Runs.started(REPORT_TIME));
        unanswered.on(new RunEvent.InteractionCompleted(REPORT_TIME, Runs.unansweredSentAt(REPORT_TIME)));
        unanswered.on(new RunEvent.FaultFound(REPORT_TIME, Runs.neverAnswered("GET /pets")));
        unanswered.on(new RunEvent.RunFinished(REPORT_TIME, Duration.ofSeconds(10), Runs.engine()));
        assertThat(text(document(unanswered), "verdict"))
                .describedAs("an API that answered nothing found no errors in itself, whatever was "
                        + "counted against it")
                .isEqualTo("nothingAnswered");

        JsonReport silent = JsonReport.inMemory(fixedClock());
        silent.on(Runs.started(REPORT_TIME));
        silent.on(new RunEvent.RunFinished(REPORT_TIME, Duration.ofSeconds(10),
                EngineStatistics.none()));
        assertThat(text(document(silent), "verdict"))
                .isEqualTo("nothingTested");
    }

    private static String verdictOf(JsonReport report, boolean withAnError, boolean stopped) {
        report.on(Runs.started(REPORT_TIME));
        report.on(new RunEvent.InteractionCompleted(REPORT_TIME, Runs.attempt("GET /pets", "/pets", 200)));
        report.on(new RunEvent.FaultFound(REPORT_TIME, withAnError ? Runs.fellOver() : Runs.wrongShape(1)));
        report.on(new RunEvent.RunFinished(REPORT_TIME, Duration.ofSeconds(10), Runs.engine(), stopped));
        return text(document(report), "verdict");
    }

    private static JsonValue.JsonObject waitedRun(Waited waited) {
        JsonReport report = JsonReport.inMemory(fixedClock());
        report.on(Runs.started(REPORT_TIME));
        report.on(new RunEvent.InteractionCompleted(REPORT_TIME, Runs.attempt("GET /pets", "/pets", 200)));
        report.on(new RunEvent.RunFinished(REPORT_TIME, Duration.ofSeconds(10), Runs.engine(), false,
                Optional.empty(), Optional.of(waited)));
        return document(report);
    }

    @Test
    void every_attempt_is_accounted_for() {
        JsonReport report = JsonReport.inMemory();
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH, Runs.attempt("GET /pets", "/pets", 200)));
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH, Runs.attempt("GET /pets", "/pets", 400)));
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH, Runs.attempt("GET /pets", "/pets", 400)));
        Finding fault = Runs.fellOver("GET /pets");
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH, fault.interaction()));
        report.on(new RunEvent.FaultFound(Instant.EPOCH, fault));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofSeconds(10), Runs.engine()));
        JsonValue.JsonObject written = document(report);

        JsonValue.JsonObject replies = object(written, "replies");
        assertThat(number(replies, "total")).isEqualTo(4);
        JsonValue.JsonObject byClass = object(replies, "byClass");
        assertThat(number(byClass, "2xx")).isEqualTo(1);
        assertThat(number(byClass, "4xx"))
                .describedAs("a run where almost everything comes back refused is a run whose "
                        + "requests are the problem, not the API - and no list of faults can say so")
                .isEqualTo(2);
        assertThat(number(byClass, "5xx")).isEqualTo(1);
        assertThat(number(replies, "withNothingWrong"))
                .describedAs("three attempts had nothing found wrong with them. This cannot be got "
                        + "by subtracting faults from attempts: one attempt can be wrong in several "
                        + "ways at once, so the two counts are of different things")
                .isEqualTo(3);
    }

    @Test
    void the_commonest_status_codes_are_listed_as_far_as_the_setting_allows() {
        JsonReport report = JsonReport.inMemory(fixedClock(), SettingsInEffect.of(
                Settings.from(Map.of("report.commonestStatusCodesListed", "2"))));
        for (int status : new int[] {404, 200, 404, 500, 404, 200}) {
            report.on(new RunEvent.InteractionCompleted(REPORT_TIME,
                    Runs.attempt("GET /pets", "/pets", status)));
        }
        report.on(new RunEvent.RunFinished(REPORT_TIME, Duration.ofSeconds(10), Runs.engine()));
        JsonValue.JsonObject replies = object(document(report), "replies");

        List<JsonValue.JsonObject> commonest = objects(replies, "commonest");
        assertThat(commonest).hasSize(2);
        assertThat(number(commonest.get(0), "status")).isEqualTo(404);
        assertThat(number(commonest.get(0), "count")).isEqualTo(3);
        assertThat(number(commonest.get(1), "status")).isEqualTo(200);
        assertThat(number(object(replies, "byClass"), "5xx"))
                .describedAs("a status left off the list is still counted by its class")
                .isEqualTo(1);
    }
}
