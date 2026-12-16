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
package io.restest.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.cli.RunEnding.OurOwnFailures;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RunEndingTest {

    private static final String ADDRESS = "http://localhost:8080";
    private static final String NOT_KEPT =
            "the run itself was not kept; pass --store to keep every request and reply";

    @TempDir
    Path directory;

    private final StringWriter screen = new StringWriter();
    private final StringWriter problems = new StringWriter();

    // An ordinary run: fifty requests, each answered, and nothing wrong. Each test changes what it
    // is about.
    private long sent = 50;
    private long answered = 50;
    private long noReplyInTime;
    private long notGenerated;
    private long notAssembled;
    private long stillOwed;
    private long lost;
    private Optional<Throwable> firstLoss = Optional.empty();
    private OurOwnFailures ours = new OurOwnFailures(0, 0, 0, 0);
    private boolean runKept;
    private boolean replacedAKeptRun;
    private long repliesRepeatingAKey;
    private UnaryOperator<String> hidingKeys = UnaryOperator.identity();
    private Optional<Duration> stoppedAfter = Optional.empty();
    private Optional<String> refusedLap = Optional.empty();

    @BeforeEach
    void writeTheReports() throws IOException {
        Files.write(directory.resolve("report.json"), new byte[700]);
        Files.write(directory.resolve("report.html"), new byte[2560]);
    }

    @Test
    @DisplayName("an ordinary run says where its reports are, how big each is, and that it was not "
            + "kept")
    void an_ordinary_run() {
        print(ending());

        assertThat(outLines()).containsExactly(reportLine(), pageLine(), NOT_KEPT);
        assertThat(errLines()).isEmpty();
    }

    @Test
    @DisplayName("a kept run says where it was stored, and that it replaced an earlier one")
    void a_kept_run_that_replaced_another() throws IOException {
        keepTheRun(3 * 1024 * 1024);
        replacedAKeptRun = true;

        print(ending());

        assertThat(outLines()).containsExactly(reportLine(), pageLine(),
                "run stored in " + directory.resolve("run.sqlite") + " (3.0 MiB)",
                "a run kept in " + directory + " by an earlier command was replaced");
        assertThat(errLines()).isEmpty();
    }

    @Test
    @DisplayName("a report that is not there to be measured is named without a size")
    void a_report_that_cannot_be_measured() throws IOException {
        Files.delete(directory.resolve("report.json"));

        print(ending());

        assertThat(outLines()).containsExactly(
                "report written to " + directory.resolve("report.json"), pageLine(), NOT_KEPT);
    }

    @Test
    @DisplayName("test cases that could not be built are counted together, whatever stopped them")
    void test_cases_not_built() {
        notGenerated = 3;
        notAssembled = 2;

        print(ending());

        assertThat(outLines()).containsExactly("5 test case(s) could not be built and were skipped",
                reportLine(), pageLine(), NOT_KEPT);
        assertThat(errLines()).isEmpty();
    }

    @Test
    @DisplayName("answers still owed at the end of the budget are counted as never answered")
    void answers_still_owed_at_the_deadline() {
        answered = 46;
        stillOwed = 4;

        print(ending());

        assertThat(errLines()).containsExactly("restest: 4 request(s) were never answered and the "
                + "run stopped waiting for them, so they are missing from what is reported above");
        assertThat(outLines()).containsExactly(reportLine(), pageLine(), NOT_KEPT);
    }

    @Test
    @DisplayName("a run stopped from outside says so first, then what it stopped waiting for, and "
            + "still names its files")
    void answers_still_owed_when_stopped() {
        answered = 46;
        stillOwed = 4;
        stoppedAfter = Optional.of(Duration.ofMillis(12_340));

        RunEnding ending = ending();
        print(ending);

        assertThat(ending.exitCode()).describedAs("the premise: the run was stopped")
                .isEqualTo(130);
        assertThat(errLines()).containsExactly(
                "restest: the run was stopped from outside after 12.3s of its 300s budget; what is "
                        + "reported above, and in report.json, is what it found until then",
                "restest: 4 request(s) were still unanswered when the run stopped waiting for "
                        + "them, at most 1500ms after it was stopped (schedule.interruptGrace), so "
                        + "they are missing from what is reported above");
        assertThat(outLines()).containsExactly(reportLine(), pageLine(), NOT_KEPT);
    }

    @Test
    @DisplayName("requests lost with nothing to show for it are counted as a fault of RESTest")
    void requests_lost_with_no_failure_to_show() {
        answered = 47;
        lost = 3;

        print(ending());

        assertThat(errLines()).containsExactly("restest: 3 request(s) were lost by RESTest itself, "
                + "on their way to the API or back, and are missing from what is reported above; "
                + "this is a fault of RESTest rather than of the API");
        assertThat(outLines()).containsExactly(reportLine(), pageLine(), NOT_KEPT);
    }

    @Test
    @DisplayName("a run that lost every request says why it stopped early, and does not blame the "
            + "address")
    void every_request_lost() {
        answered = 0;
        lost = 50;

        RunEnding ending = ending();
        print(ending);

        assertThat(ending.exitCode()).describedAs("the premise: RESTest failed").isEqualTo(4);
        assertThat(errLines()).containsExactly("restest: 50 request(s) were lost by RESTest "
                + "itself, on their way to the API or back, and are missing from what is reported "
                + "above; this is a fault of RESTest rather than of the API. Not one request was "
                + "answered, and a run stops sending, at the end of the round it is in, once as "
                + "many as can be in flight have gone unanswered");
    }

    @Test
    @DisplayName("a run where the rest of the requests got no answer either names the address too, "
            + "and shows the first failure with every key hidden")
    void some_requests_lost_and_the_rest_not_answered() {
        answered = 0;
        lost = 30;
        stillOwed = 5;
        firstLoss = Optional.of(new IllegalStateException("sent with my-key"));
        hidingKeys = text -> text.replace("my-key", "REDACTED-AUTH");

        print(ending());

        assertThat(errLines().get(1)).isEqualTo("restest: 30 request(s) were lost by RESTest "
                + "itself, on their way to the API or back, and are missing from what is reported "
                + "above; this is a fault of RESTest rather than of the API. Not one request was "
                + "answered, and a run stops sending, at the end of the round it is in, once as "
                + "many as can be in flight have gone unanswered; the other 15 ended without an "
                + "answer - refused, reset, timed out, or never sent at all - so check " + ADDRESS
                + " as well. The first went wrong like this:");
        assertThat(errLines().get(2))
                .isEqualTo("java.lang.IllegalStateException: sent with REDACTED-AUTH");
        assertThat(errLines().get(3)).startsWith("\tat " + RunEndingTest.class.getName());
        assertThat(problems.toString()).doesNotContain("my-key");
    }

    @Test
    @DisplayName("a failure whose keys cannot be hidden is named by its class alone")
    void a_failure_that_cannot_be_shown() {
        answered = 49;
        lost = 1;
        firstLoss = Optional.of(new IllegalStateException("sent with my-key"));
        hidingKeys = text -> {
            throw new StackOverflowError();
        };

        print(ending());

        assertThat(errLines()).containsExactly("restest: 1 request(s) were lost by RESTest itself, "
                        + "on their way to the API or back, and are missing from what is reported "
                        + "above; this is a fault of RESTest rather than of the API. The first "
                        + "went wrong like this:",
                "java.lang.IllegalStateException (the rest of it could not be written out)");
        assertThat(outLines())
                .describedAs("the run still says what it wrote")
                .containsExactly(reportLine(), pageLine(), NOT_KEPT);
    }

    @Test
    @DisplayName("one reply that repeated a key is said in the singular")
    void one_reply_repeated_a_key() {
        repliesRepeatingAKey = 1;

        print(ending());

        assertThat(outLines()).containsExactly("1 reply repeated a key back; it is hidden there "
                + "too, and the check of replies against the document passes over whatever the "
                + "hiding changed", reportLine(), pageLine(), NOT_KEPT);
    }

    @Test
    @DisplayName("several replies that repeated a key are said in the plural")
    void several_replies_repeated_a_key() {
        repliesRepeatingAKey = 2;

        print(ending());

        assertThat(outLines()).first().isEqualTo("2 replies repeated a key back; it is hidden "
                + "there too, and the check of replies against the document passes over whatever "
                + "the hiding changed");
    }

    @Test
    @DisplayName("a run in which only rules failed answers 4, and still names every file it wrote")
    void only_rules_failed() throws IOException {
        ours = new OurOwnFailures(0, 40, 2, 0);
        keepTheRun(100);

        RunEnding ending = ending();
        print(ending);

        assertThat(ending.exitCode()).isEqualTo(4);
        assertThat(errLines()).containsExactly(twoRulesFailed());
        assertThat(outLines()).containsExactly(reportLine(), pageLine(),
                "run stored in " + directory.resolve("run.sqlite") + " (100 bytes)");
    }

    @Test
    @DisplayName("a run in which a listener failed answers 4, and names no file, since one may be "
            + "missing")
    void a_listener_failed() throws IOException {
        ours = new OurOwnFailures(1, 0, 0, 0);
        keepTheRun(100);
        replacedAKeptRun = true;

        RunEnding ending = ending();
        print(ending);

        assertThat(ending.exitCode()).isEqualTo(4);
        assertThat(errLines()).containsExactly("restest: 1 listener(s) failed and 0 event(s) never "
                + "arrived, so what is printed above may be incomplete and the files may not have "
                + "been written");
        assertThat(outLines()).isEmpty();
    }

    @Test
    @DisplayName("a run in which an event never arrived answers 4, and names no file either")
    void an_event_never_arrived() throws IOException {
        ours = new OurOwnFailures(0, 0, 0, 7);
        keepTheRun(100);
        replacedAKeptRun = true;

        RunEnding ending = ending();
        print(ending);

        assertThat(ending.exitCode()).isEqualTo(4);
        assertThat(errLines()).containsExactly("restest: 0 listener(s) failed and 7 event(s) never "
                + "arrived, so what is printed above may be incomplete and the files may not have "
                + "been written");
        assertThat(outLines()).isEmpty();
    }

    @Test
    @DisplayName("a run in which rules and a listener failed says both, the rules first, and names "
            + "no file")
    void rules_and_a_listener_failed() {
        ours = new OurOwnFailures(1, 40, 2, 0);

        RunEnding ending = ending();
        print(ending);

        assertThat(ending.exitCode()).describedAs("the premise: RESTest failed").isEqualTo(4);
        assertThat(errLines()).containsExactly(twoRulesFailed(), "restest: 1 listener(s) failed "
                + "and 0 event(s) never arrived, so what is printed above may be incomplete and "
                + "the files may not have been written");
        assertThat(outLines()).isEmpty();
    }

    @Test
    @DisplayName("a run whose document gave no request that could be sent blames the document, not "
            + "the address")
    void nothing_could_be_built() {
        sent = 0;
        answered = 0;
        notGenerated = 3;
        notAssembled = 2;

        RunEnding ending = ending();
        print(ending);

        assertThat(ending.exitCode()).describedAs("the premise: nothing was tested").isEqualTo(3);
        assertThat(errLines()).containsExactly("restest: none of the 3 + 2 test case(s) this "
                + "document produced could be turned into a request that could be sent, so nothing "
                + "was tested");
    }

    @Test
    @DisplayName("a budget spent before the first request is said to be too short")
    void the_budget_ran_out_before_the_first_request() {
        sent = 0;
        answered = 0;

        RunEnding ending = ending();
        print(ending);

        assertThat(ending.exitCode()).describedAs("the premise: nothing was tested").isEqualTo(3);
        assertThat(errLines()).containsExactly("restest: the budget of 300s ran out before a "
                + "single request could be sent - reading the document and starting up takes a "
                + "moment, and it is paid out of the budget. Give the run more time.");
        assertThat(outLines()).containsExactly(reportLine(), pageLine(), NOT_KEPT);
    }

    @Test
    @DisplayName("an address where nothing answers is named, to be checked")
    void nothing_answered() {
        answered = 0;

        RunEnding ending = ending();
        print(ending);

        assertThat(ending.exitCode()).describedAs("the premise: nothing was tested").isEqualTo(3);
        assertThat(errLines()).containsExactly("restest: nothing at " + ADDRESS + " answered any "
                + "of the 50 requests, so the API was never actually tested. Check the address, "
                + "and that it is running.");
    }

    @Test
    @DisplayName("an address that takes requests and never replies is named, with how to give a "
            + "slow API longer")
    void nothing_replied_in_time() {
        answered = 0;
        noReplyInTime = 8;

        print(ending());

        assertThat(errLines()).containsExactly("restest: nothing at " + ADDRESS + " answered any "
                + "of the 50 requests, so the API was never actually tested; 8 of them were sent "
                + "on an open connection that never got a reply, which is what an API does that "
                + "waits on something that does not answer, and also what something listening "
                + "there that does not speak HTTP does. Check what is listening at the address; an "
                + "API that is only slow can be given longer with --set engine.readTimeout=2m.");
    }

    @Test
    @DisplayName("both streams sent to one place keep the order in which the run says things")
    void both_streams_in_one_place() throws IOException {
        answered = 45;
        notGenerated = 1;
        stillOwed = 4;
        lost = 1;
        repliesRepeatingAKey = 2;
        ours = new OurOwnFailures(0, 40, 2, 0);
        stoppedAfter = Optional.of(Duration.ofSeconds(9));
        refusedLap = Optional.of("restest: the API answered 401");
        keepTheRun(100);
        replacedAKeptRun = true;
        StringWriter both = new StringWriter();
        PrintWriter oneWriter = new PrintWriter(both);

        ending().print(new Terminal(oneWriter, oneWriter));
        oneWriter.flush();

        assertThat(both.toString().lines()).satisfiesExactly(
                line -> assertThat(line).startsWith("restest: the run was stopped from outside"),
                line -> assertThat(line).isEqualTo("restest: the API answered 401"),
                line -> assertThat(line).startsWith("1 test case(s) could not be built"),
                line -> assertThat(line).startsWith("restest: 4 request(s) were still unanswered"),
                line -> assertThat(line).startsWith("restest: 1 request(s) were lost"),
                line -> assertThat(line).startsWith("2 replies repeated a key back"),
                line -> assertThat(line).isEqualTo(twoRulesFailed()),
                line -> assertThat(line).isEqualTo(reportLine()),
                line -> assertThat(line).isEqualTo(pageLine()),
                line -> assertThat(line).startsWith("run stored in"),
                line -> assertThat(line).startsWith("a run kept in"));
    }

    @Test
    @DisplayName("why nothing was tested is the last thing said, after the files")
    void why_nothing_was_tested_comes_last() {
        answered = 0;
        StringWriter both = new StringWriter();
        PrintWriter oneWriter = new PrintWriter(both);

        ending().print(new Terminal(oneWriter, oneWriter));
        oneWriter.flush();

        assertThat(both.toString().lines()).satisfiesExactly(
                line -> assertThat(line).isEqualTo(reportLine()),
                line -> assertThat(line).isEqualTo(pageLine()),
                line -> assertThat(line).isEqualTo(NOT_KEPT),
                line -> assertThat(line).startsWith("restest: nothing at " + ADDRESS));
    }

    private RunEnding ending() {
        long passes = 1;
        RunLoop.Outcome outcome = new RunLoop.Outcome(sent, answered, noReplyInTime, notGenerated,
                notAssembled, passes, stillOwed, lost, firstLoss, stoppedAfter.isPresent(),
                Optional.empty(), Optional.empty());
        int exitCode = ExitCode.of(outcome, ours.forTheExitCode(0), new ExitCode.Faults(0, 0),
                false);
        return new RunEnding(exitCode, outcome, ADDRESS,
                new RunDirectory(directory, replacedAKeptRun),
                List.of(RunDirectory.THE_REPORT, RunDirectory.THE_PAGE), Duration.ofMinutes(5),
                Duration.ofMillis(1500), runKept, ours, repliesRepeatingAKey, hidingKeys,
                stoppedAfter, refusedLap);
    }

    private void print(RunEnding ending) {
        PrintWriter out = new PrintWriter(screen);
        PrintWriter err = new PrintWriter(problems);
        ending.print(new Terminal(out, err));
        out.flush();
        err.flush();
    }

    private void keepTheRun(int bytes) throws IOException {
        runKept = true;
        Files.write(directory.resolve("run.sqlite"), new byte[bytes]);
    }

    private List<String> outLines() {
        return screen.toString().lines().toList();
    }

    private List<String> errLines() {
        return problems.toString().lines().toList();
    }

    private String reportLine() {
        return "report written to " + directory.resolve("report.json") + " (700 bytes)";
    }

    private String pageLine() {
        return "page written to " + directory.resolve("report.html") + " (2.5 KiB)";
    }

    private static String twoRulesFailed() {
        return "restest: 2 rule(s) failed, 40 time(s) in all, so some replies were judged by fewer "
                + "rules than the rest and finding nothing wrong with them means less than it "
                + "should";
    }
}
