package io.restest.report;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.event.RunEvent;
import io.restest.core.event.Unauthorized;
import io.restest.core.event.Waited;
import io.restest.core.exec.EngineStatistics;
import io.restest.core.execution.Intent;
import io.restest.core.execution.InteractionId;
import io.restest.core.execution.Mutation;
import io.restest.core.execution.SequenceStep;
import io.restest.core.execution.TestCase;
import io.restest.core.model.OperationId;
import io.restest.core.model.ParameterLocation;
import io.restest.core.oracle.Finding;
import io.restest.core.oracle.WfcFault;
import io.restest.core.settings.ReportSettings;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ConsoleSummaryTest {

    private final StringBuilder screen = new StringBuilder();
    private final ConsoleReport report = ConsoleReport.to(screen);

    @Test
    void the_summary_counts_the_replies_by_status_class() {
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                Runs.attempt("GET /pets", "/pets", 200)));
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                Runs.attempt("GET /pets", "/pets", 400)));
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                Runs.attempt("GET /pets", "/pets", 400)));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofSeconds(10), Runs.engine()));

        assertThat(screen.toString())
                .describedAs("two answers in three refused means the requests were the problem, not "
                        + "the API - and a screen that only ever mentions faults cannot say so")
                .contains("1 2xx, 2 4xx");
    }

    @Test
    void the_summary_counts_operations_answering_500_and_any_5xx() {
        // Three operations. One answers 500 many times over, one answers 503, one behaves. The
        // number a benchmark compares tools on is how many operations broke, not how many replies
        // were broken, so asking the same broken operation a hundred times must not count a hundred.
        for (int again = 0; again < 100; again++) {
            report.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                    Runs.attempt("GET /pets", "/pets", 500)));
        }
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                Runs.attempt("GET /shelters", "/shelters", 503)));
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                Runs.attempt("GET /vets", "/vets", 200)));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofSeconds(10), Runs.engine()));

        assertThat(screen.toString())
                .contains("1 operation(s) answered 500, 2 answered some 5xx");
    }

    @Test
    void a_clean_run_says_nothing_about_server_errors() {
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                Runs.attempt("GET /pets", "/pets", 200)));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofSeconds(10), Runs.engine()));

        assertThat(screen.toString()).doesNotContain("answered some 5xx");
    }

    @Test
    void the_summary_says_requests_operations_idle_time_and_faults() {
        report.on(Runs.started(Instant.EPOCH));
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                Runs.attempt("GET /pets", "/pets", 500)));
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                Runs.attempt("GET /pets/{petId}", "/pets/7", 200)));
        report.on(new RunEvent.FaultFound(Instant.EPOCH, Runs.fellOver()));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofSeconds(10), Runs.engine()));

        assertThat(screen.toString())
                .contains("RESTest testing Pets at https://api.example")
                .contains("2 requests to 2 operations in 10.0s, 30% of it idle")
                .contains("1 error, on 1 operation:")
                .contains("1 x Internal server error  (F100)");
    }

    @Test
    void the_opening_lap_is_said_in_the_summary() {
        Runs.withAnOpeningLap(Instant.EPOCH, second -> Runs.answering(second, 404))
                .forEach(report::on);

        // Compared line by line: the report ends a line the way the machine it runs on does, which
        // on Windows is not the same character as everywhere else.
        List<String> lines = screen.toString().lines().toList();
        int summary = lines.indexOf("2 requests to 2 operations in 10.0s, 30% of it idle");
        assertThat(summary).describedAs("the first line of the summary is there").isNotNegative();
        assertThat(lines.get(summary + 1))
                .isEqualTo("  opening lap: 2 requests in 850ms, 1 of 2 operations answered 2xx");
    }

    @Test
    void a_run_stopped_from_outside_says_so() {
        report.on(Runs.started(Instant.EPOCH));
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                Runs.attempt("GET /pets", "/pets", 200)));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofSeconds(10), Runs.engine(),
                true));

        List<String> lines = screen.toString().lines().toList();
        assertThat(lines)
                .contains("1 requests to 1 operations in 10.0s, 30% of it idle, cut short")
                .describedAs("what it found until then is said as it would have been")
                .contains("no faults found");
        assertThat(lines).filteredOn(line -> line.contains("cut short")).hasSize(1);
    }

    @Test
    void a_run_the_api_refused_says_so() {
        report.on(Runs.started(Instant.EPOCH));
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                Runs.attempt("GET /pets", "/pets", 401)));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofMillis(100), Runs.engine(),
                false, Optional.of(new Unauthorized(Instant.EPOCH, 1))));

        assertThat(screen.toString().lines().toList())
                .contains("1 requests to 1 operations in 100ms, 30% of it idle, stopped: the API "
                        + "answered 401 to every request of the opening lap");
    }

    @Test
    void a_run_told_to_wait_says_so() {
        report.on(Runs.started(Instant.EPOCH));
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                Runs.attempt("GET /pets", "/pets", 429)));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofMillis(100), Runs.engine(),
                false, Optional.empty(), Optional.of(new Waited(Duration.ofMillis(2500),
                        new Waited.WholeApi(2, Duration.ofSeconds(3)), List.of(
                                told("POST /tans", 9, 54260), told("GET /tans", 1, 1),
                                told("GET /pets", 2, 7), told("DELETE /pets", 3, 0))))));

        assertThat(screen.toString().lines().toList())
                .contains("1 requests to 1 operations in 100ms, 30% of it idle (25% waiting as "
                        + "the API asked)")
                .contains("  told to wait: the whole API 2 times, 3.0s in all; POST /tans 9 "
                        + "times, 1m 0s in all, 54260 turns skipped; GET /tans 1 time, 1m 0s in "
                        + "all, 1 turn skipped; GET /pets 2 times, 1m 0s in all, 7 turns skipped; "
                        + "and 1 more; the run's report names every one");
    }

    @Test
    void a_run_never_told_to_wait_says_nothing() {
        report.on(Runs.started(Instant.EPOCH));
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                Runs.attempt("GET /pets", "/pets", 200)));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofMillis(100), Runs.engine(),
                false, Optional.empty(), Optional.of(Waited.never())));

        assertThat(screen.toString()).doesNotContain("told to wait").doesNotContain("as the API asked");
        // By line, so that the line's end is the line's end on every system.
        assertThat(screen.toString().lines().toList())
                .contains("1 requests to 1 operations in 100ms, 30% of it idle");
    }

    @Test
    void a_run_kept_to_a_rate_says_so() {
        report.on(Runs.started(Instant.EPOCH));
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                Runs.attempt("GET /pets", "/pets", 200)));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofMillis(100),
                new EngineStatistics(20, Duration.ofSeconds(10), Duration.ofSeconds(9),
                        Duration.ofSeconds(1), 1, 4, Duration.ofSeconds(6)),
                false, Optional.empty(), Optional.of(new Waited(Duration.ofSeconds(2),
                        new Waited.WholeApi(1, Duration.ofSeconds(2)), List.of()))));

        assertThat(screen.toString().lines().toList())
                .contains("1 requests to 1 operations in 100ms, 90% of it idle (20% waiting as "
                        + "the API asked, 60% keeping to the rate it was given)");
    }

    @Test
    void a_run_kept_only_to_a_rate_says_only_that() {
        report.on(Runs.started(Instant.EPOCH));
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                Runs.attempt("GET /pets", "/pets", 200)));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofMillis(100),
                new EngineStatistics(20, Duration.ofSeconds(10), Duration.ofSeconds(9),
                        Duration.ofSeconds(1), 1, 4, Duration.ofSeconds(6))));

        assertThat(screen.toString().lines().toList())
                .contains("1 requests to 1 operations in 100ms, 90% of it idle (60% keeping to "
                        + "the rate it was given)");
    }

    private static Waited.ForOperation told(String operation, long times, long skipped) {
        return new Waited.ForOperation(OperationId.of(operation), times, 0,
                Duration.ofMinutes(1), skipped);
    }

    @Test
    void an_opening_lap_cut_short_says_so() {
        TestCase only = TestCase.of(OperationId.of("GET /pets"), List.of());
        report.on(new RunEvent.PhaseStarted(Instant.EPOCH, "opening lap"));
        report.on(new RunEvent.TestCasePlanned(Instant.EPOCH, only));
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH, Runs.answering(only, 200)));
        report.on(new RunEvent.RunFinished(Instant.EPOCH.plusSeconds(2), Duration.ofSeconds(2),
                Runs.engine()));

        assertThat(screen.toString()).contains(
                "  opening lap, cut short: 1 request in 2.0s, 1 of 1 operations answered 2xx");
    }

    @Test
    void a_clean_run_says_so() {
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                Runs.attempt("GET /pets", "/pets", 200)));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofMillis(412), Runs.engine()));

        assertThat(screen.toString()).contains("no faults found");
        assertThat(report.errors()).isZero();
        assertThat(report.warnings()).isZero();
    }

    @Test
    void a_run_that_tested_nothing_says_that_instead() {
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofMillis(412), Runs.engine()));

        assertThat(screen.toString())
                .describedAs("'no faults found' would read as 'this API is fine', which a run that "
                        + "sent nothing has no evidence for")
                .contains("nothing was tested")
                .doesNotContain("no faults found");
    }

    @Test
    void the_summary_names_the_operations_that_could_not_be_tested() {
        report.on(Runs.started(Instant.EPOCH));
        // Not in alphabetical order, so that an order made up on the way would show.
        report.on(skipped("uploadPhoto", "its body can only be sent as multipart/form-data"));
        report.on(skipped("filterPets", "its parameter 'filter' is written in the deepObject style"));
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                Runs.attempt("GET /pets", "/pets", 200)));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofSeconds(10), Runs.engine()));

        // Compared line by line: the report ends a line the way the machine it runs on does.
        List<String> lines = screen.toString().lines().toList();
        int verdict = lines.indexOf("no faults found");
        assertThat(verdict).describedAs("the verdict is there").isNotNegative();
        assertThat(lines.subList(verdict + 1, lines.size())).containsExactly(
                "2 operations could not be tested:",
                "  uploadPhoto: its body can only be sent as multipart/form-data",
                "  filterPets: its parameter 'filter' is written in the deepObject style");
        assertThat(lines).filteredOn(line -> line.contains("uploadPhoto"))
                .describedAs("named once, with the summary, and not also at the moment it was heard")
                .hasSize(1);
    }

    @Test
    void the_summary_says_what_could_not_be_checked() {
        report.on(skipped("uploadPhoto", "its body can only be sent as multipart/form-data"));
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                Runs.attempt("GET /pets", "/pets", 200)));
        report.on(Runs.notJudged("GET /pets", Runs.NO_SHAPE, Runs.NO_TYPE));
        report.on(Runs.notJudged("GET /pets", Runs.NO_SHAPE));
        report.on(Runs.notJudged("GET /vets", Runs.NO_SHAPE, Runs.NO_TYPE));
        report.on(Runs.notJudged("GET /owners", Runs.CUT_SHORT));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofSeconds(10), Runs.engine()));

        List<String> lines = screen.toString().lines().toList();
        int verdict = lines.indexOf("no faults found");
        assertThat(verdict).describedAs("the verdict is there").isNotNegative();
        assertThat(lines.subList(verdict + 1, lines.size())).containsExactly(
                "some replies could not be checked; report.json names their operations:",
                "  the shape of 3 replies, on 2 operations: the document gives no shape",
                "  the content type of 2 replies, on 2 operations: the document declares the status "
                        + "code with no content type",
                "  the shape of 1 reply, on 1 operation: the body was longer than RESTest keeps "
                        + "whole (engine.maxRetainedResponseBytes)",
                "1 operation could not be tested:",
                "  uploadPhoto: its body can only be sent as multipart/form-data");
    }

    @Test
    void ties_are_said_in_a_fixed_order() {
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                Runs.attempt("GET /pets", "/pets", 200)));
        report.on(Runs.notJudged("GET /pets", Runs.NO_TYPE));
        report.on(Runs.notJudged("GET /pets", Runs.CUT_SHORT));
        report.on(Runs.notJudged("GET /pets", Runs.NO_SHAPE));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofSeconds(10), Runs.engine()));

        assertThat(screen.toString().lines().filter(line -> line.contains(" of 1 reply")))
                .extracting(line -> line.substring(0, line.indexOf(" of 1 reply")).trim())
                .containsExactly("the shape", "the shape", "the content type");
        assertThat(screen.toString()).containsSubsequence("the document gives no shape",
                "the body was longer");
    }

    @Test
    void a_run_that_checked_everything_says_nothing_more() {
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                Runs.attempt("GET /pets", "/pets", 200)));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofSeconds(10), Runs.engine()));

        assertThat(screen.toString()).doesNotContain("could not be checked");
    }

    @Test
    void after_a_list_of_faults_the_operations_that_could_not_be_tested_come_last() {
        report.on(skipped("uploadPhoto", "its body can only be sent as multipart/form-data"));
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                Runs.attempt("GET /pets", "/pets", 500)));
        report.on(new RunEvent.FaultFound(Instant.EPOCH, Runs.fellOver()));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofSeconds(10), Runs.engine()));

        List<String> lines = screen.toString().lines().toList();
        int verdict = lines.indexOf("1 error, on 1 operation:");
        assertThat(verdict).describedAs("the verdict is there").isNotNegative();
        assertThat(lines.subList(verdict, lines.size())).containsExactly(
                "1 error, on 1 operation:",
                "  1 x Internal server error  (F100)",
                "        look in the API's log for what failed while it handled the request; the "
                        + "document is not what to fix",
                "1 operation could not be tested:",
                "  uploadPhoto: its body can only be sent as multipart/form-data");
    }

    @Test
    void past_the_setting_the_operations_that_could_not_be_tested_are_counted() {
        StringBuilder screen = new StringBuilder();
        ConsoleReport report = ConsoleReport.to(screen,
                new ReportSettings(5, 1_000, 24L * 1024, 50, 10, 2, 10, 10, 60, true));
        for (String operation : List.of("addPet", "getPet", "updatePet", "deletePet", "listPets")) {
            report.on(skipped(operation, "the reason " + operation + " could not be tested"));
        }
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofMillis(412), Runs.engine()));

        List<String> lines = screen.toString().lines().toList();
        int verdict = lines.indexOf("nothing was tested");
        assertThat(verdict).describedAs("the verdict is there").isNotNegative();
        assertThat(lines.subList(verdict + 1, lines.size())).containsExactly(
                "5 operations could not be tested:",
                "  addPet: the reason addPet could not be tested",
                "  getPet: the reason getPet could not be tested",
                "  ... and 3 more; the run's report names every one");
    }

    @Test
    void told_to_name_none_the_count_and_the_report_are_still_given() {
        StringBuilder screen = new StringBuilder();
        ConsoleReport report = ConsoleReport.to(screen,
                new ReportSettings(5, 1_000, 24L * 1024, 50, 10, 0, 10, 10, 60, true));
        report.on(skipped("uploadPhoto", "its body can only be sent as multipart/form-data"));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofMillis(412), Runs.engine()));

        assertThat(screen.toString().lines().toList())
                .endsWith("1 operation could not be tested:",
                        "  the run's report names every one")
                .noneMatch(line -> line.contains("uploadPhoto"));
    }

    @Test
    void pushing_and_changed_requests_are_counted_by_what_they_say() {
        Mutation change = new Mutation(InteractionId.generate(), "dropRequired",
                ParameterLocation.QUERY, "limit", "left out 'limit'");
        List<TestCase> sent = List.of(
                TestCase.of(OperationId.of("listPets"), List.of()),
                TestCase.of(OperationId.of("listPets"), List.of(), Optional.empty(),
                        Intent.PUSHING),
                TestCase.changed(OperationId.of("listPets"), List.of(), Optional.empty(),
                        Intent.REFUSAL_EXPECTED, change),
                TestCase.changed(OperationId.of("listPets"), List.of(), Optional.empty(),
                        Intent.UNKNOWN, change));
        for (TestCase each : sent) {
            report.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                    Runs.answering(each, 400)));
        }
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofMillis(412), Runs.engine()));

        assertThat(screen.toString())
                .contains("  1 of them were pushing at the API with values nobody sensible would "
                        + "send, which accounts for some of the 4 refusals above")
                .describedAs("every changed request is counted, whatever it expected")
                .contains("  2 of them changed one thing in a request the API had accepted"
                        + System.lineSeparator());
    }

    @Test
    void steps_of_sequences_are_counted_by_shape() {
        InteractionId creation = InteractionId.generate();
        TestCase refused = step("addPet", SequenceStep.first("deleteTwice",
                "create a thing to delete twice"));
        List<TestCase> accepted = List.of(
                step("addPet", SequenceStep.first("readAfterDelete",
                        "create a thing to read after deleting it")),
                step("deletePet", new SequenceStep("readAfterDelete", 3, List.of(creation),
                        "delete it")),
                step("addPet", SequenceStep.first("createTwice",
                        "create a thing, to send the same creation again")),
                TestCase.of(OperationId.of("listPets"), List.of()));
        for (TestCase each : accepted) {
            report.on(new RunEvent.InteractionCompleted(Instant.EPOCH, Runs.answering(each, 200)));
        }
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH, Runs.answering(refused, 400)));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofMillis(412), Runs.engine()));

        assertThat(screen.toString())
                .describedAs("a creation the API refused made nothing to ask about, so it is no "
                        + "step of a series, and is only said to have been refused")
                .contains("  3 of them were steps of 2 series about a thing the run created: "
                        + "readAfterDelete 2, createTwice 1; 1 creation(s) meant to begin one "
                        + "were not accepted");
    }

    @Test
    void no_sequence_began_when_every_creation_was_refused() {
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH, Runs.answering(step("addPet",
                SequenceStep.first("createTwice", "create a thing, to send the same creation "
                        + "again")), 400)));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofMillis(412), Runs.engine()));

        assertThat(screen.toString())
                .contains("  1 creation(s) meant to begin a series about a thing the run created "
                        + "were not accepted, so no series began")
                .doesNotContain("steps of");
    }

    @Test
    void a_fault_found_by_a_step_says_which_step() {
        TestCase readAgain = TestCase.stepOf(OperationId.of("getPet"), List.of(), Optional.empty(),
                Intent.REFUSAL_EXPECTED, new SequenceStep("readAfterDelete", 4,
                        List.of(InteractionId.generate(), InteractionId.generate()),
                        "read it again: the API said it deleted it, so it should be gone"));

        report.on(new RunEvent.FaultFound(Instant.EPOCH, Finding.of(WfcFault.HTTP_STATUS_500,
                Runs.answering(readAgain, 500), "the API answered 500")));

        List<String> lines = screen.toString().lines().toList();
        int said = lines.indexOf("         step 4 of a readAfterDelete series: read it again: the "
                + "API said it deleted it, so it should be gone. The command below sends this step "
                + "alone, without the ones before it");
        assertThat(said)
                .describedAs("the command on its own reads a thing nobody deleted, and would not "
                        + "answer the same, so the fault says which step it was: %s", lines)
                .isNotNegative();
        assertThat(lines.get(said + 1)).describedAs("just above the command it is about")
                .startsWith("         curl ");
    }

    @Test
    void a_fault_found_by_a_first_step_is_printed_like_any_other() {
        TestCase creation = step("addPet", SequenceStep.first("createTwice",
                "create a thing, to send the same creation again"));

        report.on(new RunEvent.FaultFound(Instant.EPOCH, Finding.of(WfcFault.HTTP_STATUS_500,
                Runs.answering(creation, 500), "the API answered 500")));

        assertThat(screen.toString())
                .contains("curl ")
                .doesNotContain("step 1 of")
                .doesNotContain("without the ones before it");
    }

    @Test
    void a_run_without_sequences_says_nothing_about_them() {
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                Runs.attempt("GET /pets", "/pets", 200)));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofMillis(412), Runs.engine()));

        assertThat(screen.toString()).doesNotContain("series");
    }

    @Test
    void a_run_that_skipped_nothing_says_nothing_about_skipping() {
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                Runs.attempt("GET /pets", "/pets", 200)));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofMillis(412), Runs.engine()));

        assertThat(screen.toString()).doesNotContain("could not be tested");
    }

    @Test
    void the_summary_repeats_the_dictionaries_refused() {
        report.on(Runs.started(Instant.EPOCH));
        report.on(new RunEvent.DictionaryRead(Instant.EPOCH, "fuzzing", "built in"));
        report.on(new RunEvent.DictionaryRefused(Instant.EPOCH, "ids.yaml",
                "ids.yaml: what is written under 'GET /oops' is not an object"));
        report.on(skipped("uploadPhoto", "its body can only be sent as multipart/form-data"));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofMillis(412), Runs.engine()));

        assertThat(screen.toString().lines().toList()).endsWith(
                "1 operation could not be tested:",
                "  uploadPhoto: its body can only be sent as multipart/form-data",
                "1 list of values could not be read, so none of its values were sent:",
                "  ids.yaml: what is written under 'GET /oops' is not an object");
    }

    @Test
    void every_dictionary_refused_is_named() {
        report.on(new RunEvent.DictionaryRead(Instant.EPOCH, "petshop-ids", "ids.yaml"));
        report.on(new RunEvent.DictionaryRefused(Instant.EPOCH, "a.yaml", "a.yaml: first"));
        report.on(new RunEvent.DictionaryRefused(Instant.EPOCH, "b.yaml", "b.yaml: second"));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofMillis(412), Runs.engine()));

        assertThat(screen.toString().lines().toList())
                .endsWith("2 lists of values could not be read, so none of their values were sent:",
                        "  a.yaml: first",
                        "  b.yaml: second")
                .noneMatch(line -> line.contains("petshop-ids"));
    }

    @Test
    void a_reason_on_several_lines_stays_indented() {
        report.on(new RunEvent.DictionaryRefused(Instant.EPOCH, "ids.yaml",
                "ids.yaml could not be read: while parsing\n in 'reader', line 1\n        ^"));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofMillis(412), Runs.engine()));

        assertThat(screen.toString().lines().toList()).endsWith(
                "  ids.yaml could not be read: while parsing",
                "   in 'reader', line 1",
                "          ^");
    }

    private static TestCase step(String operation, SequenceStep step) {
        return TestCase.stepOf(OperationId.of(operation), List.of(), Optional.empty(),
                Intent.UNKNOWN, step);
    }

    private static RunEvent.OperationSkipped skipped(String operation, String reason) {
        return new RunEvent.OperationSkipped(Instant.EPOCH, OperationId.of(operation), reason);
    }

    @Test
    void a_duration_reads_the_way_people_say_it() {
        assertThat(ConsoleReport.readable(Duration.ofMillis(412))).isEqualTo("412ms");
        assertThat(ConsoleReport.readable(Duration.ofMillis(6400))).isEqualTo("6.4s");
        assertThat(ConsoleReport.readable(Duration.ofSeconds(124))).isEqualTo("2m 4s");
    }
}
