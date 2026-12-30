package io.restest.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.restest.core.event.EventStream;
import io.restest.core.event.RunEvent;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class WaitingClockTest {

    private static final Duration SHORT = Duration.ofMillis(50);

    // So long that a wait which did not hear what it waited for passes every limit here.
    private static final Duration LONG = Duration.ofSeconds(30);
    private static final Duration WELL_BEFORE_LONG = Duration.ofSeconds(20);

    private final WaitingClock clock = WaitingClock.system();
    private final ScheduledExecutorService another = Executors.newSingleThreadScheduledExecutor();

    @AfterEach
    void stopTheOtherThread() {
        another.shutdownNow();
    }

    @Test
    void the_system_clock_tells_the_hour_and_the_reading_of_the_computer() {
        Instant before = Instant.now();
        long began = System.nanoTime();

        assertThat(clock.instant()).isBetween(before, before.plus(WELL_BEFORE_LONG));
        assertThat(clock.nanoTime() - began).isBetween(0L, WELL_BEFORE_LONG.toNanos());
    }

    @Test
    void a_sleep_lasts_its_length() throws InterruptedException {
        long began = System.nanoTime();

        clock.sleep(SHORT);

        assertThat(since(began)).isGreaterThanOrEqualTo(SHORT);
    }

    @Test
    void a_wait_for_permits_ends_when_another_thread_brings_the_last() throws InterruptedException {
        Semaphore permits = new Semaphore(1);
        long began = System.nanoTime();
        later(permits::release);

        assertThat(clock.tryAcquire(permits, 2, LONG)).isTrue();

        assertThat(since(began)).isBetween(SHORT, WELL_BEFORE_LONG);
        assertThat(permits.availablePermits()).describedAs("it took them").isZero();
    }

    @Test
    void a_wait_for_permits_that_never_come_ends_at_its_limit_and_takes_none() throws InterruptedException {
        Semaphore permits = new Semaphore(1);
        long began = System.nanoTime();

        assertThat(clock.tryAcquire(permits, 2, SHORT)).isFalse();

        assertThat(since(began)).isGreaterThanOrEqualTo(SHORT);
        assertThat(permits.availablePermits()).isEqualTo(1);
    }

    @Test
    void a_wait_for_the_reports_ends_when_the_listeners_have_heard_or_at_its_limit() {
        CountDownLatch busy = new CountDownLatch(1);
        try (EventStream events = new EventStream()) {
            announceToABusyListener(busy, events);
            long began = System.nanoTime();

            assertThat(clock.awaitDelivery(events, SHORT)).isFalse();
            assertThat(since(began)).isGreaterThanOrEqualTo(SHORT);

            later(busy::countDown);
            assertThat(clock.awaitDelivery(events, LONG)).isTrue();
            assertThat(since(began)).isLessThan(WELL_BEFORE_LONG);
        }
    }

    @Test
    void an_interruption_ends_every_wait() {
        Thread waiting = Thread.currentThread();
        long began = System.nanoTime();

        later(waiting::interrupt);
        assertThatThrownBy(() -> clock.sleep(LONG)).isInstanceOf(InterruptedException.class);

        later(waiting::interrupt);
        assertThatThrownBy(() -> clock.tryAcquire(new Semaphore(0), 1, LONG))
                .isInstanceOf(InterruptedException.class);

        CountDownLatch busy = new CountDownLatch(1);
        try (EventStream events = new EventStream()) {
            announceToABusyListener(busy, events);
            later(waiting::interrupt);
            assertThat(clock.awaitDelivery(events, LONG)).isFalse();
            assertThat(Thread.interrupted()).describedAs("it stays interrupted").isTrue();
            busy.countDown();
        }
        assertThat(since(began)).isLessThan(WELL_BEFORE_LONG);
    }

    private void later(Runnable what) {
        another.schedule(what, SHORT.toMillis(), TimeUnit.MILLISECONDS);
    }

    private static void announceToABusyListener(CountDownLatch free, EventStream events) {
        events.subscribe(event -> {
            try {
                free.await();
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            }
        });
        events.publish(new RunEvent.PhaseStarted(Instant.EPOCH, "any"));
    }

    private static Duration since(long began) {
        return Duration.ofNanos(System.nanoTime() - began);
    }
}
