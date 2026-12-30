package io.restest.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.any;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static io.restest.cli.ARun.object;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.stubbing.ServeEvent;
import io.restest.core.json.JsonValue;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class ToldToWaitCommandTest {

    private static final String SHELTER = """
            openapi: 3.0.3
            info: {title: Shelter that limits its callers, version: '1'}
            paths:
              /pets:
                get: {operationId: listPets, responses: {'200': {description: every pet}}}
              /shelters:
                get: {operationId: listShelters, responses: {'200': {description: every shelter}}}
              /owners:
                get: {operationId: listOwners, responses: {'200': {description: every owner}}}
            """;

    private static final String BUDGET = "2500ms";

    private static final String WITHOUT_THE_MEMORY = """
            version: 2
            strategies:
              - name: nominal
                share: 45
                kind: nominal
                sources:
                  - source: enum
                  - weighted: {example: 19, random: 25, dictionaries: 50, default: 6}
              - name: sequences
                share: 15
                kind: sequences
                sources:
                  - source: enum
                  - weighted: {example: 19, random: 25, dictionaries: 50, default: 6}
              - name: mutation
                share: 30
                kind: mutation
                sources:
                  - source: enum
                  - weighted: {example: 19, random: 25, dictionaries: 50, default: 6}
              - name: fuzzing
                share: 10
                kind: fuzzing
                sources:
                  - source: random
            """;

    private static final List<String> EVERYTHING_ELSE_OFF = List.of(
            "--set", "mutation.violations=false", "--set", "sequences.readAfterDelete=false",
            "--set", "sequences.deleteTwice=false", "--set", "sequences.writeUnderDeleted=false",
            "--set", "sequences.putTwice=false", "--set", "sequences.safeGet=false",
            "--set", "sequences.createTwice=false");

    private static final String THE_SEED_LINE = "what it sends depends on the API's own replies";

    @RegisterExtension
    static final CommandAgainstSimulatedApi COMMAND = new CommandAgainstSimulatedApi();

    @BeforeEach
    void answerEverything() {
        COMMAND.api().stubFor(any(anyUrl()).atPriority(9).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json").withBody("[]")));
    }

    @Test
    @DisplayName("an operation answered 429 with Retry-After is sent nothing for that long, while "
            + "the others go on, and the run says so and ends as it would have")
    void an_operation_told_to_wait_is_left_alone() throws IOException {
        askForQuiet("/pets");

        int answer = COMMAND.run(SHELTER, BUDGET);

        assertThat(answer).describedAs("%s%s", COMMAND.screen(), COMMAND.problems()).isZero();
        Instant told = firstRefusal();
        assertThat(arrivedBetween("/pets", told.plusMillis(300), told.plusMillis(700)))
                .describedAs("the second it asked for, apart from what was on its way")
                .isZero();
        assertThat(arrivedBetween("/shelters", told.plusMillis(300), told.plusMillis(700)))
                .describedAs("while the others went on")
                .isPositive();
        JsonValue.JsonObject block = toldToWait();
        assertThat(number(object(block, "wholeApi"), "times")).isZero();
        JsonValue.JsonObject pets = (JsonValue.JsonObject) ((JsonValue.JsonArray) block
                .member("operations").orElseThrow()).elements().getFirst();
        assertThat(((JsonValue.JsonString) pets.member("operation").orElseThrow()).value())
                .isEqualTo("listPets");
        assertThat(number(pets, "times")).isPositive();
        assertThat(number(pets, "stated")).isEqualTo(number(pets, "times"));
        assertThat(number(pets, "turnsSkipped")).isPositive();
        assertThat(COMMAND.screen().toString()).contains("  told to wait: listPets ");
    }

    @Test
    @DisplayName("when a second operation is told to wait while another waits, nothing at all "
            + "reaches the API until the wait is over")
    void the_whole_api_waits() throws IOException {
        askForQuiet("/pets", "/shelters");

        int answer = COMMAND.run(SHELTER, BUDGET);

        assertThat(answer).describedAs("%s%s", COMMAND.screen(), COMMAND.problems()).isZero();
        Instant told = firstRefusal();
        assertThat(arrivedBetween(null, told.plusMillis(300), told.plusMillis(700)))
                .describedAs("not even an operation that was never told to wait")
                .isZero();
        assertThat(number(object(toldToWait(), "wholeApi"), "times")).isPositive();
        assertThat(COMMAND.screen().toString()).contains("  told to wait: the whole API ");
    }

    @Test
    @DisplayName("when the whole API asks for quiet to the end of the run, what the engine held "
            + "never reaches it, not even once the run's time is up")
    void what_is_held_at_the_end_is_never_sent() throws IOException {
        askForQuietOf("3600", "/pets", "/shelters");

        int answer = COMMAND.run(SHELTER, BUDGET);

        assertThat(answer).describedAs("%s%s", COMMAND.screen(), COMMAND.problems()).isZero();
        Instant told = firstRefusal();
        assertThat(arrivedBetween(null, told.plusMillis(300), Instant.MAX))
                .describedAs("an hour of quiet asked for, the rest of the run and after it")
                .isZero();
        assertThat(number(object(toldToWait(), "wholeApi"), "times")).isEqualTo(1);
    }

    @Test
    @DisplayName("switched off, a 429 is an answer like any other, and the run says nothing of it")
    void switched_off_nothing_waits() throws IOException {
        askForQuiet("/pets");

        int answer = COMMAND.run(SHELTER, BUDGET, "--set", "schedule.waitWhenToldTo=false");

        assertThat(answer).describedAs("%s%s", COMMAND.screen(), COMMAND.problems()).isZero();
        Instant told = firstRefusal();
        assertThat(arrivedBetween("/pets", told.plusMillis(300), told.plusMillis(700)))
                .isPositive();
        assertThat(COMMAND.report().member("toldToWait")).contains(JsonValue.NULL);
        assertThat(COMMAND.screen().toString()).doesNotContain("told to wait");
    }

    @Test
    @DisplayName("a run that waits when told to says its seed alone does not repeat it, and one "
            + "with that off as well as everything else that depends on the API's replies does not")
    void the_seed_line_speaks_while_waiting_is_on() throws IOException {
        Path plan = Files.writeString(COMMAND.folder().resolve("plan.yaml"), WITHOUT_THE_MEMORY);
        List<String> rest = new ArrayList<>(List.of("--campaign", plan.toString()));
        rest.addAll(EVERYTHING_ELSE_OFF);

        COMMAND.run(SHELTER, "1ms", rest.toArray(String[]::new));
        assertThat(COMMAND.screen().toString()).describedAs("%s", COMMAND.problems()).contains(THE_SEED_LINE);

        rest.addAll(List.of("--set", "schedule.waitWhenToldTo=false"));
        COMMAND.run(SHELTER, "1ms", rest.toArray(String[]::new));
        assertThat(COMMAND.screen().toString()).describedAs("%s", COMMAND.problems()).doesNotContain(THE_SEED_LINE)
                .contains(" operations can be tested, seed 1");
    }

    private static void askForQuiet(String... paths) {
        askForQuietOf("1", paths);
    }

    private static void askForQuietOf(String seconds, String... paths) {
        for (String path : paths) {
            COMMAND.api().stubFor(get(urlPathEqualTo(path)).atPriority(1).willReturn(aResponse()
                    .withStatus(429).withHeader("Retry-After", seconds)));
        }
    }

    private static JsonValue.JsonObject toldToWait() {
        return (JsonValue.JsonObject) COMMAND.report().member("toldToWait").orElseThrow();
    }

    private static Instant firstRefusal() {
        return COMMAND.api().getAllServeEvents().stream()
                .filter(event -> event.getResponse().getStatus() == 429)
                .map(ToldToWaitCommandTest::arrived)
                .min(Comparator.naturalOrder())
                .orElseThrow();
    }

    private static long arrivedBetween(String path, Instant from, Instant to) {
        return COMMAND.api().getAllServeEvents().stream()
                .filter(event -> path == null || event.getRequest().getUrl().startsWith(path))
                .map(ToldToWaitCommandTest::arrived)
                .filter(at -> !at.isBefore(from) && at.isBefore(to))
                .count();
    }

    private static Instant arrived(ServeEvent event) {
        return event.getRequest().getLoggedDate().toInstant();
    }

    private static long number(JsonValue.JsonObject object, String member) {
        return ((JsonValue.JsonNumber) object.member(member).orElseThrow()).value()
                .longValueExact();
    }
}
