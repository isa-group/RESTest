package io.restest.report;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.event.RunEvent;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.SequenceStep;
import io.restest.core.execution.TestCase;
import io.restest.core.oracle.Finding;
import io.restest.core.oracle.WfcFault;
import io.restest.core.settings.CheckSettings;
import io.restest.core.settings.ReportSettings;
import java.io.Flushable;
import java.time.Duration;
import java.time.Instant;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class ConsoleReportTest {

    private final StringBuilder screen = new StringBuilder();
    private final ConsoleReport report = ConsoleReport.to(screen);

    @Test
    void the_introduction_is_flushed_when_the_run_starts() {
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
    void a_fault_found_by_a_first_step_is_printed_like_any_other() {
        TestCase creation = Runs.stepOf("addPet", SequenceStep.first("createTwice",
                "create a thing, to send the same creation again"));

        report.on(new RunEvent.FaultFound(Instant.EPOCH, Finding.of(WfcFault.HTTP_STATUS_500,
                Runs.answering(creation, 500), "the API answered 500")));

        assertThat(screen.toString())
                .contains("curl ")
                .doesNotContain("step 1 of")
                .doesNotContain("without the ones before it");
    }

    @Test
    void a_fault_is_flushed_as_soon_as_it_is_printed() {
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
