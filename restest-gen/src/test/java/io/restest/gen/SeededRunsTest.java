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
package io.restest.gen;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.event.RunEvent;
import io.restest.core.event.RunListener;
import io.restest.core.execution.BodyValue;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.InteractionId;
import io.restest.core.execution.ParameterValue;
import io.restest.core.execution.TestCase;
import io.restest.core.execution.ValueOrigin;
import io.restest.core.json.JsonText;
import io.restest.core.json.JsonValue;
import io.restest.core.model.ApiModel;
import io.restest.core.settings.Settings;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Three runs that learn from what the API answers, each started from a fixed number and
 * compared, request by request, with a file kept beside this test.
 *
 * <p>The same starting number must give the same requests, so that a run that found a fault in
 * an API can be repeated. Three parts of RESTest build requests from what the API answered
 * before: {@link Mutations} changes one thing in a request the API accepted, {@link Sequences}
 * sends a short series of requests about a thing the run created, and
 * {@link ObservedValueProvider} reuses values the API handed back. A change in the order in which
 * one of them draws its random numbers changes the requests a run sends. {@link RunOrderTest}
 * does not see it: its run gets no answers, so none of the three takes part.
 *
 * <p>Here {@link SimulatedApi}, a pet clinic kept in memory, answers every request. The run is
 * driven as a real one is, by {@link Scheduler} and {@link RandomTestCaseGenerator}, but on one
 * thread, with each answer heard before the next request is built, so that it repeats to the
 * line. Each run follows a plan that turns on one of the three parts alone, so a run that changed
 * names the part that changed it:
 *
 * <ul>
 *   <li>{@code seeded-run-mutations}: requests the API accepted, sent again with one thing
 *       changed;</li>
 *   <li>{@code seeded-run-series}: series about the things the run created;</li>
 *   <li>{@code seeded-run-observed}: values taken from the replies of the API.</li>
 * </ul>
 *
 * <p>Each plan is the {@code .yaml} file of that name, and each pinned run the {@code .txt} file.
 * A line of a pinned run is one request, as {@link RunOrderTest} writes one. Then come the text
 * its body was sent as, when a change made it something its value does not show, the change
 * itself, the step of a series it is, and the status of its answer. An earlier request is named
 * by its line, such as {@code #12}, never by an identifier drawn afresh every run. The first 35
 * lines are the first round of a run, which sends every operation once; the full rounds follow.
 *
 * <p>A run that differs from its file fails on the first line that differs, and what it sent is
 * written beside the other output of the build. If the change is meant, that file is copied over
 * the kept one, and the difference is part of the review.
 */
class SeededRunsTest {

    /** The number every run starts from, the one {@link RunOrderTest} starts from. */
    private static final long SEED = 20260923L;

    /**
     * How many full rounds of the 35 operations each run sends after its first round: the fewest
     * that give every run enough of what it is there to pin. The run of series needs three to have
     * three series go past their creation; two would do for the changes, and one for the values.
     */
    private static final int ROUNDS = 3;

    /** The time on a clock that never moves, so that a run never reaches its deadline. */
    private static final Instant NOW = Instant.parse("2026-09-23T10:00:00Z");

    @Test
    @DisplayName("a run that changes requests the API accepted sends what it always sent")
    void a_run_that_changes_accepted_requests() throws IOException {
        Run run = Run.following("seeded-run-mutations.yaml");

        PinnedRuns.assertSameAsKept("seeded-run-mutations.txt", run.lines);
        assertThat(Run.following("seeded-run-mutations.yaml").lines)
                .describedAs("a second run from the same number, in the same JVM")
                .isEqualTo(run.lines);
        assertThat(run.sent.stream().filter(request -> request.mutation().isPresent()))
                .describedAs("requests made by changing one the API accepted")
                .hasSizeGreaterThanOrEqualTo(10);
    }

    @Test
    @DisplayName("a run that sends series sends what it always sent")
    void a_run_that_sends_series() throws IOException {
        Run run = Run.following("seeded-run-series.yaml");

        PinnedRuns.assertSameAsKept("seeded-run-series.txt", run.lines);
        assertThat(Run.following("seeded-run-series.yaml").lines)
                .describedAs("a second run from the same number, in the same JVM")
                .isEqualTo(run.lines);
        assertThat(run.sent.stream().filter(request -> request.sequence()
                        .filter(step -> step.step() == 2).isPresent()))
                .describedAs("series that reach a step after their creation")
                .hasSizeGreaterThanOrEqualTo(3);
    }

    @Test
    @DisplayName("a run that reuses values the API returned sends what it always sent")
    void a_run_that_reuses_returned_values() throws IOException {
        Run run = Run.following("seeded-run-observed.yaml");

        PinnedRuns.assertSameAsKept("seeded-run-observed.txt", run.lines);
        assertThat(Run.following("seeded-run-observed.yaml").lines)
                .describedAs("a second run from the same number, in the same JVM")
                .isEqualTo(run.lines);
        assertThat(run.sent.stream().flatMap(SeededRunsTest::origins)
                        .filter(ValueOrigin.Derived.class::isInstance))
                .describedAs("values taken from what the API answered before")
                .hasSizeGreaterThanOrEqualTo(10);
    }

    /** Where every value of a request came from, its body included. */
    private static Stream<ValueOrigin> origins(TestCase request) {
        return Stream.concat(request.parameterValues().stream().map(ParameterValue::origin),
                request.body().map(BodyValue::origin).stream());
    }

    /** One run against an API {@link SimulatedApi} answers: what it sent, and its lines. */
    static final class Run {

        final List<String> lines = new ArrayList<>();
        final List<TestCase> sent = new ArrayList<>();

        /** The line of each request answered, by the identifier of its exchange. */
        private final Map<InteractionId, Integer> lineOf = new HashMap<>();

        /** The run of pet-clinic, with the default settings, that follows the plan in this file. */
        static Run following(String planFile) throws IOException {
            return following(TheCorpus.priority("pet-clinic"), planIn(planFile),
                    Settings.defaults(), ROUNDS);
        }

        /**
         * A run of this API with these settings that follows this plan, from the first round to
         * the end of the last of these full rounds.
         *
         * <p>Driven as the loop of a real run drives it: ask what to do next, build the request,
         * have it answered, and pass the answer to everything that listens to the run, then to the
         * scheduler. A wait for answers asks nothing here, since every answer is in before the
         * next request is built. The end of a round is only counted.
         */
        static Run following(ApiModel model, Campaign plan, Settings settings, int fullRounds) {
            RandomTestCaseGenerator generator = new RandomTestCaseGenerator(model, SEED,
                    Dictionaries.fuzzing().map(List::of).orElse(List.of()), plan, settings);
            Scheduler scheduler = new Scheduler(generator, settings.schedule(),
                    NOW.plusSeconds(60), InstantSource.fixed(NOW), announced -> { });
            List<RunListener> listening = generator.runListeners();
            SimulatedApi api = new SimulatedApi(model);
            Run run = new Run();
            int rounds = 0;
            while (rounds < fullRounds) {
                switch (scheduler.next()) {
                    case Scheduler.Instruction.Send send -> {
                        Optional<TestCase> built = scheduler.testCaseFor(send);
                        if (built.isEmpty()) {
                            run.lines.add(RunOrderTest.written(built));
                            continue;
                        }
                        Interaction answered = api.answer(built.get());
                        run.add(answered);
                        RunEvent.InteractionCompleted heard =
                                new RunEvent.InteractionCompleted(NOW, answered);
                        listening.forEach(listener -> listener.on(heard));
                        scheduler.heard(built.get(), Optional.of(answered));
                    }
                    case Scheduler.Instruction.EndOfAPass pass -> {
                        if (!pass.ofTheOpeningLap()) {
                            rounds++;
                        }
                    }
                    case Scheduler.Instruction.WaitForTheAnswers ignored -> { }
                    case Scheduler.Instruction.TimeIsUp ignored -> throw new IllegalStateException(
                            "the clock never moves, so the time is never up");
                }
            }
            return run;
        }

        /**
         * One request and its answer, as one line: the request, the text its body was sent as
         * when that is not its value written out, the change made to it, the step of a series it
         * is, and the status it got.
         */
        private void add(Interaction answered) {
            TestCase request = answered.testCase();
            StringBuilder line = new StringBuilder(
                    RunOrderTest.written(Optional.of(request), this::written));
            // A body broken on purpose travels as text of its own, which its value does not show.
            request.body().flatMap(BodyValue::sentAs).ifPresent(text -> line.append(" | sent as ")
                    .append(JsonText.write(JsonValue.of(text))));
            request.mutation().ifPresent(change -> line.append(" | mutation ")
                    .append(change.operator()).append(' ').append(change.location()).append(' ')
                    .append(change.path()).append(" of ").append(numbered(change.of())));
            request.sequence().ifPresent(step -> {
                line.append(" | series ").append(step.shape()).append(" step ").append(step.step());
                if (!step.follows().isEmpty()) {
                    line.append(" after ").append(String.join(", ",
                            step.follows().stream().map(this::numbered).toList()));
                }
            });
            line.append(" | status ").append(answered.statusCode().orElseThrow());
            lines.add(line.toString());
            sent.add(request);
            lineOf.put(answered.id(), lines.size());
        }

        /** Where a value came from, an earlier exchange named by its line. */
        private String written(ValueOrigin origin) {
            return origin instanceof ValueOrigin.Derived derived
                    ? "Derived[from=" + numbered(derived.from()) + ", description="
                            + derived.description() + "]"
                    : origin.toString();
        }

        private String numbered(InteractionId exchange) {
            Integer line = lineOf.get(exchange);
            if (line == null) {
                throw new IllegalStateException("a request names an exchange this run never had");
            }
            return "#" + line;
        }

        private static Campaign planIn(String planFile) throws IOException {
            try (InputStream in = SeededRunsTest.class.getResourceAsStream(planFile)) {
                if (in == null) {
                    throw new IOException("no plan " + planFile + " beside the tests");
                }
                return CampaignDocument.read(new String(in.readAllBytes(),
                        StandardCharsets.UTF_8), planFile);
            }
        }
    }
}
