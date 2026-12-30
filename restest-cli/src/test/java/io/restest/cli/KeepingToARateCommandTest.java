package io.restest.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.any;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.execution.Interaction;
import io.restest.core.json.JsonValue;
import io.restest.core.store.InteractionQuery;
import io.restest.core.store.InteractionStore;
import io.restest.store.SqliteInteractionStore;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class KeepingToARateCommandTest {

    private static final String SHELTER = """
            openapi: 3.0.3
            info: {title: Shelter whose owner was promised a rate, version: '1'}
            paths:
              /pets:
                get: {operationId: listPets, responses: {'200': {description: every pet}}}
              /shelters:
                get: {operationId: listShelters, responses: {'200': {description: every shelter}}}
              /owners:
                get: {operationId: listOwners, responses: {'200': {description: every owner}}}
            """;

    private static final Duration BUDGET = Duration.ofSeconds(2);

    private static final Duration LONGEST = BUDGET.multipliedBy(4);

    private static final Duration CEILING = Duration.ofSeconds(30);

    private static final List<String> A_FEW_HUNDRED = List.of(
            "--set", "schedule.stopAfterRequests=true",
            "--set", "schedule.requestsBeforeStopping=200");

    private static final Duration BETWEEN = Duration.ofMillis(100);

    @RegisterExtension
    static final CommandAgainstSimulatedApi COMMAND = new CommandAgainstSimulatedApi();

    @BeforeEach
    void answerEverything() {
        COMMAND.api().stubFor(any(anyUrl()).willReturn(ARun.json("[]")));
    }

    @Test
    void a_rate_named_in_one_line_is_kept_to() throws IOException {
        // Starting up uses the budget too, and a busy Windows runner once spent 4.5 s of a budget of
        // 2 s that way. A run with no room for three turns is run again with twice the budget.
        Duration budget = BUDGET;
        int answer = keepingToTheRate(budget);
        while (turnsLeft(budget) < 3 && budget.compareTo(LONGEST) < 0) {
            budget = budget.multipliedBy(2);
            answer = keepingToTheRate(budget);
        }

        assertThat(answer).describedAs("%s%s", COMMAND.screen(), COMMAND.problems()).isZero();
        assertThat(arrivals()).hasSizeBetween(3, (int) budget.dividedBy(BETWEEN) + 2);
        // Where RESTest sent them, which is where the rate is kept: at the API the first arrives
        // late, behind the connection it opens, and the next, sent a turn later, does not.
        List<Instant> sent = sentAt();
        for (int i = 1; i < sent.size(); i++) {
            assertThat(Duration.between(sent.get(i - 1), sent.get(i)))
                    .describedAs("a tenth of a second apart, less what a busy machine takes "
                            + "between giving a request its turn and noting the moment it went")
                    .isGreaterThan(BETWEEN.dividedBy(2));
        }
        Instant timeIsUp = timeIsUp(budget);
        // A request whose turn came just before the time was up may leave a little after it: a
        // Windows runner once took 55 ms.
        assertThat(sent.getLast())
                .describedAs("nothing that waited for a turn went once the time was up")
                .isBefore(timeIsUp.plus(BETWEEN));
        assertThat(Duration.parse(text(engine(), "idleKeepingToTheRate"))).isPositive();
        assertThat(COMMAND.screen().toString()).contains("keeping to the rate it was given)");
    }

    @Test
    void with_no_rate_named_the_run_goes_as_fast_as_the_api_answers() throws IOException {
        int answer = COMMAND.run(SHELTER, CEILING.toMillis() + "ms", A_FEW_HUNDRED.toArray(String[]::new));

        assertThat(answer).describedAs("%s%s", COMMAND.screen(), COMMAND.problems()).isZero();
        assertFasterThanRate(arrivals());
        assertThat(text(engine(), "idleKeepingToTheRate")).isEqualTo("PT0S");
        assertThat(COMMAND.screen().toString()).doesNotContain("keeping to the rate")
                .doesNotContain("engine.mostRequestsPerMinute");
    }

    @Test
    void a_rate_over_a_file_with_the_switch_off_is_not_kept_and_is_said() throws IOException {
        Path printed = Files.writeString(COMMAND.folder().resolve("settings.yaml"),
                "engine:\n  limitTheRate: false\n  mostRequestsPerMinute: 600\n");

        List<String> arguments = new ArrayList<>(List.of("--settings", printed.toString(),
                "--set", "engine.mostRequestsPerMinute=600"));
        arguments.addAll(A_FEW_HUNDRED);
        int answer = COMMAND.run(SHELTER, CEILING.toMillis() + "ms", arguments.toArray(String[]::new));

        assertThat(answer).describedAs("%s%s", COMMAND.screen(), COMMAND.problems()).isZero();
        assertThat(COMMAND.screen().toString()).contains("  engine.mostRequestsPerMinute is 600, but "
                + "engine.limitTheRate is false, so no rate is kept to");
        assertFasterThanRate(arrivals());
    }

    private static void assertFasterThanRate(List<Instant> arrivals) {
        assertThat(arrivals).hasSize(200);
        assertThat(Duration.between(arrivals.getFirst(), arrivals.getLast()))
                .describedAs("at ten a second, two hundred requests take twenty seconds")
                .isLessThan(BETWEEN.multipliedBy(20));
    }

    private static int keepingToTheRate(Duration budget) throws IOException {
        return COMMAND.run(SHELTER, budget.toMillis() + "ms", "--set", "engine.mostRequestsPerMinute=600",
                "--store");
    }

    private long turnsLeft(Duration budget) {
        List<Instant> sent = sentAt();
        return sent.isEmpty() ? 0
                : Duration.between(sent.getFirst(), timeIsUp(budget)).dividedBy(BETWEEN);
    }

    private Instant timeIsUp(Duration budget) {
        JsonValue.JsonObject timeline =
                (JsonValue.JsonObject) COMMAND.report().member("timeline").orElseThrow();
        return Instant.parse(text(timeline, "startedAt")).plus(budget);
    }

    private static JsonValue.JsonObject engine() {
        return (JsonValue.JsonObject) COMMAND.report().member("engine").orElseThrow();
    }

    private static List<Instant> sentAt() {
        try (InteractionStore store = SqliteInteractionStore.at(COMMAND.out().resolve("run.sqlite"))) {
            return store.find(InteractionQuery.all()).stream()
                    .filter(interaction -> interaction.statusCode().isPresent())
                    .map(Interaction::sentAt)
                    .sorted()
                    .toList();
        }
    }

    private static List<Instant> arrivals() {
        return COMMAND.api().getAllServeEvents().stream()
                .map(event -> event.getRequest().getLoggedDate().toInstant())
                .sorted()
                .toList();
    }

    private static String text(JsonValue.JsonObject object, String member) {
        return ((JsonValue.JsonString) object.member(member).orElseThrow()).value();
    }
}
