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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

// Each run is on a clock one day ahead of the computer's, to show a part of it left on that one.
// Two do not show: the engine, which keeps that one and dates each request by it, and when the
// document was read. A part left behind can make a run wait a day: hence the limit.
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
    @DisplayName("a run begins, ends and goes through its first round by the clock it is given")
    void a_run_begins_and_ends_by_its_clock() {
        Instant before = Instant.now();

        Duration budget = runWithTimeToSend("pet-shelter.yaml");

        JsonValue.JsonObject report = ARun.report(out);
        assertThat(Instant.parse(text(object(report, "timeline"), "startedAt")))
                .isBetween(before.plus(AHEAD), Instant.now().plus(AHEAD));
        assertThat(Duration.parse(text(object(report, "totals"), "elapsed")))
                .isBetween(budget, budget.plusSeconds(30));
        assertThat(rows(report, "phases")).singleElement().satisfies(firstRound ->
                assertThat(Instant.parse(text(firstRound, "startedAt")))
                        .isBetween(before.plus(AHEAD), Instant.now().plus(AHEAD)));
    }

    @Test
    @DisplayName("a run stopped with answers still owed waits its grace for them, and says how "
            + "long after it began it was stopped")
    void a_run_stopped_waits_its_grace_by_its_clock() {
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
    @DisplayName("a run refused its whole first round says when by the clock it is given")
    void a_run_refused_says_when_by_its_clock() {
        Instant before = Instant.now();
        api.stubFor(any(anyUrl()).atPriority(1).willReturn(ARun.json(401, "{}")));

        run(neverStopped(), "pet-shelter.yaml", Duration.ofSeconds(30));

        assertThat(Instant.parse(text(object(ARun.report(out), "unauthorized"), "at")))
                .isBetween(before.plus(AHEAD), Instant.now().plus(AHEAD));
    }

    @Test
    @DisplayName("a run told to wait sits the wait out by the clock it is given")
    void a_run_told_to_wait_waits_by_its_clock() {
        api.stubFor(any(anyUrl()).atPriority(1)
                .willReturn(ARun.json(429, "{}").withHeader("Retry-After", "3600")));

        runWithTimeToSend("a-single-operation.yaml");

        assertThat(rows(object(ARun.report(out), "toldToWait"), "operations")).singleElement()
                .satisfies(told -> assertThat(((JsonValue.JsonNumber) told.member("turnsSkipped")
                        .orElseThrow()).value().intValueExact())
                        .describedAs("one round skipped, then sat out to the end: %s", screen)
                        .isLessThan(20));
    }

    // Starting up uses the budget too, and a busy Windows runner once took 4.5 s for that. A run is
    // made again, with twice the budget, only when it sent nothing and its time was up by then: one
    // that sent nothing for any other reason fails here at once.
    private Duration runWithTimeToSend(String document) {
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

    // A run of one request on the same API, whose result is not read, so that the short runs that
    // follow start on a warm JVM. On a cold one, starting up and the first answer take far longer,
    // and that answer can come after the deadline of a short run.
    private void warmUp(String document) {
        run(neverStopped(), document, Duration.ofSeconds(30),
                "--set", "schedule.stopAfterRequests=true",
                "--set", "schedule.requestsBeforeStopping=1");
    }

    // In a directory of its own, and with nothing left of the run before.
    private void run(StopsFromOutside stops, String document, Duration budget, String... more) {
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
        new CommandLine(new RunCommand(Map.of(), OkHttpEngine::new, stops, clock))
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

    private static StopsFromOutside neverStopped() {
        return stop -> () -> { };
    }

    private static List<JsonValue.JsonObject> rows(JsonValue.JsonObject parent, String member) {
        return ((JsonValue.JsonArray) parent.member(member).orElseThrow()).elements().stream()
                .map(JsonValue.JsonObject.class::cast).toList();
    }

    private static final class OneDayAhead extends ComputerClock {

        private final AtomicReference<Instant> firstReading = new AtomicReference<>();
        private final AtomicReference<Instant> firstWait = new AtomicReference<>();

        // A run reads the clock to say when it began, and its loop waits as soon as it decides: for
        // room for the first request or, when its time is up, for the answers it is owed.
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
