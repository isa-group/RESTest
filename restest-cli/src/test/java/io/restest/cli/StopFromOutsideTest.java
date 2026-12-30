package io.restest.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class StopFromOutsideTest {

    @Test
    void a_run_nobody_stopped_has_not_been_asked_to_stop() {
        StopFromOutside stop = new StopFromOutside(InstantSource.system());

        assertThat(stop.asked()).isFalse();
        assertThat(stop.askedAt()).isEmpty();
    }

    @Test
    void a_stop_asked_twice_keeps_the_moment_of_the_first() throws InterruptedException {
        MovedClock clock = new MovedClock();
        StopFromOutside stop = new StopFromOutside(clock);

        stop.ask();
        Instant first = stop.askedAt().orElseThrow();
        clock.sleep(Duration.ofMillis(20));
        stop.ask();

        assertThat(stop.asked()).isTrue();
        assertThat(stop.askedAt()).contains(first);
    }

    @Test
    void a_run_stopped_before_it_began_is_not_waited_for_and_may_not_begin() {
        StopFromOutside stop = new StopFromOutside(InstantSource.system());

        long began = System.nanoTime();
        StopFromOutside.StopResult waited = stop.askAndWait(Duration.ofSeconds(30));

        assertThat(waited).isEqualTo(StopFromOutside.StopResult.NOTHING_BEGUN);
        assertThat(Duration.ofNanos(System.nanoTime() - began)).isLessThan(Duration.ofSeconds(5));
        assertThat(stop.beginTesting())
                .describedAs("told it would not begin, it does not, and its directory is untouched")
                .isFalse();
    }

    @Test
    void a_run_that_has_begun_is_waited_for() {
        StopFromOutside stop = new StopFromOutside(InstantSource.system());

        assertThat(stop.beginTesting()).isTrue();
        assertThat(stop.askAndWait(Duration.ofMillis(100)))
                .isEqualTo(StopFromOutside.StopResult.NOT_DONE);
    }

    @Test
    void the_wait_ends_when_the_run_is_done() {
        StopFromOutside stop = new StopFromOutside(InstantSource.system());
        assertThat(stop.beginTesting()).isTrue();
        Thread.ofPlatform().daemon().start(() -> {
            while (!stop.asked()) {
                Thread.onSpinWait();
            }
            stop.wrappedUp();
        });

        long began = System.nanoTime();
        StopFromOutside.StopResult waited = stop.askAndWait(Duration.ofSeconds(30));

        assertThat(waited).isEqualTo(StopFromOutside.StopResult.DONE);
        assertThat(Duration.ofNanos(System.nanoTime() - began)).isLessThan(Duration.ofSeconds(5));
    }

    @Test
    void the_wait_ends_when_its_time_is_up_and_says_the_run_was_not_done() {
        StopFromOutside stop = new StopFromOutside(InstantSource.system());
        assertThat(stop.beginTesting()).isTrue();

        long began = System.nanoTime();
        StopFromOutside.StopResult waited = stop.askAndWait(Duration.ofMillis(200));

        assertThat(waited).isEqualTo(StopFromOutside.StopResult.NOT_DONE);
        assertThat(stop.asked()).describedAs("the run was asked all the same").isTrue();
        assertThat(Duration.ofNanos(System.nanoTime() - began))
                .isGreaterThanOrEqualTo(Duration.ofMillis(190));
    }

    @Test
    void a_run_done_before_it_was_stopped_is_not_waited_for() {
        StopFromOutside stop = new StopFromOutside(InstantSource.system());
        assertThat(stop.beginTesting()).isTrue();
        stop.wrappedUp();

        assertThat(stop.askAndWait(Duration.ofSeconds(30)))
                .isEqualTo(StopFromOutside.StopResult.DONE);
    }

    @Test
    void a_wait_too_long_to_count_is_still_a_wait() {
        StopFromOutside stop = new StopFromOutside(InstantSource.system());
        assertThat(stop.beginTesting()).isTrue();
        stop.wrappedUp();

        assertThat(stop.askAndWait(Duration.ofMillis(Long.MAX_VALUE)))
                .describedAs("a grace of millions of years, which the settings accept")
                .isEqualTo(StopFromOutside.StopResult.DONE);
        assertThat(WaitingClock.nanosIn(Duration.ofMillis(Long.MAX_VALUE)))
                .isEqualTo(Long.MAX_VALUE);
        assertThat(WaitingClock.nanosIn(Duration.ofSeconds(-1))).isZero();
    }

    @Test
    void the_shutdown_hook_is_undone_and_undoing_it_twice_is_harmless() {
        AtomicBoolean ran = new AtomicBoolean();
        StopSignals.Arrangement heard = StopSignals.shutdownHook()
                .whenStopped(() -> ran.set(true));

        assertThatCode(() -> {
            heard.close();
            heard.close();
        }).doesNotThrowAnyException();
        assertThat(ran).describedAs("nothing told the program to stop").isFalse();
    }
}
