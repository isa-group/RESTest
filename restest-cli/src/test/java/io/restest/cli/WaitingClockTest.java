/*
 * Copyright 2026 ISA Research Group, Universidad de Sevilla.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class WaitingClockTest {

    // How long a wait here lasts when nothing ends it before, and how long until something does.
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
    @DisplayName("it tells the hour and the reading of the computer")
    void it_tells_the_time_of_the_computer() {
        Instant before = Instant.now();
        long began = System.nanoTime();

        assertThat(clock.instant()).isBetween(before, before.plus(WELL_BEFORE_LONG));
        assertThat(clock.nanoTime() - began).isBetween(0L, WELL_BEFORE_LONG.toNanos());
    }

    @Test
    @DisplayName("a sleep lasts its length")
    void a_sleep_lasts_its_length() throws InterruptedException {
        long began = System.nanoTime();

        clock.sleep(SHORT);

        assertThat(since(began)).isGreaterThanOrEqualTo(SHORT);
    }

    @Test
    @DisplayName("a wait for permits ends when another thread brings the last of them")
    void a_wait_for_permits_ends_with_the_last_of_them() throws InterruptedException {
        Semaphore permits = new Semaphore(1);
        long began = System.nanoTime();
        later(permits::release);

        assertThat(clock.tryAcquire(permits, 2, LONG)).isTrue();

        assertThat(since(began)).isBetween(SHORT, WELL_BEFORE_LONG);
        assertThat(permits.availablePermits()).describedAs("it took them").isZero();
    }

    @Test
    @DisplayName("a wait for permits that do not come ends at its limit, and takes none")
    void a_wait_for_permits_ends_at_its_limit() throws InterruptedException {
        Semaphore permits = new Semaphore(1);
        long began = System.nanoTime();

        assertThat(clock.tryAcquire(permits, 2, SHORT)).isFalse();

        assertThat(since(began)).isGreaterThanOrEqualTo(SHORT);
        assertThat(permits.availablePermits()).isEqualTo(1);
    }

    @Test
    @DisplayName("a wait for the reports ends when the listeners have heard everything, or at its "
            + "limit")
    void a_wait_for_the_reports_ends_when_they_have_heard() {
        CountDownLatch busy = new CountDownLatch(1);
        try (EventStream events = new EventStream()) {
            announceToAListenerBusyUntil(busy, events);
            long began = System.nanoTime();

            assertThat(clock.awaitDelivery(events, SHORT)).isFalse();
            assertThat(since(began)).isGreaterThanOrEqualTo(SHORT);

            later(busy::countDown);
            assertThat(clock.awaitDelivery(events, LONG)).isTrue();
            assertThat(since(began)).isLessThan(WELL_BEFORE_LONG);
        }
    }

    @Test
    @DisplayName("an interruption ends every wait")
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
            announceToAListenerBusyUntil(busy, events);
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

    private static void announceToAListenerBusyUntil(CountDownLatch free, EventStream events) {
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
