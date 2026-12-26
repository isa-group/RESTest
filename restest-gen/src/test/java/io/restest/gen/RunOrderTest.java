package io.restest.gen;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.execution.ParameterValue;
import io.restest.core.execution.TestCase;
import io.restest.core.execution.ValueOrigin;
import io.restest.core.json.JsonText;
import io.restest.core.model.ApiModel;
import io.restest.core.model.Operation;
import io.restest.core.settings.ScheduleSettings;
import io.restest.core.settings.SequenceSettings;
import io.restest.core.settings.Settings;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class RunOrderTest {

    private static final long SEED = 20260923L;

    private static final int REQUESTS = 70;

    private static final String PINNED = "run-order-pet-clinic.txt";

    @Test
    @DisplayName("going round the operations produces the requests it always produced")
    void going_round_the_operations_sends_what_it_always_sent() throws IOException {
        ApiModel model = petClinic();
        RandomTestCaseGenerator generator = withoutSeries(model);
        List<Operation> operations = generator.testableOperations();

        List<String> lines = new ArrayList<>();
        for (int request = 0; request < REQUESTS; request++) {
            Operation operation = operations.get(request % operations.size());
            lines.add(written(generator.generate(operation)));
        }

        assertThat(String.join("\n", lines) + "\n").isEqualTo(PinnedRuns.expected(PINNED, lines));
    }

    @Test
    @DisplayName("the scheduler, with the first round switched off, sends what the loop always sent")
    void the_scheduler_without_a_first_round_sends_what_was_always_sent() throws IOException {
        ApiModel model = petClinic();
        RandomTestCaseGenerator generator = withoutSeries(model);
        ScheduleSettings noFirstRound = new ScheduleSettings(2, 1_000, Duration.ofSeconds(10),
                Duration.ofSeconds(2), false, Duration.ofSeconds(2), false, 1_000,
                Duration.ofSeconds(5), Duration.ofSeconds(1), true, true, Duration.ofSeconds(1), Duration.ofSeconds(60));
        Instant now = Instant.parse("2026-09-23T10:00:00Z");
        Scheduler scheduler = new Scheduler(generator, noFirstRound, now.plusSeconds(60),
                InstantSource.fixed(now), announced -> { });

        List<String> lines = new ArrayList<>();
        while (lines.size() < REQUESTS) {
            if (scheduler.next() instanceof Scheduler.Instruction.Send send) {
                lines.add(written(scheduler.testCaseFor(send)));
            }
        }

        assertThat(String.join("\n", lines) + "\n").isEqualTo(PinnedRuns.expected(PINNED, lines));
    }

    @Test
    @DisplayName("and with the first round on, what follows the round is still what was always sent")
    void what_follows_the_first_round_is_what_was_always_sent() throws IOException {
        ApiModel model = petClinic();
        RandomTestCaseGenerator generator = withoutSeries(model);
        Instant now = Instant.parse("2026-09-23T10:00:00Z");
        Scheduler scheduler = new Scheduler(generator, ScheduleSettings.defaults(),
                now.plusSeconds(60), InstantSource.fixed(now), announced -> { });

        // The round draws on numbers of its own, so the ordinary requests after it are the ones a
        // run without it would have sent. Nothing here has any replies to remember, so the only
        // thing that could make them differ is the round moving the generator's own numbers on.
        List<String> lines = new ArrayList<>();
        int inTheRound = 0;
        while (lines.size() < REQUESTS) {
            if (scheduler.next() instanceof Scheduler.Instruction.Send send) {
                String line = written(scheduler.testCaseFor(send));
                if (send.inTheOpeningLap()) {
                    inTheRound++;
                } else {
                    lines.add(line);
                }
            }
        }

        assertThat(inTheRound).isEqualTo(model.operations().size());
        assertThat(String.join("\n", lines) + "\n").isEqualTo(PinnedRuns.expected(PINNED, lines));
    }

    private static RandomTestCaseGenerator withoutSeries(ApiModel model) {
        return new RandomTestCaseGenerator(model, SEED,
                Dictionaries.fuzzing().map(List::of).orElse(List.of()),
                Campaigns.carried(),
                Settings.defaults().withSequences(SequenceSettings.noneSent()));
    }

    static String written(Optional<TestCase> generated) {
        return written(generated, ValueOrigin::toString);
    }

    static String written(Optional<TestCase> generated, Function<ValueOrigin, String> origins) {
        if (generated.isEmpty()) {
            return "(nothing could be built)";
        }
        TestCase testCase = generated.get();
        StringBuilder line = new StringBuilder(testCase.operation().value());
        for (ParameterValue value : testCase.parameterValues()) {
            line.append(" | ").append(value.location()).append(' ').append(value.name())
                    .append('=').append(JsonText.write(value.value()))
                    .append(" from ").append(origins.apply(value.origin()));
        }
        testCase.body().ifPresent(body -> line.append(" | body ").append(body.mediaType())
                .append('=').append(JsonText.write(body.value()))
                .append(" from ").append(origins.apply(body.origin())));
        return line.toString();
    }

    private static ApiModel petClinic() {
        Path document = repositoryRoot()
                .resolve("restest-spec/src/test/resources/specifications/restleague-2027")
                .resolve("pet-clinic")
                .resolve("openapi.yaml");
        assertThat(document).exists();
        return TheCorpus.parse(document);
    }

    private static Path repositoryRoot() {
        Path candidate = Path.of("").toAbsolutePath();
        while (candidate != null) {
            if (Files.isRegularFile(candidate.resolve("pom.xml"))
                    && Files.isDirectory(candidate.resolve("restest-spec"))) {
                return candidate;
            }
            candidate = candidate.getParent();
        }
        throw new IllegalStateException("Could not find the checkout above "
                + Path.of("").toAbsolutePath() + ", and the corpus lives in it");
    }
}
