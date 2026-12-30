package io.restest.cli;

import static io.restest.cli.RunLoopScenario.ANNOUNCEMENTS_ALLOWED;
import static io.restest.cli.RunLoopScenario.WITHOUT_A_FIRST_ROUND;
import static io.restest.cli.RunLoopScenario.WORK_AHEAD;
import static io.restest.cli.RunLoopScenario.seriesOnly;
import static org.assertj.core.api.Assertions.assertThat;

import io.restest.cli.RunLoopScenario.Counting;
import io.restest.core.event.EventStream;
import io.restest.core.event.RunEvent;
import io.restest.core.event.RunListener;
import io.restest.core.model.ApiModel;
import io.restest.spec.SwaggerSpecificationParser;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

// On a thread of its own, a test fails even when a loop gone wrong never hears it is stopped.
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class RunLoopTest {

    private final ApiModel model = new SwaggerSpecificationParser().parse("pet-shelter.yaml");
    private final MovedClock clock = new MovedClock();
    private final ApiEngine engine = new ApiEngine(clock, clock::after);

    @Test
    @DisplayName("the operations are tested over and over until the time runs out")
    void the_whole_budget_is_spent() {
        RunLoop.Outcome outcome = loop().run();

        assertThat(outcome.passes())
                .describedAs("an operation is not tried once and then forgotten")
                .isGreaterThan(1);
        assertThat(outcome.sent())
                .describedAs("more requests went out than there are operations")
                .isGreaterThan(model.operations().size());
        assertThat(outcome.stillOwed())
                .describedAs("every answer arrived before the run gave up waiting: %s", outcome)
                .isZero();
        assertThat(outcome.answered())
                .describedAs("and every one of them was an answer: %s", outcome)
                .isEqualTo(outcome.sent());
    }

    @Test
    @DisplayName("told its size, a run stops once it has sent that many requests, having waited "
            + "for their answers")
    void a_run_of_a_known_size_stops_after_that_many_requests() {
        engine.takes(request -> Duration.ofMillis(1));

        RunLoopScenario scenario = loop().budget(Duration.ofSeconds(30)).mostRequests(12);
        RunLoop.Outcome outcome = scenario.run();

        assertThat(outcome.sent())
                .describedAs("the first round's requests count towards the size: %s", outcome)
                .isEqualTo(12);
        assertThat(outcome.answered()).isEqualTo(12);
        assertThat(outcome.stillOwed())
                .describedAs("the answers to the last requests were waited for: %s", outcome)
                .isZero();
        assertThat(outcome.cutShort())
                .describedAs("a run that ends at its size ended as it was meant to")
                .isFalse();
        assertThat(scenario.returnedAt())
                .describedAs("it ended with its last answer, not with its budget of thirty seconds")
                .isEqualTo(engine.lastEnded)
                .isLessThan(Duration.ofSeconds(10));
    }

    @Test
    @DisplayName("one slow operation does not stop the rest of the API being tested")
    void a_slow_operation_does_not_hold_up_the_run() {
        // One request takes far longer than the budget; everything after it is quick. A loop that
        // insisted on answers in the order it sent them would fill its slots, reach the head of the
        // queue, and sit there for the rest of the run - having sent exactly as many requests as it
        // had slots. Worse, it would report almost no wasted time while doing it, because there
        // would always be that one request in flight.
        engine.takes(request -> engine.asked() <= 1 ? Duration.ofSeconds(30) : Duration.ofMillis(1));

        // Without the first round, whose stages wait for their answers on purpose and have a limit
        // of their own, checked further down. This is about every round after it.
        RunLoop.Outcome outcome = loop().schedule(WITHOUT_A_FIRST_ROUND).run();

        assertThat(outcome.sent())
                .describedAs("one stuck request costs one slot, not the run: %s", outcome)
                .isGreaterThan(WORK_AHEAD * 10L);
        assertThat(outcome.stillOwed())
                .describedAs("and the one that never came back is reported rather than waited out")
                .isEqualTo(1);
    }

    @Test
    @DisplayName("the engine is never asked for more at once than the loop was allowed")
    void the_work_ahead_is_bounded() {
        engine.takes(request -> Duration.ofMillis(5));

        loop().run();

        assertThat(engine.mostAtOnce.get())
                .describedAs("with every request taking its time, the bound is what stops the "
                        + "loop running away")
                .isEqualTo(WORK_AHEAD);
    }

    @Test
    @DisplayName("the loop slows down when the reports cannot keep up, rather than piling work up")
    void announcements_do_not_pile_up_without_limit() {
        engine.takes(request -> Duration.ofMillis(1));

        // A listener slow enough that, unchecked, the loop would leave it tens of thousands of
        // events behind within the budget.
        Undelivered watched = new Undelivered();
        loop().listening(events -> {
            events.subscribe(slowListener());
            watched.stream = events;
            events.subscribe(watched);
        }).run();

        assertThat(watched.highestSeen)
                .describedAs("the backlog is held near its limit rather than growing all run")
                .isGreaterThan(ANNOUNCEMENTS_ALLOWED)
                .isLessThan(ANNOUNCEMENTS_ALLOWED * 2L);
    }

    @Test
    @DisplayName("every request that was sent is announced, and nothing else is")
    void everything_sent_is_announced() {
        Counting heard = new Counting();

        RunLoop.Outcome outcome = loop().listening(events -> events.subscribe(heard)).run();

        assertThat(heard.completed.get()).isEqualTo((int) outcome.sent());
        assertThat(heard.planned.get()).isEqualTo((int) outcome.sent());
    }

    @Test
    @DisplayName("each request and each answer is announced with the moment it was sent or came")
    void each_announcement_says_when_it_was_made() {
        engine.takes(request -> Duration.ofMillis(30));
        Instant began = clock.instant();
        List<Duration> planned = new CopyOnWriteArrayList<>();
        List<Duration> completed = new CopyOnWriteArrayList<>();

        loop().budget(Duration.ofSeconds(30)).mostRequests(12)
                .listening(events -> events.subscribe(event -> {
                    if (event instanceof RunEvent.TestCasePlanned sent) {
                        planned.add(Duration.between(began, sent.at()));
                    } else if (event instanceof RunEvent.InteractionCompleted came) {
                        completed.add(Duration.between(began, came.at()));
                    }
                }))
                .run();

        assertThat(planned).hasSize(12).containsExactlyElementsOf(
                engine.everySend.stream().map(Map.Entry::getValue).toList());
        assertThat(completed).hasSize(12).containsExactlyElementsOf(
                engine.everyAnswer.stream().map(Map.Entry::getValue).toList());
    }

    @Test
    @DisplayName("a request whose turn came before the time was up, and which waited for the reports "
            + "until after it, is not sent")
    void a_request_that_waited_past_the_deadline_is_not_sent() {
        // The reports fall behind with the first announcement and catch up only once the time is
        // up, so the loop, allowed one announcement waiting, is pausing for them - a request's
        // turn decided - when the deadline passes.
        AtomicReference<Duration> caughtUp = new AtomicReference<>();
        RunLoopScenario scenario = loop().budget(Duration.ofSeconds(1)).announcementsAllowed(1)
                .schedule(WITHOUT_A_FIRST_ROUND);
        RunLoop.Outcome outcome = scenario.listening(events -> events.subscribe(event -> {
            clock.holdListenerFor(scenario.deadline().plusMillis(200).minus(clock.passed()));
            caughtUp.compareAndSet(null, clock.passed());
        })).run();

        assertThat(outcome.sent())
                .describedAs("the premise: it sent, then paused for the reports until the time was "
                        + "up, rather than going on sending")
                .isBetween(1L, (long) WORK_AHEAD);
        assertThat(caughtUp.get()).isGreaterThan(scenario.deadline());
        assertThat(engine.lastSent.get())
                .describedAs("nothing went once the time was up: %s", outcome)
                .isLessThan(scenario.deadline());
        assertThat(scenario.returnedAt())
                .describedAs("and it waited for no answer it was not owed: %s", outcome)
                .isEqualTo(scenario.deadline());
    }

    @Test
    @DisplayName("how far ahead of the API the loop may work is a number it is told, so a run set "
            + "to one request at a time has one request at a time")
    void how_far_ahead_to_work_is_a_setting() {
        engine.takes(request -> Duration.ofMillis(2));

        loop().workAhead(1).run();

        assertThat(engine.mostAtOnce.get())
                .describedAs("at the usual setting this run has several in flight at once")
                .isEqualTo(1);
    }

    @Test
    @DisplayName("and how many announcements may wait for the reports is another, so a run told to "
            + "let fewer pile up lets fewer pile up")
    void how_many_announcements_may_wait_is_a_setting() {
        engine.takes(request -> Duration.ofMillis(1));

        Undelivered watched = new Undelivered();
        loop().announcementsAllowed(4).listening(events -> {
            events.subscribe(slowListener());
            watched.stream = events;
            events.subscribe(watched);
        }).run();

        assertThat(watched.highestSeen)
                .describedAs("held near the four it was given rather than near the thousand it "
                        + "would otherwise have been")
                .isGreaterThan(4)
                .isLessThan(4 + 2L * WORK_AHEAD);
    }

    @Test
    @DisplayName("a run against an address where nothing is listening gives up rather than spinning")
    void an_address_with_nothing_behind_it_stops_the_run_early() {
        engine.answers = false;

        RunLoopScenario scenario = loop().budget(Duration.ofSeconds(30));
        RunLoop.Outcome outcome = scenario.run();

        assertThat(scenario.returnedAt())
                .describedAs("it does not sit there for the whole half minute it was given")
                .isEqualTo(engine.lastEnded)
                .isLessThan(Duration.ofSeconds(10));
        assertThat(outcome.answered()).isZero();
        assertThat(outcome.nothingAnswered()).isTrue();
        assertThat(outcome.sent())
                .describedAs("but it does send enough to be sure, rather than giving up on one")
                .isGreaterThanOrEqualTo(WORK_AHEAD);
    }

    @Test
    @DisplayName("a request RESTest loses is counted apart with what went wrong, and the run goes on")
    void a_lost_request_is_counted_apart_and_the_run_goes_on() {
        engine.loses = testCase -> testCase.operation().value().equals("listPets");

        RunLoop.Outcome outcome = loop().run();

        assertThat(outcome.lost()).describedAs("%s", outcome).isPositive();
        assertThat(outcome.firstLoss()).get(org.assertj.core.api.InstanceOfAssertFactories.THROWABLE)
                .describedAs("the failure itself, not the wrapping it arrived in")
                .isInstanceOf(StackOverflowError.class)
                .hasMessage("lost on the way to listPets");
        assertThat(outcome.answered() + outcome.lost())
                .describedAs("every request was either answered or lost: %s", outcome)
                .isEqualTo(outcome.sent());
        assertThat(outcome.passes())
                .describedAs("one operation lost does not end the run for the others")
                .isGreaterThan(1);
        assertThat(outcome.nothingAnswered()).isFalse();
    }

    @Test
    @DisplayName("a request the engine hands nothing back for is lost too, with nothing to show")
    void a_request_handed_back_as_nothing_is_lost() {
        engine.loses = testCase -> testCase.operation().value().equals("listPets");
        engine.losesWithoutSaying = true;

        RunLoop.Outcome outcome = loop().run();

        assertThat(outcome.lost()).describedAs("%s", outcome).isPositive();
        assertThat(outcome.firstLoss()).isEmpty();
    }

    @Test
    @DisplayName("a run that loses every request stops as early as one whose address answers nothing")
    void losing_every_request_stops_the_run_early() {
        engine.loses = testCase -> true;

        RunLoopScenario scenario = loop().budget(Duration.ofSeconds(30));
        RunLoop.Outcome outcome = scenario.run();

        assertThat(scenario.returnedAt())
                .describedAs("it does not go on losing requests for the half minute it was given")
                .isEqualTo(engine.lastEnded)
                .isLessThan(Duration.ofSeconds(10));
        assertThat(outcome.answered()).isZero();
        assertThat(outcome.lost()).isEqualTo(outcome.sent());
        assertThat(outcome.sent())
                .describedAs("but it does lose enough to be sure, rather than stopping at the first")
                .isGreaterThanOrEqualTo(WORK_AHEAD);
    }

    @Test
    @DisplayName("a step of a series RESTest loses is heard as a step nothing came back to, so its series goes on")
    void a_lost_step_of_a_series_is_heard_and_its_series_goes_on() {
        // Reading around a pet: create it, read it, read the list, read it again. Reading the list
        // only adds an observation, so a series whose list read came back with nothing goes on to
        // the read after it - which it can only do if the lost step was heard. Unheard, the series
        // would wait for an answer that never comes, and its last read would never go out.
        engine.repliesWith(testCase -> "{\"id\": 7}");
        engine.loses = testCase -> testCase.sequence().isPresent()
                && testCase.operation().value().equals("listPets");

        RunLoop.Outcome outcome = loop().schedule(WITHOUT_A_FIRST_ROUND).generator(seriesOnly(model)).run();

        assertThat(outcome.lost()).describedAs("list reads were sent and lost: %s", outcome)
                .isPositive();
        assertThat(engine.series())
                .describedAs("a series whose list read was lost still sent the read after it")
                .anySatisfy(series -> {
                    int lostAt = series.stream()
                            .filter(step -> step.operation().value().equals("listPets"))
                            .mapToInt(step -> step.sequence().orElseThrow().step())
                            .min().orElse(Integer.MAX_VALUE);
                    assertThat(series).anySatisfy(step -> assertThat(
                            step.sequence().orElseThrow().step()).isGreaterThan(lostAt));
                });
    }

    @Test
    @DisplayName("a document nothing can be sent for stops after one pass instead of spinning")
    void a_document_that_yields_no_request_stops_after_one_pass() {
        // A base address carrying a query string is one no request can be built on, so every
        // operation fails to assemble - the shape of a run that could never send anything at all.
        RunLoopScenario scenario = loop().budget(Duration.ofSeconds(30))
                .address("https://api.example?key=abc").schedule(WITHOUT_A_FIRST_ROUND);
        RunLoop.Outcome outcome = scenario.run();

        assertThat(outcome.sent()).isZero();
        assertThat(outcome.notAssembled()).isEqualTo(model.operations().size());
        assertThat(outcome.passes()).isEqualTo(1);
        assertThat(outcome.nothingCouldBeBuilt())
                .describedAs("and the run can say which of the several ways of testing nothing "
                        + "this was")
                .isTrue();
        assertThat(scenario.returnedAt())
                .describedAs("nothing was sent, so there was no answer to wait for")
                .isEqualTo(engine.stoppedSendingAt.get());
    }

    @Test
    @DisplayName("and one that begins with a first round stops after that round and one more")
    void a_document_that_yields_no_request_stops_after_one_ordinary_pass_too() {
        RunLoop.Outcome outcome = loop().budget(Duration.ofSeconds(30))
                .address("https://api.example?key=abc").run();

        assertThat(outcome.sent()).isZero();
        assertThat(outcome.notAssembled())
                .describedAs("every operation tried once in the first round and once more after it")
                .isEqualTo(2L * model.operations().size());
        assertThat(outcome.passes())
                .describedAs("the first round is not one of the ordinary rounds a run counts")
                .isEqualTo(1);
        assertThat(outcome.nothingCouldBeBuilt()).isTrue();
    }

    private RunLoopScenario loop() {
        return RunLoopScenario.onAMovedClock(clock, model, engine);
    }

    private RunListener slowListener() {
        return event -> clock.holdListenerFor(Duration.ofMillis(2));
    }

    private static final class Undelivered implements RunListener {

        private volatile EventStream stream;
        private volatile long highestSeen;

        @Override
        public void on(RunEvent event) {
            EventStream watching = stream;
            if (watching != null) {
                highestSeen = Math.max(highestSeen, watching.undelivered());
            }
        }
    }
}
