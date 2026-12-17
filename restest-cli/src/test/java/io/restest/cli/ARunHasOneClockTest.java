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
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

// Each run is on a clock one day ahead of the computer's, so that a part of it that read another
// clock would show. Such a part can also make a run wait a day: hence the limit.
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class ARunHasOneClockTest {

    private static final Duration AHEAD = Duration.ofDays(1);

    // Enough to start up on a slow machine, and still test something.
    private static final String BUDGET = "2500ms";

    private final StringWriter screen = new StringWriter();
    private final StringWriter problems = new StringWriter();
    private WireMockServer api;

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
    void a_run_ends_with_its_budget() {
        Instant before = Instant.now();

        run(neverStopped(), "pet-shelter.yaml", "--budget", BUDGET);

        JsonValue.JsonObject report = ARun.report(directory);
        assertThat(momentIn(report, "timeline", "startedAt")).isBetween(before.plus(AHEAD),
                Instant.now().plus(AHEAD));
        assertThat(Duration.parse(textIn(object(report, "totals"), "elapsed")))
                .isBetween(Duration.ofMillis(2500), Duration.ofSeconds(30));
        JsonValue.JsonObject firstRound = (JsonValue.JsonObject) ((JsonValue.JsonArray) report
                .member("phases").orElseThrow()).elements().getFirst();
        assertThat(Instant.parse(textIn(firstRound, "startedAt")))
                .isBetween(before.plus(AHEAD), Instant.now().plus(AHEAD));
    }

    @Test
    @DisplayName("a run stopped with answers still owed waits its grace for them, and says how "
            + "long after it began it was stopped")
    void a_run_stopped_waits_its_grace() {
        api.stubFor(any(urlPathEqualTo("/shelters")).atPriority(1)
                .willReturn(ARun.json("{}").withFixedDelay(10_000)));
        StopOnceAsked stop = new StopOnceAsked(20);

        run(stop, "pet-shelter.yaml", "--budget", "60s", "--set", "schedule.interruptGrace=500ms",
                "--set", "schedule.openingLapPatience=100ms");

        assertThat(Duration.ofNanos(System.nanoTime() - stop.setOffAt))
                .describedAs("its grace, not the ten seconds the slow answers take: %s", problems)
                .isBetween(Duration.ofMillis(500), Duration.ofSeconds(8));
        assertThat(problems.toString())
                .containsPattern("stopped from outside after (?!0\\.0s)\\d+\\.\\ds of its 60s ")
                .contains("were still unanswered when the run stopped waiting for them");
    }

    @Test
    @DisplayName("a run refused its whole first round says when by the clock it is given")
    void a_run_refused_says_when() {
        Instant before = Instant.now();
        api.stubFor(any(anyUrl()).atPriority(1).willReturn(ARun.json(401, "{}")));

        run(neverStopped(), "pet-shelter.yaml", "--budget", "30s");

        assertThat(momentIn(ARun.report(directory), "unauthorized", "at"))
                .isBetween(before.plus(AHEAD), Instant.now().plus(AHEAD));
    }

    @Test
    @DisplayName("a run told to wait sits the wait out by the clock it is given")
    void a_run_told_to_wait_waits() {
        api.stubFor(any(anyUrl()).atPriority(1)
                .willReturn(ARun.json(429, "{}").withHeader("Retry-After", "3600")));

        run(neverStopped(), "a-single-operation.yaml", "--budget", BUDGET);

        JsonValue.JsonObject told = (JsonValue.JsonObject) ((JsonValue.JsonArray) object(
                ARun.report(directory), "toldToWait").member("operations").orElseThrow())
                .elements().getFirst();
        assertThat(((JsonValue.JsonNumber) told.member("turnsSkipped").orElseThrow()).value()
                .intValueExact())
                .describedAs("one round skipped, then sat out to the end: %s", screen)
                .isLessThan(20);
    }

    private void run(StopsFromOutside stops, String document, String... more) {
        WaitingClock ahead = new ComputerClock() {

            @Override
            public Instant instant() {
                return super.instant().plus(AHEAD);
            }
        };
        List<String> arguments = new ArrayList<>(List.of(document, "--url", api.baseUrl(),
                "--seed", "7", "--out", directory.toString()));
        arguments.addAll(List.of(more));
        PrintWriter out = new PrintWriter(screen);
        PrintWriter err = new PrintWriter(problems);
        new CommandLine(new RunCommand(Map.of(), OkHttpEngine::new, stops, ahead))
                .setOut(out).setErr(err).execute(arguments.toArray(String[]::new));
        out.flush();
        err.flush();
    }

    private static StopsFromOutside neverStopped() {
        return stop -> () -> { };
    }

    private static JsonValue.JsonObject object(JsonValue.JsonObject parent, String member) {
        return (JsonValue.JsonObject) parent.member(member).orElseThrow();
    }

    private static String textIn(JsonValue.JsonObject parent, String member) {
        return ((JsonValue.JsonString) parent.member(member).orElseThrow()).value();
    }

    private static Instant momentIn(JsonValue.JsonObject report, String part, String member) {
        return Instant.parse(textIn(object(report, part), member));
    }

    // Stops the run from a thread of its own once the API has been asked so many times.
    private final class StopOnceAsked implements StopsFromOutside {

        private final int requests;
        private volatile long setOffAt;

        private StopOnceAsked(int requests) {
            this.requests = requests;
        }

        @Override
        public Arrangement whenStopped(Runnable stop) {
            Thread.ofPlatform().daemon().start(() -> {
                while (api.countRequestsMatching(anyRequestedFor(anyUrl()).build()).getCount()
                        < requests) {
                    try {
                        Thread.sleep(5);
                    } catch (InterruptedException notToday) {
                        return;
                    }
                }
                setOffAt = System.nanoTime();
                stop.run();
            });
            return () -> { };
        }
    }
}
