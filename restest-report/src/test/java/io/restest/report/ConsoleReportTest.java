package io.restest.report;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.event.RunEvent;
import io.restest.core.execution.Interaction;
import io.restest.core.oracle.FaultCategory;
import io.restest.core.oracle.Finding;
import io.restest.core.settings.CheckSettings;
import io.restest.core.settings.ReportSettings;
import io.restest.core.settings.Settings;
import java.io.Flushable;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ConsoleReportTest {

    private final StringBuilder screen = new StringBuilder();
    private final ConsoleReport report = ConsoleReport.to(screen);

    @Test
    @DisplayName("how many faults belong on a screen is a setting: told two, it prints two and "
            + "says so, while still counting every one of them")
    void how_many_faults_reach_the_screen_is_a_setting() {
        StringBuilder screen = new StringBuilder();
        ConsoleReport report = ConsoleReport.to(screen,
                new ReportSettings(5, 1_000, 24L * 1024, 2, 2, 5, 10, 10, 60, true));

        for (int found = 0; found < 6; found++) {
            report.on(new RunEvent.FaultFound(Instant.EPOCH, Runs.fellOver()));
        }

        assertThat(screen.toString().split(Pattern.quote("(F100)"), -1).length - 1)
                .describedAs("two written out, and the line that says the screen has stopped "
                        + "being the right place for them")
                .isEqualTo(2);
        assertThat(report.errors())
                .describedAs("the count is of all of them, printed or not")
                .isEqualTo(6);
    }

    @Test
    @DisplayName("what the command says before the run begins comes straight under the line naming "
            + "the API, exactly as it was given")
    void what_the_command_says_first_comes_under_the_first_line() {
        StringBuilder screen = new StringBuilder();
        String introduction = "4 of 4 operations can be tested, seed 1, budget 1s"
                + System.lineSeparator() + System.lineSeparator();
        ConsoleReport report = ConsoleReport.to(screen, ReportSettings.defaults(),
                CheckSettings.defaults(), introduction);

        report.on(Runs.started(Instant.EPOCH));

        assertThat(screen.toString()).isEqualTo("RESTest testing Pets at " + Runs.BASE
                + System.lineSeparator() + System.lineSeparator() + introduction);
    }

    @Test
    @DisplayName("what the command says first reaches the screen the moment the run begins")
    void what_the_command_says_first_is_sent_on_its_way_at_once() {
        BufferedScreen terminal = new BufferedScreen();
        ConsoleReport live = ConsoleReport.to(terminal, ReportSettings.defaults(),
                CheckSettings.defaults(),
                "4 of 4 operations can be tested, seed 1, budget 1s" + System.lineSeparator());

        live.on(Runs.started(Instant.EPOCH));

        assertThat(terminal.shown())
                .describedAs("this report prints the count now, so sending it on its way is this "
                        + "report's job too: a count left in a buffer is one nobody watching can see")
                .contains("4 of 4 operations can be tested");
    }

    @Test
    @DisplayName("an introduction whose last line is left open does not carry the next line on")
    void an_introduction_left_open_is_closed() {
        StringBuilder screen = new StringBuilder();
        ConsoleReport report = ConsoleReport.to(screen, ReportSettings.defaults(),
                CheckSettings.defaults(), "4 of 4 operations can be tested");

        report.on(Runs.started(Instant.EPOCH));
        report.on(new RunEvent.FaultFound(Instant.EPOCH, Runs.fellOver()));

        assertThat(screen.toString().lines().toList())
                .contains("4 of 4 operations can be tested")
                .anySatisfy(line -> assertThat(line).startsWith("error    "));
    }

    @Test
    @DisplayName("a fault is printed with its kind, its operation, what is wrong, and a command")
    void a_fault_is_printed_with_everything_needed_to_check_it() {
        report.on(new RunEvent.FaultFound(Instant.EPOCH, Runs.fellOver()));

        assertThat(screen.toString())
                .contains("F100")
                .contains("GET /pets - GET https://api.example/pets")
                .contains("the API answered 500")
                .contains("curl -i -X GET 'https://api.example/pets'");
    }

    @Test
    @DisplayName("an error is printed first as an error, in RESTest's own words, with the "
            + "catalogue's number after them and every line under it in one column")
    void an_error_reads_as_an_error() {
        report.on(new RunEvent.FaultFound(Instant.EPOCH, Runs.fellOver()));

        assertThat(screen.toString().lines().toList()).containsExactly(
                "error    Internal server error  (F100)",
                "         GET /pets - GET https://api.example/pets  ->  500",
                "         the API answered 500, so it fell over while handling this request",
                "         curl -i -X GET 'https://api.example/pets' -H 'Accept: application/json'",
                "");
        assertThat(screen.toString())
                .describedAs("the catalogue's name is for comparing tools, not for reading")
                .doesNotContain("HTTP Status 500");
    }

    @Test
    @DisplayName("a warning is printed first as a warning, its title in the same column as an "
            + "error's")
    void a_warning_reads_as_a_warning() {
        report.on(new RunEvent.FaultFound(Instant.EPOCH,
                Runs.undeclaredStatus(Runs.attempt("GET /pets", "/pets", 404))));

        assertThat(screen.toString().lines().toList()).startsWith(
                "warning  Undeclared status code  (F920)",
                "         GET /pets - GET https://api.example/pets  ->  404",
                "         the API answered 404, which the document does not declare for this "
                        + "operation; it declares 200");
    }

    @Test
    @DisplayName("a fault says what the API answered, which is the first thing anybody asks")
    void a_fault_says_what_came_back() {
        report.on(new RunEvent.FaultFound(Instant.EPOCH, Runs.fellOver()));

        assertThat(screen.toString())
                .describedAs("a developer reads a status code before anything else, and until now "
                        + "this line named the request and never what came back to it")
                .contains("GET /pets - GET https://api.example/pets  ->  500");
    }

    @Test
    @DisplayName("an attempt that got no reply says so rather than showing a code it never got")
    void an_attempt_with_no_reply_says_so() {
        report.on(new RunEvent.FaultFound(Instant.EPOCH, Runs.neverAnswered("GET /gone")));

        assertThat(screen.toString())
                .describedAs("getting nothing back is probably the worst thing an API can do, and "
                        + "it has no status code; inventing a zero would state something false")
                .contains("->  no reply");
    }

    @Test
    @DisplayName("the particular disagreements are listed under the fault")
    void the_details_are_listed() {
        report.on(new RunEvent.FaultFound(Instant.EPOCH, Runs.wrongShape(2)));

        assertThat(screen.toString())
                .contains("/field0: string found, integer expected")
                .contains("/field1: string found, integer expected");
    }

    @Test
    @DisplayName("a fault with very many disagreements is cut short, saying how many remain")
    void a_long_list_of_details_is_cut_short() {
        report.on(new RunEvent.FaultFound(Instant.EPOCH, Runs.wrongShape(25)));

        assertThat(screen.toString())
                .contains("/field9: ")
                .doesNotContain("/field10: ")
                .contains("... and 15 more");
    }

    @Test
    @DisplayName("how many particulars are printed under a fault is a setting")
    void how_many_details_are_printed_is_a_setting() {
        StringBuilder screen = new StringBuilder();
        ConsoleReport report = ConsoleReport.to(screen,
                new ReportSettings(5, 1_000, 24L * 1024, 50, 10, 5, 2, 10, 60, true));

        report.on(new RunEvent.FaultFound(Instant.EPOCH, Runs.wrongShape(25)));

        assertThat(screen.toString())
                .contains("/field1: ")
                .doesNotContain("/field2: ")
                .contains("... and 23 more");
    }

    @Test
    @DisplayName("a run finding the same fault over and over stops filling the screen with it")
    void very_many_faults_stop_being_printed_but_are_still_counted() {
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                Runs.attempt("GET /pets", "/pets", 500)));
        for (int found = 0; found < 120; found++) {
            report.on(new RunEvent.FaultFound(Instant.EPOCH, Runs.fellOver()));
        }
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofSeconds(10), Runs.engine()));

        String printed = screen.toString();
        assertThat(printed.split(Pattern.quote("(F100)"), -1).length - 1)
                .describedAs("the screen holds the first 50 faults and the summary line, not 120")
                .isEqualTo(51);
        assertThat(printed)
                .describedAs("and it says why it stopped, rather than quietly losing them")
                .contains("... more faults are being found");
        assertThat(printed)
                .describedAs("while the count at the end is of every one of them")
                .contains("120 errors, on 1 operation:")
                .contains("120 x Internal server error  (F100)");
        assertThat(report.errors()).isEqualTo(120);
        assertThat(report.warnings()).isZero();
    }

    @Test
    @DisplayName("a planned test that was never sent is not printed")
    void a_plan_is_not_news() {
        report.on(new RunEvent.TestCasePlanned(Instant.EPOCH,
                Runs.attempt("GET /pets", "/pets", 200).testCase()));

        assertThat(screen.toString()).isEmpty();
    }

    @Test
    @DisplayName("a fault reaches the screen the moment it is found, not when the run ends")
    void a_fault_is_sent_on_its_way_as_soon_as_it_is_printed() {
        BufferedScreen terminal = new BufferedScreen();
        ConsoleReport live = ConsoleReport.to(terminal);

        live.on(new RunEvent.FaultFound(Instant.EPOCH, Runs.fellOver()));

        assertThat(terminal.shown())
                .describedAs("the terminal only shows what has actually been sent to it; a fault "
                        + "left sitting in the buffer is a fault nobody watching the run can see, "
                        + "which is what printing them one at a time was for")
                .contains("F100");
    }

    private static final class BufferedScreen implements Appendable, Flushable {

        private final StringBuilder waiting = new StringBuilder();
        private final StringBuilder shown = new StringBuilder();

        @Override
        public Appendable append(CharSequence text) {
            waiting.append(text);
            return this;
        }

        @Override
        public Appendable append(CharSequence text, int start, int end) {
            waiting.append(text, start, end);
            return this;
        }

        @Override
        public Appendable append(char character) {
            waiting.append(character);
            return this;
        }

        @Override
        public void flush() {
            shown.append(waiting);
            waiting.setLength(0);
        }

        String shown() {
            return shown.toString();
        }
    }

    @Test
    @DisplayName("the summary says the errors first and then the warnings, each kind with what to "
            + "look at, and that the warnings did not fail the run")
    void the_summary_says_errors_then_warnings() {
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                Runs.attempt("GET /pets", "/pets", 500)));
        report.on(new RunEvent.FaultFound(Instant.EPOCH,
                Runs.undeclaredStatus(Runs.attempt("getPet", "/pets/1", 404))));
        report.on(new RunEvent.FaultFound(Instant.EPOCH,
                Runs.undeclaredStatus(Runs.attempt("addPet", "/pets", 409))));
        report.on(new RunEvent.FaultFound(Instant.EPOCH, Runs.fellOver()));
        report.on(new RunEvent.FaultFound(Instant.EPOCH, Runs.wrongShape("getPet")));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofSeconds(10), Runs.engine()));

        List<String> lines = screen.toString().lines().toList();
        int verdict = lines.indexOf("1 error, on 1 operation:");
        assertThat(verdict).describedAs("the errors come first, though a warning was found first")
                .isNotNegative();
        assertThat(lines.subList(verdict, lines.size())).containsExactly(
                "1 error, on 1 operation:",
                "  1 x Internal server error  (F100)",
                "        look in the API's log for what failed while it handled the request; the "
                        + "document is not what to fix",
                "3 warnings, on 2 operations, which do not fail the run (checks.failOnWarnings):",
                "  2 x Undeclared status code  (F920)",
                "        declare the status code for the operation in the document, or stop the "
                        + "API answering it",
                "  1 x Reply off schema  (F200)",
                "        the API and its document disagree about the reply's body: compare the "
                        + "places listed with the document, and fix whichever is wrong");
        assertThat(report.errors()).isEqualTo(1);
        assertThat(report.warnings()).isEqualTo(3);
    }

    @Test
    @DisplayName("a run that found only warnings counts them with no line of errors, and says how to "
            + "make them fail it")
    void a_run_with_only_warnings_says_they_do_not_fail_it() {
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                Runs.attempt("GET /pets/{petId}", "/pets/7", 200)));
        report.on(new RunEvent.FaultFound(Instant.EPOCH, Runs.wrongShape(0)));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofSeconds(10), Runs.engine()));

        assertThat(screen.toString())
                .contains("1 warning, on 1 operation, which does not fail the run "
                        + "(checks.failOnWarnings):")
                .doesNotContain(" error")
                .doesNotContain("no faults found");
        assertThat(report.errors()).isZero();
    }

    @Test
    @DisplayName("told that warnings fail the run, the summary says they did")
    void told_that_warnings_fail_the_run_it_says_so() {
        StringBuilder screen = new StringBuilder();
        ConsoleReport report = ConsoleReport.to(screen, ReportSettings.defaults(),
                Settings.from(Map.of("checks.failOnWarnings", "true")).checks(), "");

        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                Runs.attempt("GET /pets/{petId}", "/pets/7", 200)));
        report.on(new RunEvent.FaultFound(Instant.EPOCH, Runs.wrongShape(0)));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofSeconds(10), Runs.engine()));

        assertThat(screen.toString())
                .contains("1 warning, on 1 operation, which fails the run, as "
                        + "checks.failOnWarnings asks:");
    }

    @Test
    @DisplayName("one reply that is both an error and a warning is counted in both")
    void one_reply_can_be_an_error_and_a_warning() {
        Interaction accepted = Runs.attempt("addPet", "/pets", 202);
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH, accepted));
        report.on(new RunEvent.FaultFound(Instant.EPOCH, Runs.acceptedBroken(accepted)));
        report.on(new RunEvent.FaultFound(Instant.EPOCH, Runs.undeclaredStatus(accepted)));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofSeconds(10), Runs.engine()));

        assertThat(screen.toString())
                .contains("error    Invalid data accepted  (F206)")
                .contains("warning  Undeclared status code  (F920)")
                .contains("1 error, on 1 operation:")
                .contains("  1 x Invalid data accepted  (F206)")
                .contains("1 warning, on 1 operation, which does not fail the run");
        assertThat(report.errors()).isEqualTo(1);
        assertThat(report.warnings()).isEqualTo(1);
    }

    @Test
    @DisplayName("a kind RESTest has no words for is an error under its own name, with no line of "
            + "advice under it")
    void a_kind_with_no_advice_has_no_second_line() {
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
        report.on(new RunEvent.InteractionCompleted(Instant.EPOCH,
                Runs.attempt("GET /pets", "/pets", 200)));
        report.on(new RunEvent.FaultFound(Instant.EPOCH, Finding.of(somebodyElses,
                Runs.attempt("GET /pets", "/pets", 200), "something somebody else's rule saw")));
        report.on(new RunEvent.RunFinished(Instant.EPOCH, Duration.ofSeconds(10), Runs.engine()));

        List<String> lines = screen.toString().lines().toList();
        assertThat(lines).contains("error    Somebody Else's Kind  (F950)");
        int verdict = lines.indexOf("1 error, on 1 operation:");
        assertThat(lines.subList(verdict, lines.size())).containsExactly(
                "1 error, on 1 operation:",
                "  1 x Somebody Else's Kind  (F950)");
    }

    @Test
    @DisplayName("warnings found first take only their share of the screen, so errors found later "
            + "are still printed, and each limit is said once")
    void warnings_found_first_leave_room_for_errors() {
        for (int found = 0; found < 30; found++) {
            report.on(new RunEvent.FaultFound(Instant.EPOCH,
                    Runs.undeclaredStatus(Runs.attempt("getPet", "/pets/1", 404))));
        }
        for (int found = 0; found < 60; found++) {
            report.on(new RunEvent.FaultFound(Instant.EPOCH, Runs.fellOver()));
        }

        String printed = screen.toString();
        assertThat(printed.split("warning  Undeclared status code", -1).length - 1)
                .describedAs("ten warnings, as report.warningsShownOnTheConsole says")
                .isEqualTo(10);
        assertThat(printed.split("error    Internal server error", -1).length - 1)
                .describedAs("and errors until fifty faults in all")
                .isEqualTo(40);
        assertThat(printed.split("more warnings are being found", -1).length - 1).isEqualTo(1);
        assertThat(printed.split("more faults are being found", -1).length - 1).isEqualTo(1);
        assertThat(printed.indexOf("more warnings are being found"))
                .isLessThan(printed.indexOf("error    Internal server error"));
    }

    @Test
    @DisplayName("room for more warnings than faults leaves the number of faults as the limit")
    void the_number_of_faults_is_the_limit_however_many_warnings_may_be_printed() {
        StringBuilder screen = new StringBuilder();
        ConsoleReport report = ConsoleReport.to(screen,
                new ReportSettings(5, 1_000, 24L * 1024, 3, 100, 5, 10, 10, 60, true));

        for (int found = 0; found < 8; found++) {
            report.on(new RunEvent.FaultFound(Instant.EPOCH,
                    Runs.undeclaredStatus(Runs.attempt("getPet", "/pets/1", 404))));
        }

        assertThat(screen.toString().split(Pattern.quote("(F920)"), -1).length - 1).isEqualTo(3);
        assertThat(screen.toString())
                .contains("more faults are being found")
                .doesNotContain("more warnings are being found");
    }
}
