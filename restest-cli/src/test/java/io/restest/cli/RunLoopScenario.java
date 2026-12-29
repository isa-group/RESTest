package io.restest.cli;

import io.restest.core.event.EventStream;
import io.restest.core.exec.HttpEngine;
import io.restest.core.model.ApiModel;
import io.restest.core.settings.ScheduleSettings;
import io.restest.core.settings.Settings;
import io.restest.gen.RandomTestCaseGenerator;
import io.restest.gen.Scheduler;
import java.time.Duration;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

final class RunLoopScenario {

    static final int WORK_AHEAD = 8;

    // Long enough for several passes even when one operation is slow.
    static final Duration BUDGET = Duration.ofMillis(1500);

    static final Duration PATIENT = Duration.ofSeconds(5);

    static final Duration GRACE = Duration.ofMillis(300);

    static final int ANNOUNCEMENTS_ALLOWED = ScheduleSettings.defaults().announcementsAllowedToPileUp();

    static final long NO_CAP = Long.MAX_VALUE;

    private static final long SEED = 20260914L;

    @FunctionalInterface
    interface AfterTheLoop {
        void accept(EventStream events) throws InterruptedException;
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
    private Duration stragglerTimeout = PATIENT;
    private Duration interruptGrace = GRACE;
    private StopFromOutside stop;
    private boolean watchTheLap = true;
    private boolean waitWhenToldTo = true;
    private Consumer<EventStream> listening = events -> { };
    private BiConsumer<Scheduler, RunLoop.Watchers> beforeTheLoop = (scheduler, watchers) -> { };
    private AfterTheLoop afterTheLoop = events -> { };

    // Read by listeners on other threads while the loop runs.
    private volatile Duration deadline;
    private volatile Duration returnedAt;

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

    // From the start of the clock, as the moments the simulated engine keeps.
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
            RunLoop.Outcome outcome = loop(scheduler, watchers, events);
            afterwards(events);
            return outcome;
        }
    }

    private RunLoop.Outcome loop(Scheduler scheduler, RunLoop.Watchers watchers, EventStream events) {
        try {
            RunLoop.Outcome outcome = RunLoop.run(scheduler, address,
                    new RunLoop.Limits(workAhead, announcementsAllowed, mostRequests, stragglerTimeout,
                            interruptGrace),
                    watchers, engine, events, clock);
            returnedAt = passed.get();
            return outcome;
        } catch (RuntimeException | Error failed) {
            try {
                afterwards(events);
            } catch (RuntimeException | Error later) {
                failed.addSuppressed(later);
            }
            throw failed;
        }
    }

    private ToldToWait obeying(Scheduler scheduler) {
        return ToldToWait.watching(Settings.from(Map.of("schedule.waitWhenToldTo",
                String.valueOf(waitWhenToldTo))).schedule(), scheduler.deadline(), clock);
    }

    private void afterwards(EventStream events) {
        try {
            afterTheLoop.accept(events);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted after the loop", stopped);
        }
    }
}
