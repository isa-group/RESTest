package io.restest.cli;

import static io.restest.cli.RunLoopScenario.A_LOOK;
import static io.restest.cli.RunLoopScenario.BUDGET;
import static io.restest.cli.RunLoopScenario.SEED;
import static io.restest.cli.RunLoopScenario.WITHOUT_A_FIRST_ROUND;
import static io.restest.cli.RunLoopScenario.WORK_AHEAD;
import static io.restest.cli.RunLoopScenario.answered;
import static io.restest.cli.RunLoopScenario.seriesOnly;
import static io.restest.cli.RunLoopScenario.stoppedAfter;
import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.event.Waited;
import io.restest.core.execution.Header;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.TestCase;
import io.restest.core.gen.ValueRequest;
import io.restest.core.json.JsonValue;
import io.restest.core.model.ApiModel;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import io.restest.gen.Campaign;
import io.restest.gen.Dictionary;
import io.restest.gen.RandomTestCaseGenerator;
import io.restest.gen.Scheduler;
import io.restest.gen.WhichOperations;
import io.restest.spec.SwaggerSpecificationParser;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

// On a thread of its own, a test fails even when a loop gone wrong never hears it is stopped.
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class WaitingLoopTest {

    private ApiModel model = new SwaggerSpecificationParser().parse("pet-shelter.yaml");
    private final MovedClock clock = new MovedClock();
    private final ApiEngine engine = new ApiEngine(clock, clock::after);

    @Test
    void an_operation_told_to_wait_is_skipped() {
        askForQuiet("3600", "getPet");

        RunLoop.Outcome outcome = loop().schedule(WITHOUT_A_FIRST_ROUND).run();

        assertThat(engine.askedFor("getPet"))
                .describedAs("asked until the first answer said to wait, and never again")
                .isLessThanOrEqualTo(WORK_AHEAD);
        assertThat(engine.askedFor("listPets"))
                .describedAs("while the others went on: %s", outcome)
                .isGreaterThan(WORK_AHEAD * 10L);
        Waited waited = outcome.waited().orElseThrow();
        assertThat(waited.operations()).singleElement().satisfies(getPet -> {
            assertThat(getPet.operation().value()).isEqualTo("getPet");
            assertThat(getPet.times())
                    .describedAs("the refusals of the requests already on their way begin nothing")
                    .isEqualTo(1);
            assertThat(getPet.stated()).isEqualTo(1);
            assertThat(getPet.turnsSkipped()).isPositive();
        });
        assertThat(waited.wholeApi().times()).isZero();
        assertThat(engine.holds).isEmpty();
    }

    @Test
    void a_second_operation_makes_the_whole_api_wait() {
        askForQuiet("1", "getPet", "listShelters");

        RunLoop.Outcome outcome = loop().budget(Duration.ofMillis(2500))
                .schedule(WITHOUT_A_FIRST_ROUND).run();

        assertThat(engine.holds).describedAs("the engine holds what it already has").isNotEmpty();
        assertThat(engine.firstQuiet.get())
                .describedAs("nothing was sent while the whole API waited: %s", outcome)
                .isEqualTo(Duration.ofSeconds(1));
        Waited.WholeApi whole = outcome.waited().orElseThrow().wholeApi();
        assertThat(whole.times()).isPositive();
        assertThat(whole.waited()).isGreaterThanOrEqualTo(Duration.ofSeconds(1));
    }

    @Test
    void the_whole_apis_wait_ends_with_the_run() {
        askForQuiet("3600", "listPets", "addPet", "getPet", "listShelters");

        RunLoopScenario scenario = loop().schedule(WITHOUT_A_FIRST_ROUND);
        RunLoop.Outcome outcome = scenario.run();

        assertThat(scenario.returnedAt())
                .describedAs("an hour asked for, and the run still ends with its time")
                .isEqualTo(scenario.deadline());
        Waited.WholeApi whole = outcome.waited().orElseThrow().wholeApi();
        assertThat(whole.times()).isEqualTo(1);
        assertThat(whole.waited()).isLessThanOrEqualTo(BUDGET);
        assertThat(outcome.sent()).describedAs("%s", outcome).isLessThan(50);
        assertThat(engine.holds)
                .describedAs("a wait that lasts to the end holds the engine for good")
                .contains(ToldToWait.FOR_GOOD);
        assertThat(engine.dropped.get())
                .describedAs("and what it holds is dropped once the run stops sending, never sent")
                .isEqualTo(1);
    }

    @Test
    void a_stop_ends_the_whole_apis_wait() {
        askForQuiet("3600", "listPets", "addPet", "getPet", "listShelters");
        Duration stopped = Duration.ofMillis(500);

        RunLoopScenario scenario = loop().budget(Duration.ofSeconds(30))
                .schedule(WITHOUT_A_FIRST_ROUND).stop(stoppedAfter(clock, stopped));
        RunLoop.Outcome outcome = scenario.run();

        assertThat(outcome.cutShort()).isTrue();
        assertThat(scenario.returnedAt())
                .describedAs("thirty seconds of quiet asked for, and the stop heard at once")
                .isBetween(stopped, stopped.plus(A_LOOK));
        assertThat(outcome.waited().orElseThrow().wholeApi().times()).isEqualTo(1);
    }

    @Test
    void a_round_with_nothing_to_send_is_sat_out() {
        model = new SwaggerSpecificationParser().parse("a-single-operation.yaml");
        engine.answersWith(testCase -> Optional.of(429));

        RunLoopScenario scenario = loop().budget(Duration.ofMillis(2500));
        RunLoop.Outcome outcome = scenario.run();

        assertThat(outcome.passes()).describedAs("%s", outcome).isLessThan(20);
        assertThat(outcome.sent()).describedAs("sent again once its wait was over: %s", outcome)
                .isGreaterThan(1);
        assertThat(scenario.returnedAt())
                .describedAs("not ended as a run that could send nothing")
                .isEqualTo(scenario.deadline());
        assertThat(outcome.waited().orElseThrow().operations()).singleElement()
                .satisfies(search -> assertThat(search.turnsSkipped()).isLessThan(20));
    }

    @Test
    void a_round_with_a_request_not_built_looks_again_soon() {
        TestCase read = TestCase.of(model.operations().stream().map(Operation::id)
                .filter(id -> id.value().equals("getPet")).findFirst().orElseThrow(), List.of());

        // No request can be built on an address that carries a query.
        RunLoop.Outcome outcome = loop().schedule(WITHOUT_A_FIRST_ROUND)
                .address("https://api.example?key=abc")
                .beforeTheLoop((scheduler, watchers) -> watchers.waits().settled(read.operation(),
                        answered(read, HttpRequestRecord.of(HttpMethod.GET, "https://api.example/pets/7"),
                                429, List.of(Header.of("Retry-After", "3600")), "[]", clock.instant())))
                .run();

        assertThat(outcome.waited().orElseThrow().operations()).singleElement()
                .satisfies(getPet -> assertThat(getPet.turnsSkipped()).isPositive());
        assertThat(outcome.notAssembled()).isPositive();
        assertThat(outcome.passes())
                .describedAs("a request that could not be built may be built the next time: %s",
                        outcome)
                .isGreaterThan(5);
    }

    @Test
    void a_round_is_sat_out_whatever_an_earlier_one_could_not_build() {
        model = ApiModel.of("One operation", "1.0.0", model.operations().stream()
                .filter(operation -> operation.id().value().equals("getPet")).toList());
        engine.answersWith(testCase -> Optional.of(engine.asked() > 1 ? 429 : 200));
        engine.answersWithHeaders(testCase -> List.of(Header.of("Retry-After", "3600")));
        // The only source of values: it has none once, for the turn after the first request.
        AtomicBoolean hadNone = new AtomicBoolean();
        Dictionary identifiers = new Dictionary() {
            @Override
            public List<JsonValue> valuesFor(ValueRequest request) {
                return engine.asked() == 1 && hadNone.compareAndSet(false, true)
                        ? List.of() : List.of(JsonValue.of(7));
            }

            @Override
            public String name() {
                return "identifiers";
            }
        };
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(model, SEED,
                List.of(identifiers), new Campaign(List.of(new Campaign.PlannedStrategy("listed",
                        100, List.of(new Campaign.Entry.Single(
                                new Campaign.Source.OneList("identifiers"))))),
                        WhichOperations.everything()));

        RunLoop.Outcome outcome = loop().schedule(WITHOUT_A_FIRST_ROUND).generator(generator)
                .workAhead(1).run();

        assertThat(outcome.notGenerated()).describedAs("the premise: %s", outcome).isEqualTo(1);
        assertThat(outcome.waited().orElseThrow().operations()).singleElement()
                .satisfies(getPet -> assertThat(getPet.turnsSkipped())
                        .describedAs("one round skipped, then sat out to the end: %s", outcome)
                        .isEqualTo(1));
    }

    @Test
    void a_quiet_is_idle_time_the_api_asked_for() {
        engine.idleGrows = true;
        askForQuiet("1", "getPet", "listShelters");

        RunLoop.Outcome outcome = loop().schedule(WITHOUT_A_FIRST_ROUND).run();

        Waited waited = outcome.waited().orElseThrow();
        assertThat(waited.wholeApi().times())
                .describedAs("the premise: the whole API waited, and no round was sat out, since the "
                        + "other two operations were never told to wait: %s", outcome)
                .isPositive();
        assertThat(waited.idle()).isPositive();
    }

    @Test
    void a_round_sat_out_is_idle_time_the_api_asked_for() {
        model = new SwaggerSpecificationParser().parse("a-single-operation.yaml");
        engine.idleGrows = true;
        askForQuiet("1", "listPets");

        RunLoop.Outcome outcome = loop().schedule(WITHOUT_A_FIRST_ROUND).run();

        Waited waited = outcome.waited().orElseThrow();
        assertThat(waited.wholeApi().times())
                .describedAs("the premise: one operation waiting alone is no quiet of the whole "
                        + "API: %s", outcome)
                .isZero();
        assertThat(waited.idle()).isPositive();
    }

    @Test
    void the_request_a_quiet_held_up_goes_next() {
        // A second operation told to wait while the first still waits makes the whole API wait.
        // Each answers 429 once, so that neither is still waiting when the quiet ends.
        Predicate<TestCase> refused = testCase -> {
            String operation = testCase.operation().value();
            return List.of("addPet", "getPet").contains(operation)
                    && engine.askedFor(operation) == 1;
        };
        engine.answersWith(testCase -> Optional.of(refused.test(testCase) ? 429 : 200));
        engine.answersWithHeaders(testCase -> refused.test(testCase)
                ? List.of(Header.of("Retry-After", "1")) : List.of());

        RunLoop.Outcome outcome = loop().budget(Duration.ofSeconds(30)).workAhead(1).mostRequests(6)
                .schedule(WITHOUT_A_FIRST_ROUND).run();

        assertThat(outcome.waited().orElseThrow().wholeApi().times())
                .describedAs("the premise: the whole API waited once: %s", outcome)
                .isEqualTo(1);
        assertThat(engine.everySend).extracting(Map.Entry::getKey)
                .describedAs("the list of shelters had its turn when the quiet began")
                .containsExactly("listPets", "addPet", "getPet", "listShelters", "listPets",
                        "addPet");
    }

    @Test
    void a_whole_api_wait_delays_the_opening_lap() {
        askForQuiet("1", "listPets", "listShelters");

        RunLoop.Outcome outcome = loop().budget(Duration.ofSeconds(3)).run();

        assertThat(engine.firstSent.get("addPet"))
                .describedAs("the creations of the lap waited for the whole API's quiet")
                .isEqualTo(engine.firstAnswered.get("listShelters").plusSeconds(1));
        assertThat(outcome.refusedLap()).describedAs("a 429 is no refusal of a key").isEmpty();
    }

    @Test
    void a_broken_hold_loses_nothing() {
        engine.whenHeld = () -> {
            throw new IllegalStateException("the engine broke while asked to hold");
        };
        askForQuiet("1", "getPet", "listShelters");

        RunLoopScenario scenario = loop().budget(Duration.ofMillis(2500))
                .schedule(WITHOUT_A_FIRST_ROUND);
        RunLoop.Outcome outcome = scenario.run();

        assertThat(engine.holds).isNotEmpty();
        assertThat(outcome.answered()).describedAs("%s", outcome).isEqualTo(outcome.sent());
        assertThat(outcome.stillOwed()).isZero();
        assertThat(scenario.returnedAt())
                .describedAs("a slot never given back would hold the end up for the whole wait "
                        + "for stragglers")
                .isEqualTo(scenario.deadline());
    }

    @Test
    void switched_off_nothing_waits() {
        askForQuiet("3600", "getPet", "listShelters");

        RunLoop.Outcome outcome = loop().waitWhenToldTo(false).schedule(WITHOUT_A_FIRST_ROUND).run();

        assertThat(outcome.waited()).isEmpty();
        assertThat(engine.holds).isEmpty();
        assertThat(engine.askedFor("getPet")).describedAs("%s", outcome)
                .isGreaterThan(WORK_AHEAD * 2L);
    }

    @Test
    void a_request_is_built_when_its_turn_comes() {
        Duration between = Duration.ofMillis(200);
        engine.keepsTo(between);
        engine.idleGrows = true;

        RunLoopScenario scenario = loop().schedule(WITHOUT_A_FIRST_ROUND);
        RunLoop.Outcome outcome = scenario.run();

        assertThat(outcome.sent()).describedAs("%s", outcome)
                .isEqualTo(BUDGET.dividedBy(between) + 1);
        assertThat(engine.shortestGap())
                .describedAs("the loop waited for each turn rather than handing requests over to "
                        + "wait for it")
                .isEqualTo(between);
        assertThat(outcome.waited().orElseThrow().idle())
                .describedAs("quiet the rate made is not quiet the API asked for")
                .isZero();
        assertThat(scenario.returnedAt())
                .describedAs("the wait for the rate holds no room, so the run ended with its time: "
                        + "%s", outcome)
                .isEqualTo(scenario.deadline());
    }

    @Test
    void the_request_the_rate_held_up_goes_next() {
        engine.keepsTo(Duration.ofMillis(50));

        loop().budget(Duration.ofSeconds(30)).mostRequests(5).schedule(WITHOUT_A_FIRST_ROUND).run();

        assertThat(engine.everySend).extracting(Map.Entry::getKey)
                .containsExactly("listPets", "addPet", "getPet", "listShelters", "listPets");
    }

    @Test
    void the_rate_does_not_hold_the_run_past_its_deadline() {
        engine.keepsTo(Duration.ofSeconds(30));

        RunLoopScenario scenario = loop().budget(Duration.ofSeconds(1))
                .schedule(WITHOUT_A_FIRST_ROUND);
        RunLoop.Outcome outcome = scenario.run();

        assertThat(outcome.sent())
                .describedAs("the premise: the rate let only one request out: %s", outcome)
                .isEqualTo(1);
        assertThat(scenario.returnedAt()).isEqualTo(scenario.deadline());
    }

    @Test
    void a_series_goes_on_past_a_step_left_alone() {
        engine.repliesWith(testCase -> "{\"id\": 7}");
        askForQuiet("3600", "listPets");

        // Create a pet, read it, read the list it belongs to, read it again. The list is told to
        // wait the first time it is asked for, and every series after that has to go on without it.
        loop().schedule(WITHOUT_A_FIRST_ROUND).generator(seriesOnly(model)).run();

        List<List<Integer>> stepsBySeries = engine.series().stream()
                .map(series -> series.stream().map(step -> step.sequence().orElseThrow().step())
                        .toList())
                .toList();
        assertThat(stepsBySeries)
                .describedAs("a series read its pet again with the list it belongs to left out: %s",
                        stepsBySeries)
                .anySatisfy(steps -> assertThat(steps).contains(4).doesNotContain(3));
    }

    @Test
    void a_series_goes_on_past_a_step_not_put_on_the_wire() {
        // Create a pet, read it, read the list it belongs to, read it again.
        RunLoop.Outcome outcome = loop().budget(Duration.ofSeconds(30))
                .schedule(WITHOUT_A_FIRST_ROUND).generator(seriesOnly(model))
                .address("https://api.example?key=abc")
                // The first two steps are answered here, since the loop is given an address that
                // carries a query, and no request can be built on one.
                .beforeTheLoop((scheduler, watchers) -> {
                    int stepsAnswered = 0;
                    while (stepsAnswered < 2) {
                        Scheduler.Instruction.Send turn = (Scheduler.Instruction.Send) scheduler.next();
                        TestCase testCase = scheduler.testCaseFor(turn).orElseThrow();
                        if (testCase.sequence().isPresent()) {
                            scheduler.heard(testCase, Optional.of(answered(testCase,
                                    HttpRequestRecord.of(turn.operation().method(), "https://api.example"),
                                    200, List.of(), "{\"id\": 7}", clock.instant())));
                            stepsAnswered++;
                        }
                    }
                })
                .run();

        assertThat(outcome.notAssembled())
                .describedAs("the list, the last read of the series, and the turns of the two "
                        + "operations the round had left: %s", outcome)
                .isEqualTo(4);
    }

    private RunLoopScenario loop() {
        return RunLoopScenario.onAMovedClock(clock, model, engine);
    }

    private void askForQuiet(String retryAfter, String... operations) {
        List<String> quiet = List.of(operations);
        engine.answersWith(testCase -> Optional.of(
                quiet.contains(testCase.operation().value()) ? 429 : 200));
        engine.answersWithHeaders(testCase -> quiet.contains(testCase.operation().value())
                ? List.of(Header.of("Retry-After", retryAfter)) : List.of());
    }
}
