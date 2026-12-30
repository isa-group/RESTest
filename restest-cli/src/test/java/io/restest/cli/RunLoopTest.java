package io.restest.cli;

import static io.restest.cli.RunLoopScenario.ANNOUNCEMENTS_ALLOWED;
import static io.restest.cli.RunLoopScenario.BUDGET;
import static io.restest.cli.RunLoopScenario.LONGEST_WAIT_FOR_EVERY_EVENT;
import static io.restest.cli.RunLoopScenario.SEED;
import static io.restest.cli.RunLoopScenario.WITHOUT_AN_OPENING_LAP;
import static io.restest.cli.RunLoopScenario.WORK_AHEAD;
import static io.restest.cli.RunLoopScenario.sequencesOnly;
import static org.assertj.core.api.Assertions.assertThat;

import io.restest.cli.RunLoopScenario.Counting;
import io.restest.core.event.EventStream;
import io.restest.core.event.RunEvent;
import io.restest.core.event.RunListener;
import io.restest.core.execution.TestCase;
import io.restest.core.model.ApiModel;
import io.restest.gen.RandomTestCaseGenerator;
import io.restest.spec.SwaggerSpecificationParser;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

// On a thread of its own, a test fails even when a loop gone wrong never hears it is stopped.
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class RunLoopTest {

    private final ApiModel model = new SwaggerSpecificationParser().parse("pet-shelter.yaml");
    private final MovedClock clock = new MovedClock();
    private final ApiEngine engine = new ApiEngine(clock, clock::after);

    @Test
    void the_operations_are_sent_over_and_over_and_every_answer_arrives() {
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
    void a_run_of_a_known_size_stops_after_that_many_requests_and_their_answers() {
        engine.takes(request -> Duration.ofMillis(1));

        RunLoopScenario scenario = loop().budget(Duration.ofSeconds(30)).mostRequests(12);
        RunLoop.Outcome outcome = scenario.run();

        assertThat(outcome.sent())
                .describedAs("the opening lap's requests count towards the size: %s", outcome)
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
    void a_slow_operation_does_not_hold_up_the_run() {
        // The first request outlasts the budget and holds its slot for the whole run.
        engine.takes(request -> engine.asked() <= 1 ? Duration.ofSeconds(30) : Duration.ofMillis(1));

        // Without the opening lap, whose stages wait for their answers on purpose.
        RunLoop.Outcome outcome = loop().schedule(WITHOUT_AN_OPENING_LAP).run();

        assertThat(outcome.sent())
                .describedAs("one stuck request costs one slot, not the run: %s", outcome)
                .isGreaterThan(WORK_AHEAD * 10L);
        assertThat(outcome.stillOwed())
                .describedAs("and the one that never came back is reported rather than waited out")
                .isEqualTo(1);
    }

    @ParameterizedTest
    @MethodSource("workAheadAndDelay")
    void the_engine_has_as_many_requests_at_once_as_the_work_ahead(int workAhead, Duration each) {
        engine.takes(request -> each);

        loop().workAhead(workAhead).run();

        assertThat(engine.mostAtOnce.get())
                .describedAs("with every request taking %s, the bound is what stops the loop "
                        + "running away", each)
                .isEqualTo(workAhead);
    }

    static Stream<Arguments> workAheadAndDelay() {
        return Stream.of(Arguments.of(WORK_AHEAD, Duration.ofMillis(5)),
                Arguments.of(1, Duration.ofMillis(2)));
    }

    @Test
    void the_loop_slows_down_when_the_reports_cannot_keep_up() {
        engine.takes(request -> Duration.ofMillis(1));

        // Unchecked, the loop would leave this listener tens of thousands of events behind.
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
    void every_request_sent_is_announced_and_nothing_else() {
        Counting heard = new Counting();

        RunLoop.Outcome outcome = loop().listening(events -> events.subscribe(heard)).run();

        assertThat(heard.completed.get()).isEqualTo((int) outcome.sent());
        assertThat(heard.planned.get()).isEqualTo((int) outcome.sent());
    }

    @Test
    void each_request_and_answer_is_announced_with_its_moment() {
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
    void a_request_that_waited_for_the_reports_past_the_deadline_is_not_sent() {
        // The reports fall behind with the first announcement and catch up only after the deadline,
        // so the loop, allowed one announcement waiting, pauses for them as the deadline passes.
        AtomicReference<Duration> caughtUp = new AtomicReference<>();
        RunLoopScenario scenario = loop().budget(Duration.ofSeconds(1)).announcementsAllowed(1)
                .schedule(WITHOUT_AN_OPENING_LAP);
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
    void a_run_allowed_fewer_announcements_waiting_has_fewer_waiting() {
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
    void a_request_handed_back_as_nothing_is_lost_with_no_failure() {
        engine.loses = testCase -> testCase.operation().value().equals("listPets");
        engine.losesWithoutSaying = true;

        RunLoop.Outcome outcome = loop().run();

        assertThat(outcome.lost()).describedAs("%s", outcome).isPositive();
        assertThat(outcome.firstLoss()).isEmpty();
    }

    @Test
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
    void a_lost_step_of_a_sequence_is_heard_and_its_sequence_goes_on() {
        // A series whose list read was lost goes on to its last read only once the loss is heard.
        engine.repliesWith(testCase -> "{\"id\": 7}");
        engine.loses = testCase -> testCase.sequence().isPresent()
                && testCase.operation().value().equals("listPets");

        RunLoop.Outcome outcome = loop().schedule(WITHOUT_AN_OPENING_LAP).generator(sequencesOnly(model)).run();

        assertThat(outcome.lost()).describedAs("list reads were sent and lost: %s", outcome)
                .isPositive();
        assertThat(engine.sequences())
                .describedAs("a series whose list read was lost still sent the read after it")
                .anySatisfy(sequence -> {
                    int lostAt = sequence.stream()
                            .filter(step -> step.operation().value().equals("listPets"))
                            .mapToInt(step -> step.sequence().orElseThrow().step())
                            .min().orElse(Integer.MAX_VALUE);
                    assertThat(sequence).anySatisfy(step -> assertThat(
                            step.sequence().orElseThrow().step()).isGreaterThan(lostAt));
                });
    }

    @Test
    void a_document_that_yields_no_request_stops_after_one_pass() {
        // No request can be built on a base address that carries a query.
        RunLoopScenario scenario = loop().budget(Duration.ofSeconds(30))
                .address("https://api.example?key=abc").schedule(WITHOUT_AN_OPENING_LAP);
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
    void a_document_that_yields_no_request_stops_after_the_opening_lap_and_one_pass() {
        RunLoop.Outcome outcome = loop().budget(Duration.ofSeconds(30))
                .address("https://api.example?key=abc").run();

        assertThat(outcome.sent()).isZero();
        assertThat(outcome.notAssembled())
                .describedAs("every operation tried once in the opening lap and once more after it")
                .isEqualTo(2L * model.operations().size());
        assertThat(outcome.passes())
                .describedAs("the opening lap is not one of the ordinary rounds a run counts")
                .isEqualTo(1);
        assertThat(outcome.nothingCouldBeBuilt()).isTrue();
    }

    @Test
    void the_same_run_twice_sends_the_same_at_the_same_moments() {
        List<String> once = requestsAndMoments();

        assertThat(once).hasSizeGreaterThan(WORK_AHEAD * 10);
        assertThat(requestsAndMoments()).isEqualTo(once);
    }

    @Test
    void a_loop_that_fails_announces_nothing_afterwards() {
        // Four requests on their way, then an engine that will take no more: the loop fails while
        // their answers are still coming.
        engine.takes(request -> Duration.ofMillis(600));
        engine.refusesFrom = 5;
        Counting heard = new Counting();

        RunLoopScenario scenario = loop().budget(Duration.ofSeconds(30))
                .schedule(WITHOUT_AN_OPENING_LAP)
                .listening(events -> events.subscribe(heard))
                .afterTheLoop(events -> {
                    clock.sleep(Duration.ofMillis(1200));
                    events.awaitDelivery(LONGEST_WAIT_FOR_EVERY_EVENT);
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
    void a_wait_for_stragglers_too_long_to_count_is_still_a_wait() {
        RunLoop.Outcome outcome = loop().budget(Duration.ofMillis(300))
                .schedule(WITHOUT_AN_OPENING_LAP)
                .stragglerTimeout(Duration.ofMillis(Long.MAX_VALUE))
                .interruptGrace(Duration.ofMillis(Long.MAX_VALUE))
                .run();

        assertThat(outcome.sent()).isPositive();
        assertThat(outcome.stillOwed())
                .describedAs("every answer came back, so the endless wait ended when they had")
                .isZero();
    }

    @Test
    void a_sequence_waits_for_each_answer() {
        engine.takes(request -> Duration.ofMillis(30));
        engine.repliesWith(testCase -> "{\"id\": 7}");

        loop().schedule(WITHOUT_AN_OPENING_LAP).generator(sequencesOnly(model)).run();

        Collection<List<TestCase>> bySequence = engine.sequences();
        assertThat(bySequence)
                .describedAs("series went further than their creation")
                .anySatisfy(sequence -> assertThat(sequence).hasSizeGreaterThan(2));
        for (List<TestCase> sequence : bySequence) {
            sequence.sort(Comparator.comparingInt(step -> step.sequence().orElseThrow().step()));
            for (int at = 1; at < sequence.size(); at++) {
                TestCase before = sequence.get(at - 1);
                TestCase after = sequence.get(at);
                assertThat(engine.stepsAnsweredAt.get(before))
                        .describedAs("step %d was answered before step %d went out",
                                before.sequence().orElseThrow().step(),
                                after.sequence().orElseThrow().step())
                        .isNotNull()
                        .isLessThanOrEqualTo(engine.stepsSentAt.get(after));
            }
            TestCase creation = sequence.get(0);
            Duration created = engine.stepsAnsweredAt.get(creation);
            if (created != null && created.compareTo(BUDGET.minusMillis(300)) < 0) {
                assertThat(sequence)
                        .describedAs("a creation answered well before the deadline was followed "
                                + "by the next step of its series")
                        .hasSizeGreaterThan(1);
            }
        }
    }

    private RunLoopScenario loop() {
        return RunLoopScenario.onAMovedClock(clock, model, engine);
    }

    // With the memory of what the API returned listening, as in a run: a request is built from what
    // it has heard by then.
    private List<String> requestsAndMoments() {
        MovedClock itsOwn = new MovedClock();
        ApiEngine api = new ApiEngine(itsOwn, itsOwn::after);
        List<String> requests = new ArrayList<>();
        api.takes(request -> {
            requests.add(itsOwn.passed() + " " + request.method() + " " + request.url()
                    + request.body().map(body -> " " + new String(body.content(),
                            StandardCharsets.UTF_8)).orElse(""));
            return Duration.ofMillis(1 + api.asked() % 20);
        });
        api.repliesWith(testCase -> testCase.operation().value().equals("listPets")
                ? "[{\"id\": 7, \"name\": \"Rex\"}]" : "{\"id\": 7, \"name\": \"Rex\"}");
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(model, SEED);
        RunLoopScenario.onAMovedClock(itsOwn, model, api).generator(generator)
                .listening(events -> generator.runListeners().forEach(events::subscribe))
                .run();
        return requests;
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
