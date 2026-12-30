package io.restest.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.any;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static io.restest.cli.ARun.object;
import static io.restest.cli.ARun.text;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import io.restest.core.event.EventStream;
import io.restest.core.json.JsonValue;
import io.restest.exec.OkHttpEngine;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

// Each run is a day ahead of the computer's clock: a part left on that one shows, and may make
// the run wait a day, hence the limit. The engine and the reading of the document do not show: the
// engine keeps the computer's clock and dates each request by it.
@Timeout(value = 120, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class ARunHasOneClockTest {

    private static final Duration AHEAD = Duration.ofDays(1);
    private static final Duration BUDGET = Duration.ofSeconds(2);
    private static final Duration LONGEST_BUDGET = BUDGET.multipliedBy(8);

    private final StringWriter screen = new StringWriter();
    private final StringWriter problems = new StringWriter();
    private WireMockServer api;
    private OneDayAhead clock;
    private Path out;
    private int runs;

    @TempDir
    Path directory;

    @BeforeEach
    void startTheApi() {
        api = new WireMockServer(options().dynamicPort().containerThreads(80));
        api.start();
        api.stubFor(any(anyUrl()).atPriority(9).willReturn(ARun.json("[]")));
    }

    @AfterEach
    void stopTheApi() {
        api.stop();
    }

    @Test
    void a_run_begins_ends_and_runs_its_opening_lap_by_its_clock() {
        Instant before = Instant.now();

        Duration budget = runUntilItSends("pet-shelter.yaml");

        JsonValue.JsonObject report = ARun.report(out);
        assertThat(Instant.parse(text(object(report, "timeline"), "startedAt")))
                .isBetween(before.plus(AHEAD), Instant.now().plus(AHEAD));
        assertThat(Duration.parse(text(object(report, "totals"), "elapsed")))
                .isBetween(budget, budget.plusSeconds(30));
        assertThat(rows(report, "phases")).singleElement().satisfies(lap ->
                assertThat(Instant.parse(text(lap, "startedAt")))
                        .isBetween(before.plus(AHEAD), Instant.now().plus(AHEAD)));
    }

    @Test
    void a_run_stopped_waits_its_grace_and_says_when_by_its_clock() {
        api.stubFor(any(urlPathEqualTo("/shelters")).atPriority(1)
                .willReturn(ARun.json("{}").withFixedDelay(10_000)));
        ARunCutShortTest.StopWhen stop = new ARunCutShortTest.StopWhen(() -> asked() >= 20);

        run(stop, "pet-shelter.yaml", Duration.ofSeconds(60),
                "--set", "schedule.interruptGrace=500ms",
                "--set", "schedule.openingLapPatience=100ms");
        Duration afterTheStop = Duration.between(stop.setOffAt, Instant.now());
        stop.awaitDone();

        assertThat(afterTheStop)
                .describedAs("its grace, not the ten seconds the slow answers take: %s", problems)
                .isBetween(Duration.ofMillis(500), Duration.ofSeconds(8));
        assertThat(problems.toString())
                .containsPattern("stopped from outside after (?!0\\.0s)\\d+\\.\\ds of its 60s ")
                .contains("were still unanswered when the run stopped waiting for them");
    }

    @Test
    void a_run_refused_says_when_by_its_clock() {
        Instant before = Instant.now();
        api.stubFor(any(anyUrl()).atPriority(1).willReturn(ARun.json(401, "{}")));

        run(neverStopped(), "pet-shelter.yaml", Duration.ofSeconds(30));

        assertThat(Instant.parse(text(object(ARun.report(out), "unauthorized"), "at")))
                .isBetween(before.plus(AHEAD), Instant.now().plus(AHEAD));
    }

    @Test
    void a_run_told_to_wait_waits_by_its_clock() {
        api.stubFor(any(anyUrl()).atPriority(1)
                .willReturn(ARun.json(429, "{}").withHeader("Retry-After", "3600")));

        runUntilItSends("a-single-operation.yaml");

        assertThat(rows(object(ARun.report(out), "toldToWait"), "operations")).singleElement()
                .satisfies(told -> assertThat(((JsonValue.JsonNumber) told.member("turnsSkipped")
                        .orElseThrow()).value().intValueExact())
                        .describedAs("one round skipped, then sat out to the end: %s", screen)
                        .isLessThan(20));
    }

    // Starting up uses the budget too, and a busy Windows runner once took 4.5 s. A run that sent
    // nothing because its time was up by then is made again with twice the budget.
    private Duration runUntilItSends(String document) {
        warmUp(document);
        Duration budget = BUDGET;
        int tries = 1;
        run(neverStopped(), document, budget);
        while (sent() == 0 && clock.startingUp().compareTo(budget) >= 0
                && budget.compareTo(LONGEST_BUDGET) < 0) {
            budget = budget.multipliedBy(2);
            tries++;
            run(neverStopped(), document, budget);
        }
        assertThat(sent())
                .describedAs("requests sent by run %s, whose starting up took %s of its budget of "
                        + "%s: %s%s", tries, clock.startingUp(), budget, screen, problems)
                .isPositive();
        return budget;
    }

    // On a cold JVM, starting up and the first answer can outlast the deadline of a short run.
    private void warmUp(String document) {
        run(neverStopped(), document, Duration.ofSeconds(30),
                "--set", "schedule.stopAfterRequests=true",
                "--set", "schedule.requestsBeforeStopping=1");
    }

    private void run(StopSignals signals, String document, Duration budget, String... more) {
        clock = new OneDayAhead();
        runs++;
        out = directory.resolve("run-" + runs);
        api.resetRequests();
        screen.getBuffer().setLength(0);
        problems.getBuffer().setLength(0);
        List<String> arguments = new ArrayList<>(List.of(document, "--url", api.baseUrl(),
                "--budget", budget.toMillis() + "ms", "--seed", "7", "--out", out.toString()));
        arguments.addAll(List.of(more));
        PrintWriter outWriter = new PrintWriter(screen);
        PrintWriter errWriter = new PrintWriter(problems);
        new CommandLine(new RunCommand(Map.of(), OkHttpEngine::new, signals, clock))
                .setOut(outWriter).setErr(errWriter).execute(arguments.toArray(String[]::new));
        outWriter.flush();
        errWriter.flush();
    }

    private long sent() {
        return ARun.totalIn(ARun.report(out), "requests");
    }

    private int asked() {
        return api.countRequestsMatching(anyRequestedFor(anyUrl()).build()).getCount();
    }

    private static StopSignals neverStopped() {
        return stop -> () -> { };
    }

    private static List<JsonValue.JsonObject> rows(JsonValue.JsonObject parent, String member) {
        return ((JsonValue.JsonArray) parent.member(member).orElseThrow()).elements().stream()
                .map(JsonValue.JsonObject.class::cast).toList();
    }

    private static final class OneDayAhead extends ComputerClock {

        private final AtomicReference<Instant> firstReading = new AtomicReference<>();
        private final AtomicReference<Instant> firstWait = new AtomicReference<>();

        // From the first reading of the clock, which dates the start, to the first wait, which the
        // loop makes as soon as it decides.
        private Duration startingUp() {
            return firstReading.get() == null || firstWait.get() == null ? Duration.ZERO
                    : Duration.between(firstReading.get(), firstWait.get());
        }

        @Override
        public Instant instant() {
            Instant now = super.instant().plus(AHEAD);
            firstReading.compareAndSet(null, now);
            return now;
        }

        @Override
        public void sleep(Duration length) throws InterruptedException {
            firstWait.compareAndSet(null, instant());
            super.sleep(length);
        }

        @Override
        public boolean tryAcquire(Semaphore semaphore, int permits, Duration atMost)
                throws InterruptedException {
            firstWait.compareAndSet(null, instant());
            return super.tryAcquire(semaphore, permits, atMost);
        }

        @Override
        public boolean awaitDelivery(EventStream events, Duration atMost) {
            firstWait.compareAndSet(null, instant());
            return super.awaitDelivery(events, atMost);
        }
    }
}
