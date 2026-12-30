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
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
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

    // On a slow machine the first run against a new stand-in API can spend its whole budget
    // starting up, so whichever test came first failed; one run with no time to send pays for it.
    @BeforeAll
    static void warmUp() throws IOException {
        COMMAND.warmUp(SHELTER);
    }

    @BeforeEach
    void answerEverything() {
        COMMAND.api().stubFor(any(anyUrl()).atPriority(9).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json").withBody("[]")));
    }

    @Test
    void an_operation_answered_429_is_left_alone_while_the_others_go_on() throws IOException {
        answer429For("/pets");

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
    void a_second_operation_told_to_wait_lets_nothing_reach_the_api() throws IOException {
        answer429For("/pets", "/shelters");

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
    void what_is_held_at_the_end_is_never_sent() throws IOException {
        answer429ForSeconds("3600", "/pets", "/shelters");

        int answer = COMMAND.run(SHELTER, BUDGET);

        assertThat(answer).describedAs("%s%s", COMMAND.screen(), COMMAND.problems()).isZero();
        Instant told = firstRefusal();
        assertThat(arrivedBetween(null, told.plusMillis(300), Instant.MAX))
                .describedAs("an hour of quiet asked for, the rest of the run and after it")
                .isZero();
        assertThat(number(object(toldToWait(), "wholeApi"), "times")).isEqualTo(1);
    }

    @Test
    void switched_off_a_429_is_an_answer_like_any_other() throws IOException {
        answer429For("/pets");

        int answer = COMMAND.run(SHELTER, BUDGET, "--set", "schedule.waitWhenToldTo=false");

        assertThat(answer).describedAs("%s%s", COMMAND.screen(), COMMAND.problems()).isZero();
        Instant told = firstRefusal();
        assertThat(arrivedBetween("/pets", told.plusMillis(300), told.plusMillis(700)))
                .isPositive();
        assertThat(COMMAND.report().member("toldToWait")).contains(JsonValue.NULL);
        assertThat(COMMAND.screen().toString()).doesNotContain("told to wait");
    }

    @Test
    void the_seed_line_says_what_is_sent_depends_on_the_replies_only_while_waiting_is_on() throws IOException {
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

    private static void answer429For(String... paths) {
        answer429ForSeconds("1", paths);
    }

    private static void answer429ForSeconds(String seconds, String... paths) {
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
