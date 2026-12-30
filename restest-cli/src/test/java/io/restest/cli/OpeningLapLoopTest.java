package io.restest.cli;

import static io.restest.cli.RunLoopScenario.BUDGET;
import static io.restest.cli.RunLoopScenario.SEED;
import static io.restest.cli.RunLoopScenario.WITHOUT_A_FIRST_ROUND;
import static io.restest.cli.RunLoopScenario.WORK_AHEAD;
import static io.restest.cli.RunLoopScenario.heldOnceFor;
import static io.restest.cli.RunLoopScenario.seriesOnly;
import static io.restest.cli.RunLoopScenario.withPatience;
import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.event.RunEvent;
import io.restest.core.event.RunListener;
import io.restest.core.execution.ParameterValue;
import io.restest.core.execution.TestCase;
import io.restest.core.execution.ValueOrigin;
import io.restest.core.json.JsonValue;
import io.restest.core.model.ApiModel;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.ParameterLocation;
import io.restest.core.settings.ScheduleSettings;
import io.restest.core.settings.Settings;
import io.restest.gen.Campaigns;
import io.restest.gen.Dictionaries;
import io.restest.gen.RandomTestCaseGenerator;
import io.restest.spec.SwaggerSpecificationParser;
import java.time.Duration;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

// On a thread of its own, a test fails even when a loop gone wrong never hears it is stopped.
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class OpeningLapLoopTest {

    // A wait whose last look is shorter than the others.
    private static final Duration NOT_ONLY_WHOLE_LOOKS = Duration.ofMillis(220);

    private final ApiModel model = new SwaggerSpecificationParser().parse("pet-shelter.yaml");
    private final MovedClock clock = new MovedClock();
    private final ApiEngine engine = new ApiEngine(clock, clock::after);

    @Test
    void the_first_round_sends_every_operation_once_in_stages() {
        List<String> heard = new CopyOnWriteArrayList<>();

        loop().listening(events -> events.subscribe(event -> {
            switch (event) {
                case RunEvent.PhaseStarted started -> heard.add("[" + started.phase());
                case RunEvent.PhaseFinished finished -> heard.add(finished.phase() + "]");
                case RunEvent.TestCasePlanned planned ->
                        heard.add(planned.testCase().operation().value());
                default -> { }
            }
        })).run();

        assertThat(heard.subList(0, 6)).containsExactly("[opening lap", "listPets",
                "listShelters", "addPet", "getPet", "opening lap]");
        assertThat(heard.subList(6, heard.size()))
                .describedAs("and then goes round in the order the document declares them")
                .startsWith("listPets", "addPet", "getPet", "listShelters");
    }

    @Test
    void each_stage_of_the_first_round_waits_for_the_one_before() {
        engine.takes(request -> request.method() == io.restest.core.model.HttpMethod.POST
                ? Duration.ofMillis(300) : Duration.ofMillis(1));

        loop().run();

        assertThat(engine.firstSent.get("getPet"))
                .describedAs("reading one pet waits for the pet being created to be answered, "
                        + "which took three hundred milliseconds")
                .isEqualTo(engine.firstAnswered.get("addPet"));
        assertThat(engine.firstSent.get("addPet"))
                .describedAs("and creating one waits for the lists")
                .isEqualTo(engine.firstAnswered.get("listPets"))
                .isEqualTo(engine.firstAnswered.get("listShelters"));
    }

    @Test
    void a_stage_of_the_first_round_waits_for_its_own_answers_only() {
        // The list of shelters is answered after its stage has given up on it, so the answer to the
        // list of pets, the other request of that stage, is left over.
        engine.takes(request -> request.url().endsWith("/shelters") ? Duration.ofSeconds(3)
                : request.method() == HttpMethod.POST ? Duration.ofMillis(300)
                        : Duration.ofMillis(1));

        loop().budget(Duration.ofSeconds(30)).mostRequests(model.operations().size())
                .schedule(withPatience(Duration.ofSeconds(2))).run();

        assertThat(engine.firstSent.get("addPet"))
                .describedAs("the premise: the first stage gave up on the list of shelters")
                .isLessThan(engine.firstAnswered.get("listShelters"));
        assertThat(engine.firstSent.get("getPet"))
                .describedAs("reading one pet waited for the pet being created to be answered")
                .isEqualTo(engine.firstAnswered.get("addPet"));
    }

    @Test
    void each_stage_is_built_from_what_the_stage_before_brought_back() {
        // The list of pets names pet seven, and reading one pet is two stages later. A listener
        // that is slow to hear the first list is subscribed ahead of the memory, so that answer is
        // in long before the memory has heard it: waiting for the answers alone would build that
        // read from nothing, and only waiting for them to be heard gets pet seven into it.
        engine.repliesWith(testCase -> testCase.operation().value().equals("listPets")
                ? "[{\"id\": 7, \"name\": \"Rex\", \"petId\": 7}]" : "[]");
        // With a creation's body never filled afresh. The name in it is the sign that the list was
        // heard, and a body filled afresh would invent the name instead of taking the one the list
        // brought back, whatever the memory had heard by then.
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(model, SEED,
                Dictionaries.fuzzing().map(List::of).orElse(List.of()), Campaigns.carried(),
                Settings.from(Map.of("generation.freshWhereMade", "false")));
        List<TestCase> planned = new CopyOnWriteArrayList<>();

        loop().generator(generator).listening(events -> {
            events.subscribe(slowToHearPets());
            generator.runListeners().forEach(events::subscribe);
            events.subscribe(plannedInto(planned));
        }).run();

        // The stage straight after the list: the creation's body fills its name from the name
        // the list brought back, which is kafka's shape - the list in one stage, the creations in
        // the next - and holds the wait after the very first stage to account.
        JsonValue createdWith = planned.stream()
                .filter(testCase -> testCase.operation().value().equals("addPet"))
                .findFirst()
                .orElseThrow()
                .body()
                .orElseThrow()
                .value();
        assertThat(((JsonValue.JsonObject) createdWith).member("name"))
                .describedAs("the first round's creation names the pet the list named")
                .contains(JsonValue.of("Rex"));
        ParameterValue petId = planned.stream()
                .filter(testCase -> testCase.operation().value().equals("getPet"))
                .findFirst()
                .orElseThrow()
                .parameterValue("petId", ParameterLocation.PATH)
                .orElseThrow();
        assertThat(petId.value())
                .describedAs("the first round's read of one pet names the pet the list named")
                .isEqualTo(JsonValue.of(7));
        assertThat(petId.origin()).isInstanceOf(ValueOrigin.Derived.class);
    }

    @Test
    void a_stage_of_the_first_round_does_not_follow_the_hour() {
        engine.takes(request -> engine.asked() <= 1 ? Duration.ofSeconds(30) : Duration.ofMillis(1));
        clock.after(Duration.ofMillis(100), () -> clock.moveTheHourBy(Duration.ofHours(-1)));

        loop().budget(Duration.ofSeconds(30)).mostRequests(model.operations().size())
                .schedule(withPatience(NOT_ONLY_WHOLE_LOOKS)).run();

        assertThat(engine.firstSent.get("addPet")).isEqualTo(NOT_ONLY_WHOLE_LOOKS);
    }

    @Test
    void a_stage_of_the_first_round_waits_for_the_reports_no_longer_than_it_may() {
        loop().budget(Duration.ofSeconds(30)).mostRequests(model.operations().size())
                .schedule(withPatience(NOT_ONLY_WHOLE_LOOKS))
                .listening(events -> events.subscribe(heldOnceFor(clock, Duration.ofSeconds(10))))
                .run();

        assertThat(engine.firstAnswered.get("listShelters"))
                .describedAs("the premise: the answers were in, and not heard")
                .isEqualTo(Duration.ofMillis(1));
        assertThat(engine.firstSent.get("addPet")).isEqualTo(NOT_ONLY_WHOLE_LOOKS);
    }

    @Test
    void a_series_waits_for_each_answer() {
        engine.takes(request -> Duration.ofMillis(30));
        engine.repliesWith(testCase -> "{\"id\": 7}");

        // Reading around a pet: create it, read it, read the list, read it again - four steps,
        // each of which has to wait for the one before.
        loop().schedule(WITHOUT_A_FIRST_ROUND).generator(seriesOnly(model)).run();

        Collection<List<TestCase>> bySeries = engine.series();
        assertThat(bySeries)
                .describedAs("series went further than their creation")
                .anySatisfy(series -> assertThat(series).hasSizeGreaterThan(2));
        for (List<TestCase> series : bySeries) {
            series.sort(Comparator.comparingInt(step -> step.sequence().orElseThrow().step()));
            for (int at = 1; at < series.size(); at++) {
                TestCase before = series.get(at - 1);
                TestCase after = series.get(at);
                assertThat(engine.answeredAt.get(before))
                        .describedAs("step %d was answered before step %d went out",
                                before.sequence().orElseThrow().step(),
                                after.sequence().orElseThrow().step())
                        .isNotNull()
                        .isLessThanOrEqualTo(engine.stepsSentAt.get(after));
            }
            TestCase creation = series.get(0);
            Duration created = engine.answeredAt.get(creation);
            if (created != null && created.compareTo(BUDGET.minusMillis(300)) < 0) {
                assertThat(series)
                        .describedAs("a creation answered well before the deadline was followed "
                                + "by the next step of its series")
                        .hasSizeGreaterThan(1);
            }
        }
    }

    @Test
    void a_request_never_answered_holds_the_first_round_up_for_one_wait_at_most() {
        // The first request of the round - the list of pets - never comes back within the run.
        engine.takes(request -> engine.asked() <= 1 ? Duration.ofSeconds(30) : Duration.ofMillis(1));
        ScheduleSettings patientForAFifth = withPatience(Duration.ofMillis(200));

        RunLoop.Outcome outcome = loop().budget(Duration.ofMillis(2500)).schedule(patientForAFifth)
                .run();

        assertThat(engine.firstSent.get("addPet"))
                .describedAs("the round waited its fifth of a second for the list, then went on")
                .isEqualTo(Duration.ofMillis(200));
        assertThat(outcome.sent())
                .describedAs("and the rest of the run went ahead as usual: %s", outcome)
                .isGreaterThan(WORK_AHEAD * 10L);
        assertThat(outcome.stillOwed())
                .describedAs("the one that never came back is reported rather than waited out")
                .isEqualTo(1);
    }

    private RunLoopScenario loop() {
        return RunLoopScenario.onAMovedClock(clock, model, engine);
    }

    private RunListener slowToHearPets() {
        AtomicBoolean heldUpOnce = new AtomicBoolean();
        return event -> {
            if (event instanceof RunEvent.InteractionCompleted completed
                    && completed.interaction().testCase().operation().value().equals("listPets")
                    && heldUpOnce.compareAndSet(false, true)) {
                clock.holdListenerFor(Duration.ofMillis(300));
            }
        };
    }

    private static RunListener plannedInto(List<TestCase> planned) {
        return event -> {
            if (event instanceof RunEvent.TestCasePlanned sent) {
                planned.add(sent.testCase());
            }
        };
    }
}
