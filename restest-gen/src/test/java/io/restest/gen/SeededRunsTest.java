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

class SeededRunsTest {

    private static final long SEED = 20260923L;

    private static final int ROUNDS = 3;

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

    private static Stream<ValueOrigin> origins(TestCase request) {
        return Stream.concat(request.parameterValues().stream().map(ParameterValue::origin),
                request.body().map(BodyValue::origin).stream());
    }

    static final class Run {

        final List<String> lines = new ArrayList<>();
        final List<TestCase> sent = new ArrayList<>();

        private final Map<InteractionId, Integer> lineOf = new HashMap<>();

        static Run following(String planFile) throws IOException {
            return following(TheCorpus.priority("pet-clinic"), planIn(planFile),
                    Settings.defaults(), ROUNDS);
        }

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
