package io.restest.cli;

import static io.restest.cli.RunLoopScenario.A_LOOK;
import static io.restest.cli.RunLoopScenario.INTERRUPT_GRACE;
import static io.restest.cli.RunLoopScenario.STRAGGLER_TIMEOUT;
import static io.restest.cli.RunLoopScenario.WITHOUT_A_FIRST_ROUND;
import static io.restest.cli.RunLoopScenario.WORK_AHEAD;
import static io.restest.cli.RunLoopScenario.heldOnceFor;
import static io.restest.cli.RunLoopScenario.stoppedAfter;
import static io.restest.cli.RunLoopScenario.withPatience;
import static org.assertj.core.api.Assertions.assertThat;

import io.restest.cli.RunLoopScenario.Counting;
import io.restest.core.event.RunEvent;
import io.restest.core.model.ApiModel;
import io.restest.core.settings.ScheduleSettings;
import io.restest.spec.SwaggerSpecificationParser;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

// On a thread of its own, a test fails even when a loop gone wrong never hears it is stopped.
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class StoppedLoopTest {

    private static final Duration EVERY_EVENT_HEARD = Duration.ofSeconds(5);

    private final ApiModel model = new SwaggerSpecificationParser().parse("pet-shelter.yaml");
    private final MovedClock clock = new MovedClock();
    private final ApiEngine engine = new ApiEngine(clock, clock::after);

    @Test
    void a_stop_from_outside_ends_the_run_at_once() {
        Duration stopped = Duration.ofMillis(400);

        RunLoopScenario scenario = loop().budget(Duration.ofSeconds(30))
                .schedule(WITHOUT_A_FIRST_ROUND).stop(stoppedAfter(clock, stopped));
        RunLoop.Outcome outcome = scenario.run();

        assertThat(outcome.cutShort()).describedAs("%s", outcome).isTrue();
        assertThat(scenario.returnedAt())
                .describedAs("thirty seconds were given, and the run stopped when it was told to")
                .isBetween(stopped, stopped.plus(A_LOOK));
        assertThat(outcome.sent()).describedAs("it had been sending until then").isPositive();
        assertThat(engine.asked())
                .describedAs("every request the engine was handed is one the run counted")
                .isEqualTo(outcome.sent());
        assertThat(outcome.answered())
                .describedAs("the API answered at once, so nothing was left owed: %s", outcome)
                .isEqualTo(outcome.sent());
        assertThat(outcome.stillOwed()).isZero();
    }

    @Test
    void a_stop_waits_for_the_answers_owed_for_its_grace_only() {
        // After the first few, every request takes longer than the whole run: the slots fill with
        // them and stay full, which is what a run stopped with requests in flight looks like.
        engine.takes(request -> engine.asked() <= 20 ? Duration.ofMillis(1)
                : Duration.ofSeconds(30));
        Duration stopped = Duration.ofMillis(600);

        RunLoopScenario scenario = loop().budget(Duration.ofSeconds(30))
                .schedule(WITHOUT_A_FIRST_ROUND).stop(stoppedAfter(clock, stopped));
        RunLoop.Outcome outcome = scenario.run();

        assertThat(outcome.cutShort()).isTrue();
        assertThat(scenario.returnedAt())
                .describedAs("it waited the grace a stopped run is given, not the %s a run at its "
                        + "deadline waits", STRAGGLER_TIMEOUT)
                .isEqualTo(stopped.plus(INTERRUPT_GRACE));
        assertThat(outcome.stillOwed())
                .describedAs("every slot was held by a request that never came back: %s", outcome)
                .isEqualTo(WORK_AHEAD);
        assertThat(outcome.answered() + outcome.stillOwed()).isEqualTo(outcome.sent());
    }

    @Test
    void a_stop_while_waiting_for_the_reports_sends_nothing_more() {
        StopFromOutside stop = new StopFromOutside(clock);
        AtomicLong behindAtTheStop = new AtomicLong();
        AtomicInteger askedAtTheStop = new AtomicInteger();
        AtomicReference<Duration> stopped = new AtomicReference<>();
        // A grace as long as the wait for late answers, for a slot never given back to show.
        RunLoopScenario scenario = loop().budget(Duration.ofSeconds(30))
                .schedule(WITHOUT_A_FIRST_ROUND).announcementsAllowed(1)
                .interruptGrace(STRAGGLER_TIMEOUT).stop(stop);
        // Holds the first announcement until the loop has long been waiting for the reports,
        // then stops the run.
        RunLoop.Outcome outcome = scenario.listening(events -> events.subscribe(event -> {
            if (!stop.asked()) {
                clock.holdListenerFor(Duration.ofMillis(500));
                behindAtTheStop.set(events.undelivered());
                askedAtTheStop.set(engine.asked());
                stopped.set(clock.passed());
                stop.ask();
            }
        })).run();

        assertThat(behindAtTheStop.get())
                .describedAs("the premise: more announcements were waiting than the one allowed")
                .isGreaterThan(1);
        assertThat(outcome.sent()).describedAs("%s", outcome).isPositive();
        assertThat(engine.asked()).describedAs("nothing was sent after the stop: %s", outcome)
                .isEqualTo(askedAtTheStop.get());
        assertThat(scenario.returnedAt()).describedAs("%s", outcome)
                .isBetween(stopped.get(), stopped.get().plus(A_LOOK));
    }

    @Test
    void a_stop_does_not_wait_for_the_reports() {
        Duration stopped = Duration.ofMillis(400);

        RunLoopScenario scenario = loop().budget(Duration.ofSeconds(30)).announcementsAllowed(1)
                .schedule(WITHOUT_A_FIRST_ROUND).stop(stoppedAfter(clock, stopped))
                .listening(events -> events.subscribe(heldOnceFor(clock, Duration.ofSeconds(10))));
        RunLoop.Outcome outcome = scenario.run();

        assertThat(outcome.cutShort()).isTrue();
        assertThat(scenario.returnedAt()).describedAs("the reports were ten seconds behind: %s", outcome)
                .isBetween(stopped, stopped.plus(A_LOOK));
    }

    @Test
    void a_stop_ends_the_wait_for_what_a_stage_brought_back() {
        Duration stopped = Duration.ofMillis(400);

        RunLoopScenario scenario = loop().budget(Duration.ofSeconds(30))
                .schedule(withPatience(Duration.ofSeconds(10))).stop(stoppedAfter(clock, stopped))
                .listening(events -> events.subscribe(heldOnceFor(clock, Duration.ofSeconds(10))));
        RunLoop.Outcome outcome = scenario.run();

        assertThat(outcome.cutShort()).isTrue();
        assertThat(engine.asked()).describedAs("the premise: the first stage was still waiting")
                .isEqualTo(2);
        assertThat(scenario.returnedAt()).describedAs("%s", outcome)
                .isBetween(stopped, stopped.plus(A_LOOK));
    }

    @Test
    void a_stop_after_the_deadline_shortens_the_wait_for_stragglers() {
        engine.takes(request -> Duration.ofSeconds(30));
        Duration stopped = Duration.ofMillis(1200);

        RunLoopScenario scenario = loop().budget(Duration.ofMillis(500))
                .schedule(WITHOUT_A_FIRST_ROUND).stop(stoppedAfter(clock, stopped));
        RunLoop.Outcome outcome = scenario.run();

        assertThat(scenario.returnedAt())
                .describedAs("the run would have waited %s past its deadline; it was stopped "
                        + "during that wait and waited its grace from then", STRAGGLER_TIMEOUT)
                .isEqualTo(stopped.plus(INTERRUPT_GRACE));
        assertThat(outcome.cutShort())
                .describedAs("what was cut short was the wait for evidence already paid for")
                .isTrue();
        assertThat(outcome.stillOwed()).isEqualTo(outcome.sent()).isPositive();
    }

    @Test
    void a_stop_during_the_first_round_cuts_it_short() {
        // Every answer is slower than the round is willing to wait, so the round sits in a wait.
        engine.takes(request -> Duration.ofSeconds(20));
        ScheduleSettings patient = withPatience(Duration.ofSeconds(10));
        List<RunEvent.PhaseFinished> ended = new CopyOnWriteArrayList<>();
        Duration stopped = Duration.ofMillis(400);

        RunLoopScenario scenario = loop().budget(Duration.ofSeconds(30)).schedule(patient)
                .stop(stoppedAfter(clock, stopped)).listening(listening -> listening.subscribe(event -> {
                    if (event instanceof RunEvent.PhaseFinished finished) {
                        ended.add(finished);
                    }
                }));
        RunLoop.Outcome outcome = scenario.run();

        assertThat(scenario.returnedAt())
                .describedAs("the stage would have waited ten seconds for its answers, and the run "
                        + "waited only its grace for them")
                .isBetween(stopped.plus(INTERRUPT_GRACE),
                        stopped.plus(INTERRUPT_GRACE).plus(A_LOOK));
        assertThat(outcome.cutShort()).isTrue();
        assertThat(ended).singleElement()
                .satisfies(round -> assertThat(round.cutShort()).isTrue());
    }

    @Test
    void an_answer_after_the_wait_is_not_announced() {
        // Slower than the grace and quicker than the test: the answers are still on their way when
        // the loop stops waiting, and arrive while everybody is still listening.
        engine.takes(request -> Duration.ofMillis(900));
        StopFromOutside stop = stoppedAfter(clock, Duration.ofMillis(200));
        Counting heard = new Counting();

        RunLoop.Outcome outcome = loop().budget(Duration.ofSeconds(30))
                .schedule(WITHOUT_A_FIRST_ROUND).stop(stop)
                .listening(events -> events.subscribe(heard))
                .afterTheLoop(events -> {
                    clock.sleep(Duration.ofMillis(1500));
                    events.awaitDelivery(EVERY_EVENT_HEARD);
                })
                .run();

        assertThat(outcome.stillOwed()).describedAs("%s", outcome).isPositive();
        assertThat(heard.completed.get())
                .describedAs("what the reports and the stored run hear is what the run counted as "
                        + "answered, and the rest counts as never answered: %s", outcome)
                .isEqualTo(outcome.answered());
    }

    @Test
    void a_loop_that_fails_announces_nothing_afterwards() {
        // Four requests on their way, then an engine that will take no more: the loop fails while
        // their answers are still coming.
        engine.takes(request -> Duration.ofMillis(600));
        engine.refusesFrom = 5;
        Counting heard = new Counting();

        RunLoopScenario scenario = loop().budget(Duration.ofSeconds(30))
                .schedule(WITHOUT_A_FIRST_ROUND)
                .listening(events -> events.subscribe(heard))
                .afterTheLoop(events -> {
                    clock.sleep(Duration.ofMillis(1200));
                    events.awaitDelivery(EVERY_EVENT_HEARD);
                });

        org.assertj.core.api.Assertions.assertThatThrownBy(scenario::run)
                .isInstanceOf(IllegalStateException.class)
                .hasNoSuppressedExceptions();

        assertThat(engine.asked()).describedAs("the premise: four went out").isEqualTo(4);
        assertThat(heard.completed.get())
                .describedAs("their answers came after the loop had failed, and the run had gone "
                        + "on to say it was over")
                .isZero();
    }

    @Test
    void a_wait_too_long_to_count_is_still_a_wait() {
        RunLoop.Outcome outcome = loop().budget(Duration.ofMillis(300))
                .schedule(WITHOUT_A_FIRST_ROUND)
                .stragglerTimeout(Duration.ofMillis(Long.MAX_VALUE))
                .interruptGrace(Duration.ofMillis(Long.MAX_VALUE))
                .run();

        assertThat(outcome.sent()).isPositive();
        assertThat(outcome.stillOwed())
                .describedAs("every answer came back, so the endless wait ended when they had")
                .isZero();
    }

    private RunLoopScenario loop() {
        return RunLoopScenario.onAMovedClock(clock, model, engine);
    }
}
