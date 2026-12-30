package io.restest.cli;

import static io.restest.cli.RunLoopScenario.WITHOUT_A_FIRST_ROUND;
import static io.restest.cli.RunLoopScenario.WORK_AHEAD;
import static io.restest.cli.RunLoopScenario.stoppedAfter;
import static io.restest.cli.RunLoopScenario.withPatience;
import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.model.ApiModel;
import io.restest.core.settings.ScheduleSettings;
import io.restest.spec.SwaggerSpecificationParser;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

// On a thread of its own, a test fails even when a loop gone wrong never hears it is stopped.
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class RefusedLapLoopTest {

    private final ApiModel model = new SwaggerSpecificationParser().parse("pet-shelter.yaml");
    private final MovedClock clock = new MovedClock();
    private final ApiEngine engine = new ApiEngine(clock, clock::after);

    @Test
    void a_run_refused_its_whole_opening_lap_stops_there() {
        engine.answersWith(testCase -> Optional.of(401));

        RunLoopScenario scenario = loop().budget(Duration.ofSeconds(30));
        RunLoop.Outcome outcome = scenario.run();

        assertThat(outcome.refusedLap()).describedAs("%s", outcome).isPresent();
        long lap = outcome.refusedLap().orElseThrow().lapRequests();
        assertThat(lap).describedAs("one request for each operation")
                .isEqualTo(model.operations().size());
        assertThat(outcome.sent())
                .describedAs("nothing after the lap but what the engine had already been handed")
                .isLessThanOrEqualTo(lap + WORK_AHEAD);
        assertThat(outcome.stillOwed())
                .describedAs("the answers still owed were waited for, as at the end of a run")
                .isZero();
        assertThat(outcome.cutShort()).describedAs("nobody stopped it from outside").isFalse();
        assertThat(scenario.returnedAt())
                .describedAs("thirty seconds were given")
                .isEqualTo(engine.lastEnded)
                .isLessThan(Duration.ofSeconds(10));
    }

    @Test
    void one_operation_answered_otherwise_keeps_the_run_going() {
        engine.answersWith(testCase -> Optional.of(
                testCase.operation().value().equals("listShelters") ? 200 : 401));

        RunLoop.Outcome outcome = loop().run();

        assertThat(outcome.refusedLap()).describedAs("%s", outcome).isEmpty();
        assertThat(outcome.passes()).describedAs("it went round again and again").isGreaterThan(1);
    }

    @Test
    void a_slow_answer_to_the_lap_is_heard_before_the_run_decides() {
        // Everything is refused at once except the list of shelters, which anybody may read and
        // which takes longer than the lap waits for it. Decided when the lap ended, the run would
        // have stopped without hearing the one operation that would have let it in.
        engine.answersWith(testCase -> Optional.of(
                testCase.operation().value().equals("listShelters") ? 200 : 401));
        engine.takes(request -> request.url().endsWith("/shelters")
                ? Duration.ofMillis(800) : Duration.ofMillis(1));

        for (Duration patience : List.of(Duration.ofMillis(200), Duration.ZERO)) {
            ScheduleSettings impatient = withPatience(patience);

            RunLoop.Outcome outcome = loop().budget(Duration.ofMillis(2000)).schedule(impatient)
                    .run();

            assertThat(outcome.refusedLap())
                    .describedAs("waiting %s for each stage: %s", patience, outcome).isEmpty();
            assertThat(outcome.sent())
                    .describedAs("and the run went on sending, waiting %s for each stage", patience)
                    .isGreaterThan(model.operations().size() + WORK_AHEAD);
        }
    }

    @Test
    void a_lap_request_with_no_reply_keeps_the_run_going() {
        engine.answersWith(testCase -> testCase.operation().value().equals("listShelters")
                ? Optional.empty() : Optional.of(401));

        RunLoop.Outcome outcome = loop().run();

        assertThat(outcome.refusedLap()).describedAs("%s", outcome).isEmpty();
        assertThat(outcome.passes()).isGreaterThan(1);
    }

    @Test
    void a_run_with_no_lap_over_is_never_stopped_this_way() {
        engine.answersWith(testCase -> Optional.of(401));

        RunLoop.Outcome noLap = loop().schedule(WITHOUT_A_FIRST_ROUND).run();
        assertThat(noLap.refusedLap()).describedAs("without a lap: %s", noLap).isEmpty();
        assertThat(noLap.passes()).isGreaterThan(1);

        RunLoop.Outcome smallerThanTheLap = loop().budget(Duration.ofSeconds(30)).mostRequests(2)
                .run();
        assertThat(smallerThanTheLap.refusedLap())
                .describedAs("a run of two requests never ends its lap: %s", smallerThanTheLap)
                .isEmpty();
        assertThat(smallerThanTheLap.sent()).isEqualTo(2);

        RunLoop.Outcome switchedOff = loop().watchTheLap(false).run();
        assertThat(switchedOff.refusedLap()).describedAs("switched off: %s", switchedOff).isEmpty();
        assertThat(switchedOff.passes()).isGreaterThan(1);
    }

    @Test
    void a_lap_nothing_answered_is_not_refused() {
        engine.answersWith(testCase -> Optional.empty());

        RunLoop.Outcome outcome = loop().run();

        assertThat(outcome.refusedLap()).describedAs("%s", outcome).isEmpty();
        assertThat(outcome.nothingAnswered()).isTrue();
    }

    @Test
    void a_lap_that_settles_after_the_time_is_up_did_not_stop_the_run() {
        // Every answer is 401, but the list of shelters takes longer than the whole run: the lap is
        // over, still waiting for it, when the time runs out, and it settles only while the run
        // waits for its answers. The run spent its budget; the API did not stop it.
        engine.answersWith(testCase -> Optional.of(401));
        engine.takes(request -> request.url().endsWith("/shelters")
                ? Duration.ofMillis(1500) : Duration.ofMillis(1));
        ScheduleSettings impatient = withPatience(Duration.ofMillis(100));

        RunLoop.Outcome outcome = loop().budget(Duration.ofMillis(800)).schedule(impatient).run();

        assertThat(outcome.stillOwed())
                .describedAs("the premise: the slow requests were waited for, and came back: %s",
                        outcome)
                .isZero();
        assertThat(outcome.refusedLap()).describedAs("%s", outcome).isEmpty();
    }

    @Test
    void a_slow_401_to_the_lap_stops_the_run_when_it_arrives() {
        // The list of shelters takes longer than the lap waits for it, so the lap is over before it
        // is answered and the run goes on sending; when the 401 comes, the next request is where
        // the run stops.
        Duration sheltersTake = Duration.ofSeconds(2);
        engine.answersWith(testCase -> Optional.of(401));
        engine.takes(request -> request.url().endsWith("/shelters")
                ? sheltersTake : Duration.ofMillis(1));

        for (Duration patience : List.of(Duration.ofMillis(200), Duration.ZERO)) {
            Duration began = clock.passed();
            RunLoopScenario scenario = loop().budget(Duration.ofSeconds(30))
                    .schedule(withPatience(patience));
            RunLoop.Outcome outcome = scenario.run();

            assertThat(outcome.refusedLap())
                    .describedAs("waiting %s for each stage: %s", patience, outcome).isPresent();
            assertThat(outcome.sent())
                    .describedAs("the premise: it went on sending while it waited for the answer")
                    .isGreaterThan(model.operations().size());
            assertThat(scenario.returnedAt())
                    .describedAs("it stopped once the answer was in, and waited only for the lists "
                            + "of shelters it had sent before")
                    .isEqualTo(engine.lastEnded)
                    .isLessThanOrEqualTo(engine.firstAnsweredAfter("listShelters", began)
                            .plus(sheltersTake));
        }
    }

    @Test
    void a_401_that_makes_room_lets_nothing_more_out() {
        // The lap is over long before its list of shelters is answered, and what is sent after the
        // lap is answered a second later than that, so every slot is taken when the 401 comes.
        int lap = model.operations().size();
        engine.answersWith(testCase -> Optional.of(401));
        engine.takes(request -> engine.asked() > lap ? Duration.ofSeconds(3)
                : request.url().endsWith("/shelters") ? Duration.ofSeconds(2)
                        : Duration.ofMillis(1));

        RunLoop.Outcome outcome = loop().budget(Duration.ofSeconds(30))
                .schedule(withPatience(Duration.ofMillis(200))).run();

        Duration refusedAt = engine.firstAnswered.get("listShelters");
        assertThat(engine.everySend.stream()
                .filter(send -> send.getValue().compareTo(refusedAt) < 0))
                .describedAs("the premise: the lap was over and every other slot was taken")
                .hasSize(lap + WORK_AHEAD - 1);
        assertThat(engine.asked()).describedAs("nothing was sent after the 401: %s", outcome)
                .isEqualTo(lap + WORK_AHEAD - 1);
        assertThat(outcome.refusedLap()).describedAs("%s", outcome).isPresent();
    }

    @Test
    void a_run_refused_as_it_reaches_its_size_says_so() {
        int lap = model.operations().size();
        RefusingInsideTheCall refusing = new RefusingInsideTheCall(lap + 1, clock);

        RunLoop.Outcome outcome = RunLoopScenario.onAMovedClock(clock, model, refusing)
                .budget(Duration.ofSeconds(30)).schedule(withPatience(Duration.ZERO))
                .mostRequests(lap + 1).run();

        assertThat(outcome.sent()).describedAs("the premise: it reached its size: %s", outcome)
                .isEqualTo(lap + 1);
        assertThat(outcome.refusedLap()).describedAs("%s", outcome).isPresent();
    }

    @Test
    void a_refused_run_stopped_from_outside_while_it_waits_says_both() {
        // The lap is over before the list of shelters answers; everything sent after it takes
        // seconds, so the run is waiting for those when the 401 arrives and it stops, and it is
        // still waiting for them when it is stopped from outside.
        engine.answersWith(testCase -> Optional.of(401));
        engine.takes(request -> request.url().endsWith("/shelters") && engine.asked() <= 4
                ? Duration.ofMillis(800)
                : engine.asked() <= 4 ? Duration.ofMillis(1) : Duration.ofSeconds(4));

        RunLoop.Outcome outcome = loop().budget(Duration.ofSeconds(30))
                .schedule(withPatience(Duration.ofMillis(200)))
                .stop(stoppedAfter(clock, Duration.ofMillis(1600))).run();

        assertThat(outcome.refusedLap()).describedAs("%s", outcome).isPresent();
        assertThat(outcome.cutShort()).describedAs("%s", outcome).isTrue();
        assertThat(outcome.stillOwed())
                .describedAs("the requests sent after the lap were still on their way")
                .isPositive();
    }

    private RunLoopScenario loop() {
        return RunLoopScenario.onAMovedClock(clock, model, engine);
    }
}
