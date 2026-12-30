package io.restest.cli;

import static io.restest.cli.RunLoopScenario.INTERRUPT_GRACE;
import static io.restest.cli.RunLoopScenario.SEED;
import static io.restest.cli.RunLoopScenario.WITHOUT_AN_OPENING_LAP;
import static io.restest.cli.RunLoopScenario.WITH_AN_OPENING_LAP;
import static io.restest.cli.RunLoopScenario.WORK_AHEAD;
import static org.assertj.core.api.Assertions.assertThat;

import io.restest.cli.RunLoopScenario.Counting;
import io.restest.core.event.RunEvent;
import io.restest.core.event.RunListener;
import io.restest.core.execution.Header;
import io.restest.core.execution.InteractionId;
import io.restest.core.model.ApiModel;
import io.restest.core.settings.ScheduleSettings;
import io.restest.gen.RandomTestCaseGenerator;
import io.restest.spec.SwaggerSpecificationParser;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

// On a thread of its own, a test fails even when a loop gone wrong never hears it is stopped.
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class RealTimeLoopTest {

    private final ApiModel model = new SwaggerSpecificationParser().parse("pet-shelter.yaml");

    @Test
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
    void answers_on_many_threads_are_each_counted_and_announced_once() {
        List<InteractionId> announced = new CopyOnWriteArrayList<>();
        try (InRealTime real = new InRealTime(WaitingClock.system())) {
            real.api.takes(request -> Duration.ofMillis(1 + real.api.asked() % 20));

            RunLoop.Outcome outcome = real.run(Duration.ofSeconds(1), WORK_AHEAD,
                    WITH_AN_OPENING_LAP, INTERRUPT_GRACE, event -> {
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
    void a_stop_while_answers_arrive_loses_none() {
        long owed = 0;
        for (int i = 0; i < 20; i++) {
            try (InRealTime real = new InRealTime(WaitingClock.system())) {
                real.api.takes(request -> Duration.ofMillis(5 + real.api.asked() % 21));
                real.after(Duration.ofMillis(50), real.stop::ask);
                Counting heard = new Counting();

                // A grace shorter than any answer takes: some arrive as the loop stops listening.
                RunLoop.Outcome outcome = real.run(Duration.ofSeconds(30), WORK_AHEAD,
                        WITHOUT_AN_OPENING_LAP, Duration.ofMillis(3), heard);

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
    void a_wait_is_known_before_its_answer_makes_room() {
        for (ScheduleSettings schedule : List.of(WITH_AN_OPENING_LAP, WITHOUT_AN_OPENING_LAP)) {
            // Long enough for the loop to send another request, were there room for it already.
            Duration slow = Duration.ofMillis(50);
            try (InRealTime real = new InRealTime(slowForOtherThreads(slow, () -> { }))) {
                real.api.answersWith(testCase -> Optional.of(429));
                real.api.answersWithHeaders(testCase -> List.of(Header.of("Retry-After", "3600")));
                real.api.whenHeld = () -> real.after(slow.multipliedBy(2), real.stop::ask);

                RunLoop.Outcome outcome = real.run(Duration.ofSeconds(30), 1, schedule, INTERRUPT_GRACE,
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
                    WITHOUT_AN_OPENING_LAP, Duration.ZERO, heard);

            assertThat(outcome.answered()).describedAs("%s", outcome).isPositive()
                    .isEqualTo(heard.completed.get());
        }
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
                        // Polls until every answer handed to the threads has run.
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
}
