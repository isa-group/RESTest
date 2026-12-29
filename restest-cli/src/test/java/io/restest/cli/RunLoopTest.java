package io.restest.cli;

import static io.restest.cli.RunLoopScenario.ANNOUNCEMENTS_ALLOWED;
import static io.restest.cli.RunLoopScenario.BUDGET;
import static io.restest.cli.RunLoopScenario.GRACE;
import static io.restest.cli.RunLoopScenario.PATIENT;
import static io.restest.cli.RunLoopScenario.SEED;
import static io.restest.cli.RunLoopScenario.WORK_AHEAD;
import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.event.EventStream;
import io.restest.core.event.RunEvent;
import io.restest.core.event.RunListener;
import io.restest.core.event.Waited;
import io.restest.core.exec.EngineStatistics;
import io.restest.core.exec.HttpEngine;
import io.restest.core.execution.Header;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.HttpResponseRecord;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.InteractionId;
import io.restest.core.execution.ParameterValue;
import io.restest.core.execution.Payload;
import io.restest.core.execution.StatusLine;
import io.restest.core.execution.TestCase;
import io.restest.core.execution.ValueOrigin;
import io.restest.core.gen.ValueRequest;
import io.restest.core.json.JsonValue;
import io.restest.core.model.ApiModel;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import io.restest.core.model.ParameterLocation;
import io.restest.core.settings.ScheduleSettings;
import io.restest.core.settings.SequenceSettings;
import io.restest.core.settings.Settings;
import io.restest.gen.Campaign;
import io.restest.gen.Campaigns;
import io.restest.gen.Dictionaries;
import io.restest.gen.Dictionary;
import io.restest.gen.RandomTestCaseGenerator;
import io.restest.gen.Scheduler;
import io.restest.gen.WhichOperations;
import io.restest.spec.SwaggerSpecificationParser;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

// A loop gone wrong can hang: in the tests in real time, or if it waits without the clock or goes
// round without reading it. On a thread of its own, a test fails even when the loop does not hear
// that it is interrupted.
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class RunLoopTest {

    // RunLoop.LOOK_AGAIN_AFTER: the longest the loop goes without looking for a stop.
    private static final Duration A_LOOK = Duration.ofMillis(50);

    // A wait whose last look is shorter than the others.
    private static final Duration NOT_ONLY_WHOLE_LOOKS = Duration.ofMillis(220);

    private static final ScheduleSettings WITH_A_FIRST_ROUND = ScheduleSettings.defaults();

    private static final ScheduleSettings WITHOUT_A_FIRST_ROUND = new ScheduleSettings(
            WITH_A_FIRST_ROUND.workAheadFactor(), ANNOUNCEMENTS_ALLOWED,
            WITH_A_FIRST_ROUND.stragglerGrace(), WITH_A_FIRST_ROUND.interruptGrace(), false,
            WITH_A_FIRST_ROUND.openingLapPatience(), false, 1_000,
            WITH_A_FIRST_ROUND.interruptWritingGrace(), WITH_A_FIRST_ROUND.interruptLookingGrace(),
            true, true, Duration.ofSeconds(1), Duration.ofSeconds(60));

    private ApiModel model = new SwaggerSpecificationParser().parse("pet-shelter.yaml");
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

        RunLoop.Outcome outcome = loop().schedule(WITHOUT_A_FIRST_ROUND).generator(seriesOnly()).run();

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

    @Test
    @DisplayName("a run begins by sending every operation once: the lists, then what creates, then "
            + "what reads one thing")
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
    @DisplayName("a stage of the first round is only sent once the stage before it has been answered")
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
    @DisplayName("an answer left over from one stage of the first round does not count for the next")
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
    @DisplayName("a stage of the first round is built only once what the stage before brought back "
            + "has been heard by the memory of what the API returned")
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
        java.util.concurrent.atomic.AtomicBoolean heldUpOnce =
                new java.util.concurrent.atomic.AtomicBoolean();

        loop().generator(generator).listening(events -> {
            events.subscribe(event -> {
                if (event instanceof RunEvent.InteractionCompleted completed
                        && completed.interaction().testCase().operation().value()
                                .equals("listPets")
                        && heldUpOnce.compareAndSet(false, true)) {
                    clock.holdListenerFor(Duration.ofMillis(300));
                }
            });
            generator.runListeners().forEach(events::subscribe);
            events.subscribe(event -> {
                if (event instanceof RunEvent.TestCasePlanned sent) {
                    planned.add(sent.testCase());
                }
            });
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
    @DisplayName("a stage of the first round waits as long as it may, although the hour of the "
            + "computer goes back meanwhile")
    void a_stage_of_the_first_round_does_not_follow_the_hour() {
        engine.takes(request -> engine.asked() <= 1 ? Duration.ofSeconds(30) : Duration.ofMillis(1));
        clock.after(Duration.ofMillis(100), () -> clock.moveTheHourBy(Duration.ofHours(-1)));

        loop().budget(Duration.ofSeconds(30)).mostRequests(model.operations().size())
                .schedule(withPatience(NOT_ONLY_WHOLE_LOOKS)).run();

        assertThat(engine.firstSent.get("addPet")).isEqualTo(NOT_ONLY_WHOLE_LOOKS);
    }

    @Test
    @DisplayName("a stage of the first round waits for the reports no longer than it may in all")
    void a_stage_of_the_first_round_waits_for_the_reports_no_longer_than_it_may() {
        loop().budget(Duration.ofSeconds(30)).mostRequests(model.operations().size())
                .schedule(withPatience(NOT_ONLY_WHOLE_LOOKS))
                .listening(events -> events.subscribe(heldOnceFor(Duration.ofSeconds(10))))
                .run();

        assertThat(engine.firstAnswered.get("listShelters"))
                .describedAs("the premise: the answers were in, and not heard")
                .isEqualTo(Duration.ofMillis(1));
        assertThat(engine.firstSent.get("addPet")).isEqualTo(NOT_ONLY_WHOLE_LOOKS);
    }

    @Test
    @DisplayName("a step of a series goes out only once the answer to the step before it is in, "
            + "and soon after it")
    void a_series_waits_for_each_answer() {
        engine.takes(request -> Duration.ofMillis(30));
        engine.repliesWith(testCase -> "{\"id\": 7}");

        // Reading around a pet: create it, read it, read the list, read it again - four steps,
        // each of which has to wait for the one before.
        loop().schedule(WITHOUT_A_FIRST_ROUND).generator(seriesOnly()).run();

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
    @DisplayName("a request the API never answers holds the first round up for one wait, no longer")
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

    @Test
    @DisplayName("a run stopped from outside makes no new requests, and says it was cut short")
    void a_stop_from_outside_ends_the_run_at_once() {
        Duration stopped = Duration.ofMillis(400);

        RunLoopScenario scenario = loop().budget(Duration.ofSeconds(30))
                .schedule(WITHOUT_A_FIRST_ROUND).stop(stoppedAfter(stopped));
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
    @DisplayName("a run stopped from outside waits its grace for the answers still owed, and no longer")
    void a_stop_waits_for_the_answers_owed_for_its_grace_only() {
        // After the first few, every request takes longer than the whole run: the slots fill with
        // them and stay full, which is what a run stopped with requests in flight looks like.
        engine.takes(request -> engine.asked() <= 20 ? Duration.ofMillis(1)
                : Duration.ofSeconds(30));
        Duration stopped = Duration.ofMillis(600);

        RunLoopScenario scenario = loop().budget(Duration.ofSeconds(30))
                .schedule(WITHOUT_A_FIRST_ROUND).stop(stoppedAfter(stopped));
        RunLoop.Outcome outcome = scenario.run();

        assertThat(outcome.cutShort()).isTrue();
        assertThat(scenario.returnedAt())
                .describedAs("it waited the grace a stopped run is given, not the %s a run at its "
                        + "deadline waits", PATIENT)
                .isEqualTo(stopped.plus(GRACE));
        assertThat(outcome.stillOwed())
                .describedAs("every slot was held by a request that never came back: %s", outcome)
                .isEqualTo(WORK_AHEAD);
        assertThat(outcome.answered() + outcome.stillOwed()).isEqualTo(outcome.sent());
    }

    @Test
    @DisplayName("a run stopped from outside while it waits for the reports sends nothing more, and "
            + "waits for no answer it is not owed")
    void a_stop_while_waiting_for_the_reports_sends_nothing_more() {
        StopFromOutside stop = new StopFromOutside(clock);
        AtomicLong behindAtTheStop = new AtomicLong();
        AtomicInteger askedAtTheStop = new AtomicInteger();
        AtomicReference<Duration> stopped = new AtomicReference<>();
        // A grace as long as the wait for late answers, for a slot never given back to show.
        RunLoopScenario scenario = loop().budget(Duration.ofSeconds(30))
                .schedule(WITHOUT_A_FIRST_ROUND).announcementsAllowed(1).interruptGrace(PATIENT)
                .stop(stop);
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
    @DisplayName("a run stopped from outside while the reports are behind does not wait for them "
            + "to catch up")
    void a_stop_does_not_wait_for_the_reports() {
        Duration stopped = Duration.ofMillis(400);

        RunLoopScenario scenario = loop().budget(Duration.ofSeconds(30)).announcementsAllowed(1)
                .schedule(WITHOUT_A_FIRST_ROUND).stop(stoppedAfter(stopped))
                .listening(events -> events.subscribe(heldOnceFor(Duration.ofSeconds(10))));
        RunLoop.Outcome outcome = scenario.run();

        assertThat(outcome.cutShort()).isTrue();
        assertThat(scenario.returnedAt()).describedAs("the reports were ten seconds behind: %s", outcome)
                .isBetween(stopped, stopped.plus(A_LOOK));
    }

    @Test
    @DisplayName("a run stopped from outside while a stage of its first round waits for the reports "
            + "does not wait for them either")
    void a_stop_ends_the_wait_for_what_a_stage_brought_back() {
        Duration stopped = Duration.ofMillis(400);

        RunLoopScenario scenario = loop().budget(Duration.ofSeconds(30))
                .schedule(withPatience(Duration.ofSeconds(10))).stop(stoppedAfter(stopped))
                .listening(events -> events.subscribe(heldOnceFor(Duration.ofSeconds(10))));
        RunLoop.Outcome outcome = scenario.run();

        assertThat(outcome.cutShort()).isTrue();
        assertThat(engine.asked()).describedAs("the premise: the first stage was still waiting")
                .isEqualTo(2);
        assertThat(scenario.returnedAt()).describedAs("%s", outcome)
                .isBetween(stopped, stopped.plus(A_LOOK));
    }

    @Test
    @DisplayName("a stop that comes while the run waits for its answers after the deadline shortens that wait")
    void a_stop_after_the_deadline_shortens_the_wait_for_stragglers() {
        engine.takes(request -> Duration.ofSeconds(30));
        Duration stopped = Duration.ofMillis(1200);

        RunLoopScenario scenario = loop().budget(Duration.ofMillis(500))
                .schedule(WITHOUT_A_FIRST_ROUND).stop(stoppedAfter(stopped));
        RunLoop.Outcome outcome = scenario.run();

        assertThat(scenario.returnedAt())
                .describedAs("the run would have waited %s past its deadline; it was stopped "
                        + "during that wait and waited its grace from then", PATIENT)
                .isEqualTo(stopped.plus(GRACE));
        assertThat(outcome.cutShort())
                .describedAs("what was cut short was the wait for evidence already paid for")
                .isTrue();
        assertThat(outcome.stillOwed()).isEqualTo(outcome.sent()).isPositive();
    }

    @Test
    @DisplayName("a run stopped during its first round ends that round, cut short, without waiting it out")
    void a_stop_during_the_first_round_cuts_it_short() {
        // Every answer is slower than the round is willing to wait, so the round sits in a wait.
        engine.takes(request -> Duration.ofSeconds(20));
        ScheduleSettings patient = withPatience(Duration.ofSeconds(10));
        List<RunEvent.PhaseFinished> ended = new CopyOnWriteArrayList<>();
        Duration stopped = Duration.ofMillis(400);

        RunLoopScenario scenario = loop().budget(Duration.ofSeconds(30)).schedule(patient)
                .stop(stoppedAfter(stopped)).listening(listening -> listening.subscribe(event -> {
                    if (event instanceof RunEvent.PhaseFinished finished) {
                        ended.add(finished);
                    }
                }));
        RunLoop.Outcome outcome = scenario.run();

        assertThat(scenario.returnedAt())
                .describedAs("the stage would have waited ten seconds for its answers, and the run "
                        + "waited only its grace for them")
                .isBetween(stopped.plus(GRACE), stopped.plus(GRACE).plus(A_LOOK));
        assertThat(outcome.cutShort()).isTrue();
        assertThat(ended).singleElement()
                .satisfies(round -> assertThat(round.cutShort()).isTrue());
    }

    @Test
    @DisplayName("an answer that arrives after the run stopped waiting for it is never announced")
    void an_answer_after_the_wait_is_not_announced() {
        // Slower than the grace and quicker than the test: the answers are still on their way when
        // the loop stops waiting, and arrive while everybody is still listening.
        engine.takes(request -> Duration.ofMillis(900));
        StopFromOutside stop = stoppedAfter(Duration.ofMillis(200));
        Counting heard = new Counting();

        RunLoop.Outcome outcome = loop().budget(Duration.ofSeconds(30))
                .schedule(WITHOUT_A_FIRST_ROUND).stop(stop)
                .listening(events -> events.subscribe(heard))
                .afterTheLoop(events -> {
                    clock.sleep(Duration.ofMillis(1500));
                    events.awaitDelivery(PATIENT);
                })
                .run();

        assertThat(outcome.stillOwed()).describedAs("%s", outcome).isPositive();
        assertThat(heard.completed.get())
                .describedAs("what the reports and the stored run hear is what the run counted as "
                        + "answered, and the rest counts as never answered: %s", outcome)
                .isEqualTo(outcome.answered());
    }

    @Test
    @DisplayName("a loop that fails stops listening too, so nothing is announced after the run says it is over")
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
                    events.awaitDelivery(PATIENT);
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
    @DisplayName("a wait for stragglers longer than the clock can count is waited like any other")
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

    @Test
    @DisplayName("a run whose every request of the opening lap is answered 401 stops sending once "
            + "the lap is over, long before its time is up")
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
    @DisplayName("one operation of the opening lap answered with anything but 401 keeps the run "
            + "going until its time is up")
    void one_operation_answered_otherwise_keeps_the_run_going() {
        engine.answersWith(testCase -> Optional.of(
                testCase.operation().value().equals("listShelters") ? 200 : 401));

        RunLoop.Outcome outcome = loop().run();

        assertThat(outcome.refusedLap()).describedAs("%s", outcome).isEmpty();
        assertThat(outcome.passes()).describedAs("it went round again and again").isGreaterThan(1);
    }

    @Test
    @DisplayName("an operation of the opening lap that answers only after the lap has stopped "
            + "waiting for it is still heard before the run decides, whatever the lap's patience")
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
    @DisplayName("a request of the opening lap that gets no reply at all keeps the run going")
    void a_lap_request_with_no_reply_keeps_the_run_going() {
        engine.answersWith(testCase -> testCase.operation().value().equals("listShelters")
                ? Optional.empty() : Optional.of(401));

        RunLoop.Outcome outcome = loop().run();

        assertThat(outcome.refusedLap()).describedAs("%s", outcome).isEmpty();
        assertThat(outcome.passes()).isGreaterThan(1);
    }

    @Test
    @DisplayName("a run is never stopped this way without an opening lap, before its lap is over, "
            + "or with the switch off")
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
    @DisplayName("an opening lap that nothing answered is a run nothing answered, not one the API "
            + "refused")
    void a_lap_nothing_answered_is_not_refused() {
        engine.answersWith(testCase -> Optional.empty());

        RunLoop.Outcome outcome = loop().run();

        assertThat(outcome.refusedLap()).describedAs("%s", outcome).isEmpty();
        assertThat(outcome.nothingAnswered()).isTrue();
    }

    @Test
    @DisplayName("a run whose time runs out while the last request of its opening lap is on its way "
            + "is not said to have been refused, even when that request comes back 401")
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
    @DisplayName("an opening lap whose slowest request comes back 401 after the lap went on still "
            + "stops the run, once that answer is in, and the run gives back the room it held")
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
    @DisplayName("when the 401 that completes a refused opening lap is the answer that makes room, "
            + "nothing is sent into that room")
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
    @DisplayName("a run whose last request brings the 401 that completes its refused opening lap "
            + "says it was refused, not only that it reached its size")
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
    @DisplayName("a run the API stopped, then stopped from outside while it waited for its last "
            + "answers, says both")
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
                .stop(stoppedAfter(Duration.ofMillis(1600))).run();

        assertThat(outcome.refusedLap()).describedAs("%s", outcome).isPresent();
        assertThat(outcome.cutShort()).describedAs("%s", outcome).isTrue();
        assertThat(outcome.stillOwed())
                .describedAs("the requests sent after the lap were still on their way")
                .isPositive();
    }

    @Test
    @DisplayName("an operation the API asks to be left alone is skipped while the others go on")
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
    @DisplayName("a second operation told to wait while another waits makes the whole API wait: "
            + "nothing at all is sent until it is over, and the engine is told to hold")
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
    @DisplayName("a wait of the whole API ends with the run's time, and is counted no further")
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
    @DisplayName("a stop from outside ends a wait of the whole API at once")
    void a_stop_ends_the_whole_apis_wait() {
        askForQuiet("3600", "listPets", "addPet", "getPet", "listShelters");
        Duration stopped = Duration.ofMillis(500);

        RunLoopScenario scenario = loop().budget(Duration.ofSeconds(30))
                .schedule(WITHOUT_A_FIRST_ROUND).stop(stoppedAfter(stopped));
        RunLoop.Outcome outcome = scenario.run();

        assertThat(outcome.cutShort()).isTrue();
        assertThat(scenario.returnedAt())
                .describedAs("thirty seconds of quiet asked for, and the stop heard at once")
                .isBetween(stopped, stopped.plus(A_LOOK));
        assertThat(outcome.waited().orElseThrow().wholeApi().times()).isEqualTo(1);
    }

    @Test
    @DisplayName("a round in which every operation waits is sat out until the soonest wait is over, "
            + "rather than gone round as fast as the loop can turn, and the run goes on")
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
    @DisplayName("a round with one operation waiting and the others impossible to build is gone "
            + "round again soon, long before that wait is over")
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
    @DisplayName("a round in which every operation waits is sat out whole, although an earlier one "
            + "had a request that could not be built")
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
    @DisplayName("a quiet the whole API asked for counts as idle time the API asked for")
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
    @DisplayName("a round sat out counts as idle time the API asked for")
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
    @DisplayName("after a quiet of the whole API, the request it held up is the next one sent")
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
    @DisplayName("a wait of the whole API during the opening lap delays its next stage, and the lap "
            + "is still judged")
    void a_whole_api_wait_delays_the_opening_lap() {
        askForQuiet("1", "listPets", "listShelters");

        RunLoop.Outcome outcome = loop().budget(Duration.ofSeconds(3)).run();

        assertThat(engine.firstSent.get("addPet"))
                .describedAs("the creations of the lap waited for the whole API's quiet")
                .isEqualTo(engine.firstAnswered.get("listShelters").plusSeconds(1));
        assertThat(outcome.refusedLap()).describedAs("a 429 is no refusal of a key").isEmpty();
    }

    @Test
    @DisplayName("an engine that breaks when asked to hold still gets every slot back, every "
            + "answer is announced, and the run goes on to its end")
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
    @DisplayName("switched off, nothing the API says makes anything wait")
    void switched_off_nothing_waits() {
        askForQuiet("3600", "getPet", "listShelters");

        RunLoop.Outcome outcome = loop().waitWhenToldTo(false).schedule(WITHOUT_A_FIRST_ROUND).run();

        assertThat(outcome.waited()).isEmpty();
        assertThat(engine.holds).isEmpty();
        assertThat(engine.askedFor("getPet")).describedAs("%s", outcome)
                .isGreaterThan(WORK_AHEAD * 2L);
    }

    @Test
    @DisplayName("with a rate kept to, a request is built only once its turn has come, so the loop "
            + "asks for no more than the rate allows and nothing waits inside the engine")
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
    @DisplayName("after the wait for the rate, the request it held up is the next one sent")
    void the_request_the_rate_held_up_goes_next() {
        engine.keepsTo(Duration.ofMillis(50));

        loop().budget(Duration.ofSeconds(30)).mostRequests(5).schedule(WITHOUT_A_FIRST_ROUND).run();

        assertThat(engine.everySend).extracting(Map.Entry::getKey)
                .containsExactly("listPets", "addPet", "getPet", "listShelters", "listPets");
    }

    @Test
    @DisplayName("a run whose rate lets nothing more out before the deadline ends with its time, "
            + "rather than waiting for the next request the rate allows")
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
    @DisplayName("a step of a series whose operation was told to wait is handed back unbuilt, and "
            + "the series goes on to its next step")
    void a_series_goes_on_past_a_step_left_alone() {
        engine.repliesWith(testCase -> "{\"id\": 7}");
        askForQuiet("3600", "listPets");

        // Create a pet, read it, read the list it belongs to, read it again. The list is told to
        // wait the first time it is asked for, and every series after that has to go on without it.
        loop().schedule(WITHOUT_A_FIRST_ROUND).generator(seriesOnly()).run();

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
    @DisplayName("a series goes on past a step that was built and could not be put on the wire")
    void a_series_goes_on_past_a_step_not_put_on_the_wire() {
        // Create a pet, read it, read the list it belongs to, read it again.
        RunLoop.Outcome outcome = loop().budget(Duration.ofSeconds(30))
                .schedule(WITHOUT_A_FIRST_ROUND).generator(seriesOnly())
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

    @Test
    @DisplayName("the same run of an API that always answers the same sends the same requests at "
            + "the same moments")
    void the_same_run_twice_sends_the_same_at_the_same_moments() {
        List<String> once = requestsAndMomentsOfARun();

        assertThat(once).hasSizeGreaterThan(WORK_AHEAD * 10);
        assertThat(requestsAndMomentsOfARun()).isEqualTo(once);
    }

    // With the memory of what the API returned listening, as in a run: a request is built from what
    // it has heard by then.
    private List<String> requestsAndMomentsOfARun() {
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

    @Test
    @DisplayName("in real time, with answers on many threads, every request is counted and "
            + "announced once, and no more are in flight than allowed")
    void answers_on_many_threads_are_each_counted_and_announced_once() {
        List<InteractionId> announced = new CopyOnWriteArrayList<>();
        try (InRealTime real = new InRealTime(WaitingClock.system())) {
            real.api.takes(request -> Duration.ofMillis(1 + real.api.asked() % 20));

            RunLoop.Outcome outcome = real.run(Duration.ofSeconds(1), WORK_AHEAD,
                    WITH_A_FIRST_ROUND, GRACE, event -> {
                        if (event instanceof RunEvent.InteractionCompleted completed) {
                            announced.add(completed.interaction().id());
                        }
                    });

            assertThat(real.api.mostAtOnce.get()).isBetween(2, WORK_AHEAD);
            assertThat(outcome.sent()).describedAs("%s", outcome).isEqualTo(real.api.asked());
            assertThat(outcome.answered()).describedAs("%s", outcome).isEqualTo(outcome.sent());
            assertThat(outcome.stillOwed()).isZero();
            assertThat(announced).doesNotHaveDuplicates().hasSize(real.api.asked());
        }
    }

    @Test
    @DisplayName("in real time, a run stopped while answers arrive counts as answered what it "
            + "announced, and as owed the rest")
    void a_stop_while_answers_arrive_loses_none() {
        long owed = 0;
        for (int i = 0; i < 20; i++) {
            try (InRealTime real = new InRealTime(WaitingClock.system())) {
                real.api.takes(request -> Duration.ofMillis(5 + real.api.asked() % 21));
                real.after(Duration.ofMillis(50), real.stop::ask);
                Counting heard = new Counting();

                // A grace shorter than any answer takes: some arrive as the loop stops listening.
                RunLoop.Outcome outcome = real.run(Duration.ofSeconds(30), WORK_AHEAD,
                        WITHOUT_A_FIRST_ROUND, Duration.ofMillis(3), heard);

                assertThat(outcome.cutShort()).isTrue();
                assertThat(outcome.sent()).describedAs("%s", outcome).isEqualTo(real.api.asked());
                assertThat(outcome.answered() + outcome.stillOwed()).describedAs("%s", outcome)
                        .isEqualTo(outcome.sent());
                assertThat(heard.completed.get()).describedAs("%s", outcome)
                        .isEqualTo((int) outcome.answered());
                owed += outcome.stillOwed();
            }
        }
        assertThat(owed).describedAs("the premise: answers were on their way").isPositive();
    }

    @Test
    @DisplayName("in real time, what an answer asks to wait is known before its request makes room "
            + "for another")
    void a_wait_is_known_before_its_answer_makes_room() {
        for (ScheduleSettings schedule : List.of(WITH_A_FIRST_ROUND, WITHOUT_A_FIRST_ROUND)) {
            // Long enough for the loop to send another request, were there room for it already.
            Duration slow = Duration.ofMillis(50);
            try (InRealTime real = new InRealTime(slowForOtherThreads(slow, () -> { }))) {
                real.api.answersWith(testCase -> Optional.of(429));
                real.api.answersWithHeaders(testCase -> List.of(Header.of("Retry-After", "3600")));
                real.api.whenHeld = () -> real.after(slow.multipliedBy(2), real.stop::ask);

                RunLoop.Outcome outcome = real.run(Duration.ofSeconds(30), 1, schedule, GRACE,
                        event -> { });

                assertThat(outcome.waited().orElseThrow().wholeApi().times())
                        .describedAs("the premise: the second refusal made the whole API wait: %s",
                                outcome)
                        .isEqualTo(1);
                assertThat(outcome.sent()).describedAs("%s", outcome).isEqualTo(2);
            }
        }
    }

    @Test
    @DisplayName("in real time, an answer that is being announced when the run stops listening is "
            + "announced before the run goes on")
    void an_answer_half_announced_is_waited_for() {
        AtomicReference<InRealTime> running = new AtomicReference<>();
        // The moment of an answer is read once it is counted and before it is announced. The stop
        // is asked just before the first is read, so that answer is half announced for 200 ms more.
        WaitingClock slow = slowForOtherThreads(Duration.ofMillis(200),
                () -> running.get().stop.ask());
        try (InRealTime real = new InRealTime(slow)) {
            running.set(real);
            Counting heard = new Counting();

            RunLoop.Outcome outcome = real.run(Duration.ofSeconds(30), WORK_AHEAD,
                    WITHOUT_A_FIRST_ROUND, Duration.ZERO, heard);

            assertThat(outcome.answered()).describedAs("%s", outcome).isPositive()
                    .isEqualTo(heard.completed.get());
        }
    }

    private void askForQuiet(String retryAfter, String... operations) {
        List<String> quiet = List.of(operations);
        engine.answersWith(testCase -> Optional.of(
                quiet.contains(testCase.operation().value()) ? 429 : 200));
        engine.answersWithHeaders(testCase -> quiet.contains(testCase.operation().value())
                ? List.of(Header.of("Retry-After", retryAfter)) : List.of());
    }

    private static ScheduleSettings withPatience(Duration patience) {
        return new ScheduleSettings(WITH_A_FIRST_ROUND.workAheadFactor(), ANNOUNCEMENTS_ALLOWED,
                WITH_A_FIRST_ROUND.stragglerGrace(), WITH_A_FIRST_ROUND.interruptGrace(), true,
                patience, false, 1_000, WITH_A_FIRST_ROUND.interruptWritingGrace(),
                WITH_A_FIRST_ROUND.interruptLookingGrace(), true, true,
                Duration.ofSeconds(1), Duration.ofSeconds(60));
    }

    private RunLoopScenario loop() {
        return RunLoopScenario.onAMovedClock(clock, model, engine);
    }

    // Reading around a pet: create it, read it, read the list it belongs to, read it again.
    private RandomTestCaseGenerator seriesOnly() {
        Campaign onlySeries = new Campaign(List.of(new Campaign.PlannedStrategy("sequences", 100,
                List.of(new Campaign.Entry.Single(new Campaign.Source.Builtin(
                        Campaign.Builtin.RANDOM))), false, true)), WhichOperations.everything());
        return new RandomTestCaseGenerator(model, SEED, List.of(), onlySeries,
                Settings.defaults().withSequences(
                        new SequenceSettings(false, false, false, false, true, false)));
    }

    private static Interaction answered(TestCase testCase, HttpRequestRecord request, int status,
            List<Header> headers, String body, Instant sentAt) {
        return Interaction.answered(testCase, request,
                new HttpResponseRecord(StatusLine.of(status), headers, Optional.of(Payload.of(
                        body.getBytes(StandardCharsets.UTF_8), "application/json"))),
                sentAt, Duration.ofMillis(1));
    }

    private StopFromOutside stoppedAfter(Duration after) {
        StopFromOutside stop = new StopFromOutside(clock);
        clock.after(after, stop::ask);
        return stop;
    }

    // The computer's clock, whose hour takes this long to read on any thread but the caller's. The
    // task given runs just before the first such reading.
    private static WaitingClock slowForOtherThreads(Duration length, Runnable beforeTheFirst) {
        Thread loop = Thread.currentThread();
        AtomicBoolean first = new AtomicBoolean(true);
        return new ComputerClock() {

            @Override
            public Instant instant() {
                if (Thread.currentThread() != loop) {
                    if (first.compareAndSet(true, false)) {
                        beforeTheFirst.run();
                    }
                    try {
                        Thread.sleep(length);
                    } catch (InterruptedException stopped) {
                        Thread.currentThread().interrupt();
                    }
                }
                return super.instant();
            }
        };
    }

    private RunListener slowListener() {
        return event -> clock.holdListenerFor(Duration.ofMillis(2));
    }

    private RunListener heldOnceFor(Duration length) {
        AtomicBoolean once = new AtomicBoolean();
        return event -> {
            if (once.compareAndSet(false, true)) {
                clock.holdListenerFor(length);
            }
        };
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

    private static final class Counting implements RunListener {

        private final AtomicInteger planned = new AtomicInteger();
        private final AtomicInteger completed = new AtomicInteger();

        @Override
        public void on(RunEvent event) {
            if (event instanceof RunEvent.TestCasePlanned) {
                planned.incrementAndGet();
            } else if (event instanceof RunEvent.InteractionCompleted) {
                completed.incrementAndGet();
            }
        }
    }

    // A run in real time, of an API that answers on sixteen threads. Its events stay open until
    // every answer has come, for one announced too late to show.
    private final class InRealTime implements AutoCloseable {

        private final WaitingClock realClock;
        private final StopFromOutside stop;
        private final ApiEngine api;
        private final ScheduledExecutorService threads = Executors.newScheduledThreadPool(16);
        private final AtomicInteger pending = new AtomicInteger();

        private InRealTime(WaitingClock realClock) {
            this.realClock = realClock;
            this.stop = new StopFromOutside(realClock);
            this.api = new ApiEngine(realClock, this::after);
        }

        private void after(Duration length, Runnable what) {
            pending.incrementAndGet();
            threads.schedule(() -> {
                try {
                    what.run();
                } finally {
                    pending.decrementAndGet();
                }
            }, length.toNanos(), TimeUnit.NANOSECONDS);
        }

        private RunLoop.Outcome run(Duration budget, int workAhead, ScheduleSettings schedule,
                Duration grace, RunListener listener) {
            return RunLoopScenario.inRealTime(realClock, model, api).budget(budget)
                    .workAhead(workAhead).schedule(schedule).interruptGrace(grace).stop(stop)
                    .listening(events -> events.subscribe(listener))
                    .afterTheLoop(events -> {
                        long announced = events.published();
                        while (pending.get() > 0) {
                            Thread.sleep(1);
                        }
                        assertThat(events.published())
                                .describedAs("nothing is announced once the loop has returned")
                                .isEqualTo(announced);
                    })
                    .run();
        }

        @Override
        public void close() {
            threads.shutdownNow();
        }
    }

    // An API whose speed a test decides, request by request. It answers later, never inside the
    // call that asks, so that requests overlap as they do in a run.
    private static final class ApiEngine implements HttpEngine {

        private final WaitingClock clock;
        private final BiConsumer<Duration, Runnable> later;
        private final long builtAt;
        private final AtomicInteger inFlight = new AtomicInteger();
        private final AtomicInteger mostAtOnce = new AtomicInteger();
        private final AtomicInteger sent = new AtomicInteger();

        // Every moment here is counted from when the engine was built: the start of the clock, on
        // the moved one.
        private final Map<String, Duration> firstSent = new ConcurrentHashMap<>();
        private final Map<String, Duration> firstAnswered = new ConcurrentHashMap<>();

        // Of the steps of a series: when each was sent and answered, and the exchange it became.
        private final Map<TestCase, Duration> stepsSentAt = new ConcurrentHashMap<>();
        private final Map<TestCase, Duration> answeredAt = new ConcurrentHashMap<>();
        private final Map<TestCase, InteractionId> exchangeOf = new ConcurrentHashMap<>();

        // Each with its operation, in order.
        private final java.util.Queue<Map.Entry<String, Duration>> everySend =
                new java.util.concurrent.ConcurrentLinkedQueue<>();
        private final java.util.Queue<Map.Entry<String, Duration>> everyAnswer =
                new java.util.concurrent.ConcurrentLinkedQueue<>();

        private final AtomicReference<Duration> lastSent = new AtomicReference<>(Duration.ZERO);

        // When the latest request ended, whatever came back.
        private volatile Duration lastEnded = Duration.ZERO;

        private final List<Duration> holds = new java.util.concurrent.CopyOnWriteArrayList<>();

        // How long after the latest hold the first request after it was sent.
        private final AtomicReference<Duration> firstQuiet = new AtomicReference<>();
        private volatile Duration latestHold;

        private final AtomicInteger dropped = new AtomicInteger();

        // The loop has what is held dropped as soon as it stops sending.
        private final AtomicReference<Duration> stoppedSendingAt = new AtomicReference<>();

        private volatile Runnable whenHeld = () -> { };

        private volatile Function<TestCase, List<Header>> headers = testCase -> List.of();

        private volatile Function<HttpRequestRecord, Duration> howLong =
                request -> Duration.ofMillis(1);
        private volatile Function<TestCase, String> replyBody = testCase -> "[]";
        private volatile boolean answers = true;

        private volatile Function<TestCase, Optional<Integer>> status =
                testCase -> Optional.of(200);

        private volatile java.util.function.Predicate<TestCase> loses = testCase -> false;

        private volatile boolean losesWithoutSaying = false;

        private volatile int refusesFrom = Integer.MAX_VALUE;

        private volatile Duration between = Duration.ZERO;

        private volatile boolean idleGrows = false;

        // Each answer goes through "later", which runs it that long afterwards.
        private ApiEngine(WaitingClock clock, BiConsumer<Duration, Runnable> later) {
            this.clock = clock;
            this.later = later;
            this.builtAt = clock.nanoTime();
        }

        private Duration now() {
            return Duration.ofNanos(clock.nanoTime() - builtAt);
        }

        void keepsTo(Duration gap) {
            this.between = gap;
        }

        Duration shortestGap() {
            List<Duration> at = everySend.stream().map(Map.Entry::getValue).sorted().toList();
            return IntStream.range(1, at.size()).mapToObj(i -> at.get(i).minus(at.get(i - 1)))
                    .min(Comparator.naturalOrder()).orElseThrow();
        }

        void takes(Function<HttpRequestRecord, Duration> perRequest) {
            this.howLong = perRequest;
        }

        void repliesWith(Function<TestCase, String> perTestCase) {
            this.replyBody = perTestCase;
        }

        void answersWith(Function<TestCase, Optional<Integer>> perTestCase) {
            this.status = perTestCase;
        }

        int asked() {
            return sent.get();
        }

        void answersWithHeaders(Function<TestCase, List<Header>> perTestCase) {
            this.headers = perTestCase;
        }

        // Not at that moment: the last answer of a run comes just as the next one begins.
        Duration firstAnsweredAfter(String operation, Duration moment) {
            return everyAnswer.stream()
                    .filter(answer -> answer.getKey().equals(operation))
                    .map(Map.Entry::getValue)
                    .filter(at -> at.compareTo(moment) > 0)
                    .findFirst()
                    .orElseThrow();
        }

        long askedFor(String operation) {
            return everySend.stream().filter(send -> send.getKey().equals(operation)).count();
        }

        // The steps sent, each series by its creation's exchange, which every later step names
        // first.
        Collection<List<TestCase>> series() {
            Map<InteractionId, List<TestCase>> bySeries = new HashMap<>();
            stepsSentAt.keySet().forEach(step -> bySeries.computeIfAbsent(
                    step.sequence().orElseThrow().step() == 1
                            ? exchangeOf.get(step)
                            : step.sequence().orElseThrow().follows().get(0),
                    ignored -> new ArrayList<>()).add(step));
            return bySeries.values();
        }

        @Override
        public CompletableFuture<Interaction> sendAsync(TestCase testCase,
                HttpRequestRecord request) {
            if (sent.get() + 1 >= refusesFrom) {
                throw new IllegalStateException("this engine is closed and cannot send anything else");
            }
            mostAtOnce.accumulateAndGet(inFlight.incrementAndGet(), Math::max);
            sent.incrementAndGet();
            String operation = testCase.operation().value();
            Instant sentAt = clock.instant();
            Duration asked = now();
            lastSent.set(asked);
            everySend.add(Map.entry(operation, asked));
            firstSent.putIfAbsent(operation, asked);
            Duration heldAt = latestHold;
            if (heldAt != null) {
                firstQuiet.compareAndSet(null, asked.minus(heldAt));
            }
            if (testCase.sequence().isPresent()) {
                stepsSentAt.put(testCase, asked);
            }
            CompletableFuture<Interaction> answer = new CompletableFuture<>();
            later.accept(howLong.apply(request), () -> {
                inFlight.decrementAndGet();
                Duration ended = now();
                lastEnded = ended;
                if (loses.test(testCase)) {
                    // As a real engine's request fails when the part of the tool sending it breaks:
                    // wrapped the way the asynchronous machinery wraps what a request's thread threw.
                    if (losesWithoutSaying) {
                        answer.complete(null);
                    } else {
                        answer.completeExceptionally(new java.util.concurrent.CompletionException(
                                new StackOverflowError("lost on the way to " + operation)));
                    }
                    return;
                }
                firstAnswered.putIfAbsent(operation, ended);
                everyAnswer.add(Map.entry(operation, ended));
                Interaction replied = reply(testCase, request, sentAt);
                if (testCase.sequence().isPresent()) {
                    answeredAt.put(testCase, ended);
                    exchangeOf.put(testCase, replied.id());
                }
                answer.complete(replied);
            });
            return answer;
        }

        private Interaction reply(TestCase testCase, HttpRequestRecord request, Instant sentAt) {
            Optional<Integer> code = status.apply(testCase);
            if (!answers || code.isEmpty()) {
                return Interaction.transportFailure(testCase, request,
                        "nothing was listening", sentAt, Duration.ZERO);
            }
            List<Header> carried = new ArrayList<>();
            carried.add(Header.of("Content-Type", "application/json"));
            carried.addAll(headers.apply(testCase));
            return Interaction.answered(testCase, request,
                    new HttpResponseRecord(StatusLine.of(code.get()), carried,
                            Optional.of(Payload.of(replyBody.apply(testCase)
                                    .getBytes(StandardCharsets.UTF_8), "application/json"))),
                    sentAt, Duration.ofMillis(1));
        }

        @Override
        public void holdFor(Duration howLong) {
            holds.add(howLong);
            latestHold = now();
            whenHeld.run();
        }

        @Override
        public void dropWhatIsHeld() {
            dropped.incrementAndGet();
            stoppedSendingAt.set(now());
        }

        @Override
        public Duration untilItsTurn() {
            if (between.isZero() || everySend.isEmpty()) {
                return Duration.ZERO;
            }
            Duration left = lastSent.get().plus(between).minus(now());
            return left.isNegative() ? Duration.ZERO : left;
        }

        @Override
        public EngineStatistics statistics() {
            if (idleGrows) {
                Duration since = now();
                return new EngineStatistics(sent.get(), since, since,
                        Duration.ofMillis(sent.get()), mostAtOnce.get(), WORK_AHEAD);
            }
            return new EngineStatistics(sent.get(), Duration.ofSeconds(1), Duration.ZERO,
                    Duration.ofMillis(sent.get()), mostAtOnce.get(), WORK_AHEAD);
        }

        @Override
        public void close() {
        }
    }

    // Answers every request 401 before the call that sends it returns, except the first list of
    // shelters, whose 401 comes inside the call that sends the last request.
    private static final class RefusingInsideTheCall implements HttpEngine {

        private final int last;
        private final WaitingClock clock;
        private final CompletableFuture<Interaction> shelters = new CompletableFuture<>();
        private Interaction toTheShelters;
        private int sent;

        private RefusingInsideTheCall(int last, WaitingClock clock) {
            this.last = last;
            this.clock = clock;
        }

        @Override
        public CompletableFuture<Interaction> sendAsync(TestCase testCase,
                HttpRequestRecord request) {
            sent++;
            Interaction refusal = answered(testCase, request, 401, List.of(), "[]",
                    clock.instant());
            if (toTheShelters == null && testCase.operation().value().equals("listShelters")) {
                toTheShelters = refusal;
                return shelters;
            }
            if (sent == last) {
                shelters.complete(toTheShelters);
            }
            return CompletableFuture.completedFuture(refusal);
        }

        @Override
        public EngineStatistics statistics() {
            return new EngineStatistics(sent, Duration.ofSeconds(1), Duration.ZERO, Duration.ZERO,
                    1, WORK_AHEAD);
        }

        @Override
        public void holdFor(Duration howLong) {
        }

        @Override
        public void dropWhatIsHeld() {
        }

        @Override
        public void close() {
        }
    }
}
