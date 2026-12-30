package io.restest.cli;

import io.restest.core.event.EventStream;
import io.restest.core.event.RunEvent;
import io.restest.core.event.RunListener;
import io.restest.core.exec.HttpEngine;
import io.restest.core.execution.Header;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.HttpResponseRecord;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.Payload;
import io.restest.core.execution.StatusLine;
import io.restest.core.execution.TestCase;
import io.restest.core.model.ApiModel;
import io.restest.core.settings.ScheduleSettings;
import io.restest.core.settings.SequenceSettings;
import io.restest.core.settings.Settings;
import io.restest.gen.Campaign;
import io.restest.gen.RandomTestCaseGenerator;
import io.restest.gen.Scheduler;
import io.restest.gen.WhichOperations;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

final class RunLoopScenario {

    static final int WORK_AHEAD = 8;

    // Long enough for several passes even when one operation is slow.
    static final Duration BUDGET = Duration.ofMillis(1500);

    static final Duration STRAGGLER_TIMEOUT = Duration.ofSeconds(5);

    static final Duration INTERRUPT_GRACE = Duration.ofMillis(300);

    static final int ANNOUNCEMENTS_ALLOWED = ScheduleSettings.defaults().announcementsAllowedToPileUp();

    static final long NO_CAP = Long.MAX_VALUE;

    static final long SEED = 20260914L;

    // RunLoop.LOOK_AGAIN_AFTER: the longest the loop goes without looking for a stop.
    static final Duration A_LOOK = Duration.ofMillis(50);

    static final ScheduleSettings WITH_A_FIRST_ROUND = ScheduleSettings.defaults();

    static final ScheduleSettings WITHOUT_A_FIRST_ROUND = new ScheduleSettings(
            WITH_A_FIRST_ROUND.workAheadFactor(), ANNOUNCEMENTS_ALLOWED,
            WITH_A_FIRST_ROUND.stragglerGrace(), WITH_A_FIRST_ROUND.interruptGrace(), false,
            WITH_A_FIRST_ROUND.openingLapPatience(), false, 1_000,
            WITH_A_FIRST_ROUND.interruptWritingGrace(), WITH_A_FIRST_ROUND.interruptLookingGrace(),
            true, true, Duration.ofSeconds(1), Duration.ofSeconds(60));

    @FunctionalInterface
    interface AfterTheLoop {
        void accept(EventStream events) throws InterruptedException;
    }

    static final class Counting implements RunListener {

        final AtomicInteger planned = new AtomicInteger();
        final AtomicInteger completed = new AtomicInteger();

        @Override
        public void on(RunEvent event) {
            if (event instanceof RunEvent.TestCasePlanned) {
                planned.incrementAndGet();
            } else if (event instanceof RunEvent.InteractionCompleted) {
                completed.incrementAndGet();
            }
        }
    }

    private record Events(EventStream stream, Runnable closing) implements AutoCloseable {

        @Override
        public void close() {
            closing.run();
        }
    }

    private final WaitingClock clock;
    private final ApiModel model;
    private final HttpEngine engine;
    private final Supplier<Events> opening;
    private final Supplier<Duration> passed;

    private Duration budget = BUDGET;
    private ScheduleSettings schedule = ScheduleSettings.defaults();
    private RandomTestCaseGenerator generator;
    private String address = "https://api.example";
    private int workAhead = WORK_AHEAD;
    private int announcementsAllowed = ANNOUNCEMENTS_ALLOWED;
    private long mostRequests = NO_CAP;
    private Duration stragglerTimeout = STRAGGLER_TIMEOUT;
    private Duration interruptGrace = INTERRUPT_GRACE;
    private StopFromOutside stop;
    private boolean watchTheLap = true;
    private boolean waitWhenToldTo = true;
    private Consumer<EventStream> listening = events -> { };
    private BiConsumer<Scheduler, RunLoop.Watchers> beforeTheLoop = (scheduler, watchers) -> { };
    private AfterTheLoop afterTheLoop = events -> { };

    // Read by listeners on other threads while the loop runs.
    private volatile Duration deadline;

    private Duration returnedAt;

    private RunLoopScenario(WaitingClock clock, ApiModel model, HttpEngine engine,
            Supplier<Events> opening, Supplier<Duration> passed) {
        this.clock = clock;
        this.model = model;
        this.engine = engine;
        this.opening = opening;
        this.passed = passed;
    }

    static RunLoopScenario onAMovedClock(MovedClock clock, ApiModel model, HttpEngine engine) {
        return new RunLoopScenario(clock, model, engine, () -> {
            MovedClock.OpenEvents open = clock.openEvents();
            return new Events(open.stream(), open::close);
        }, clock::passed);
    }

    static ScheduleSettings withPatience(Duration patience) {
        return new ScheduleSettings(WITH_A_FIRST_ROUND.workAheadFactor(), ANNOUNCEMENTS_ALLOWED,
                WITH_A_FIRST_ROUND.stragglerGrace(), WITH_A_FIRST_ROUND.interruptGrace(), true,
                patience, false, 1_000, WITH_A_FIRST_ROUND.interruptWritingGrace(),
                WITH_A_FIRST_ROUND.interruptLookingGrace(), true, true,
                Duration.ofSeconds(1), Duration.ofSeconds(60));
    }

    // Reading around a pet: create it, read it, read the list it belongs to, read it again.
    static RandomTestCaseGenerator seriesOnly(ApiModel model) {
        Campaign onlySeries = new Campaign(List.of(new Campaign.PlannedStrategy("sequences", 100,
                List.of(new Campaign.Entry.Single(new Campaign.Source.Builtin(
                        Campaign.Builtin.RANDOM))), false, true)), WhichOperations.everything());
        return new RandomTestCaseGenerator(model, SEED, List.of(), onlySeries,
                Settings.defaults().withSequences(
                        new SequenceSettings(false, false, false, false, true, false)));
    }

    static Interaction answered(TestCase testCase, HttpRequestRecord request, int status,
            List<Header> headers, String body, Instant sentAt) {
        return Interaction.answered(testCase, request,
                new HttpResponseRecord(StatusLine.of(status), headers, Optional.of(Payload.of(
                        body.getBytes(StandardCharsets.UTF_8), "application/json"))),
                sentAt, Duration.ofMillis(1));
    }

    static StopFromOutside stoppedAfter(MovedClock clock, Duration after) {
        StopFromOutside stop = new StopFromOutside(clock);
        clock.after(after, stop::ask);
        return stop;
    }

    static RunListener heldOnceFor(MovedClock clock, Duration length) {
        AtomicBoolean once = new AtomicBoolean();
        return event -> {
            if (once.compareAndSet(false, true)) {
                clock.holdListenerFor(length);
            }
        };
    }

    static RunLoopScenario inRealTime(WaitingClock clock, ApiModel model, HttpEngine engine) {
        long began = clock.nanoTime();
        return new RunLoopScenario(clock, model, engine, () -> {
            EventStream events = new EventStream();
            return new Events(events, events::close);
        }, () -> Duration.ofNanos(clock.nanoTime() - began));
    }

    RunLoopScenario budget(Duration length) {
        this.budget = length;
        return this;
    }

    // The scheduler's settings only: the loop's limits are the setters below, as RunLoop.Limits.
    RunLoopScenario schedule(ScheduleSettings settings) {
        this.schedule = settings;
        return this;
    }

    RunLoopScenario generator(RandomTestCaseGenerator given) {
        this.generator = given;
        return this;
    }

    RunLoopScenario address(String baseUrl) {
        this.address = baseUrl;
        return this;
    }

    RunLoopScenario workAhead(int requests) {
        this.workAhead = requests;
        return this;
    }

    RunLoopScenario announcementsAllowed(int announcements) {
        this.announcementsAllowed = announcements;
        return this;
    }

    RunLoopScenario mostRequests(long requests) {
        this.mostRequests = requests;
        return this;
    }

    RunLoopScenario stragglerTimeout(Duration length) {
        this.stragglerTimeout = length;
        return this;
    }

    RunLoopScenario interruptGrace(Duration length) {
        this.interruptGrace = length;
        return this;
    }

    RunLoopScenario stop(StopFromOutside given) {
        this.stop = given;
        return this;
    }

    RunLoopScenario watchTheLap(boolean asked) {
        this.watchTheLap = asked;
        return this;
    }

    RunLoopScenario waitWhenToldTo(boolean asked) {
        this.waitWhenToldTo = asked;
        return this;
    }

    RunLoopScenario listening(Consumer<EventStream> setUp) {
        this.listening = setUp;
        return this;
    }

    RunLoopScenario beforeTheLoop(BiConsumer<Scheduler, RunLoop.Watchers> step) {
        this.beforeTheLoop = step;
        return this;
    }

    RunLoopScenario afterTheLoop(AfterTheLoop step) {
        this.afterTheLoop = step;
        return this;
    }

    Duration deadline() {
        return deadline;
    }

    Duration returnedAt() {
        return returnedAt;
    }

    RunLoop.Outcome run() {
        try (Events open = opening.get()) {
            EventStream events = open.stream();
            listening.accept(events);
            Scheduler scheduler = new Scheduler(
                    generator != null ? generator : new RandomTestCaseGenerator(model, SEED), schedule,
                    clock.instant().plus(budget), clock, events::publish);
            deadline = passed.get().plus(budget);
            RunLoop.Watchers watchers = new RunLoop.Watchers(
                    stop != null ? stop : new StopFromOutside(clock),
                    RefusedOpeningLap.watching(watchTheLap, clock), obeying(scheduler));
            beforeTheLoop.accept(scheduler, watchers);
            RunLoop.Outcome outcome;
            Throwable failed = null;
            try {
                outcome = RunLoop.run(scheduler, address,
                        new RunLoop.Limits(workAhead, announcementsAllowed, mostRequests, stragglerTimeout,
                                interruptGrace),
                        watchers, engine, events, clock);
                returnedAt = passed.get();
            } catch (RuntimeException | Error loopFailed) {
                failed = loopFailed;
                throw loopFailed;
            } finally {
                // Also after a loop that fails: its late answers must arrive
                // while the events are open.
                afterwards(events, failed);
            }
            return outcome;
        }
    }

    private ToldToWait obeying(Scheduler scheduler) {
        return ToldToWait.watching(Settings.from(Map.of("schedule.waitWhenToldTo",
                String.valueOf(waitWhenToldTo))).schedule(), scheduler.deadline(), clock);
    }

    // An error here takes the place of the loop's own, which it carries as suppressed.
    private void afterwards(EventStream events, Throwable loopFailed) {
        try {
            afterTheLoop.accept(events);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            AssertionError later = new AssertionError("interrupted after the loop", stopped);
            carry(later, loopFailed);
            throw later;
        } catch (RuntimeException | Error later) {
            carry(later, loopFailed);
            throw later;
        }
    }

    private static void carry(Throwable later, Throwable loopFailed) {
        if (loopFailed != null) {
            later.addSuppressed(loopFailed);
        }
    }
}
