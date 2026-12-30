package io.restest.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.restest.core.event.EventStream;
import io.restest.core.event.RunEvent;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class MovedClockTest {

    private final MovedClock clock = new MovedClock();
    private final List<String> seen = new CopyOnWriteArrayList<>();

    @Test
    void what_is_due_runs_in_the_order_of_its_moments_then_of_its_arrival() throws InterruptedException {
        due(20, "third");
        due(10, "first");
        due(10, "second");
        due(31, "not yet");

        clock.sleep(millis(30));

        assertThat(seen).containsExactly("first at 10", "second at 10", "third at 20");
        assertThat(clock.passed()).isEqualTo(millis(30));
    }

    @Test
    void what_something_due_puts_down_runs_in_the_same_wait() throws InterruptedException {
        clock.after(millis(10), () -> due(5, "put down on the way"));

        clock.sleep(millis(30));

        assertThat(seen).containsExactly("put down on the way at 15");
    }

    @Test
    void a_wait_for_a_permit_ends_when_the_permit_comes() throws InterruptedException {
        Semaphore permits = new Semaphore(1);

        assertThat(clock.tryAcquire(permits, 1, millis(50))).isTrue();
        assertThat(clock.passed()).describedAs("the permit was there").isZero();

        clock.after(millis(10), permits::release);
        due(10, "after the permit");
        assertThat(clock.tryAcquire(permits, 1, millis(50))).isTrue();
        assertThat(clock.passed()).describedAs("the permit came").isEqualTo(millis(10));
        assertThat(seen).describedAs("and the loop had its turn at once").isEmpty();

        assertThat(clock.tryAcquire(permits, 1, millis(50))).isFalse();
        assertThat(clock.passed()).describedAs("none came").isEqualTo(millis(60));
        assertThat(seen).containsExactly("after the permit at 10");
    }

    @Test
    void a_held_listener_is_let_go_when_its_wait_is_over() throws InterruptedException {
        try (MovedClock.OpenEvents open = clock.openEvents()) {
            open.stream().subscribe(event -> {
                clock.holdListenerFor(millis(10));
                see("one wait");
                clock.holdListenerFor(millis(10));
                see("another");
            });
            announceSomethingTo(open.stream());

            clock.sleep(millis(15));
            assertThat(seen).containsExactly("one wait at 10");

            clock.sleep(millis(15));
            assertThat(seen).containsExactly("one wait at 10", "another at 20");
            assertThat(open.stream().undelivered()).isZero();
        }
    }

    @Test
    void the_wait_for_the_reports_lasts_while_a_listener_is_busy_or_to_its_limit() {
        try (MovedClock.OpenEvents open = clock.openEvents()) {
            assertThat(clock.awaitDelivery(open.stream(), millis(50)))
                    .describedAs("nothing was announced").isTrue();
            assertThat(clock.passed()).isZero();

            open.stream().subscribe(event -> clock.holdListenerFor(millis(80)));
            announceSomethingTo(open.stream());
            assertThat(clock.awaitDelivery(open.stream(), millis(50))).isFalse();
            assertThat(clock.passed()).isEqualTo(millis(50));
            assertThat(clock.awaitDelivery(open.stream(), millis(50))).isTrue();
            assertThat(clock.passed()).isEqualTo(millis(80));
        }
    }

    @Test
    void the_events_close_once_everything_is_heard() {
        EventStream events;
        try (MovedClock.OpenEvents open = clock.openEvents()) {
            events = open.stream();
            events.subscribe(event -> {
                clock.holdListenerFor(millis(200));
                see("heard");
            });
            announceSomethingTo(events);
        }

        assertThat(seen).containsExactly("heard at 200");
        assertThat(events.isClosed()).isTrue();
    }

    @Test
    void closing_on_a_waiting_listener_fails_the_test_and_lets_it_go() {
        MovedClock.OpenEvents open = clock.openEvents();
        open.stream().subscribe(event -> {
            clock.holdListenerFor(Duration.ofMinutes(2));
            seen.add("let go");
        });
        announceSomethingTo(open.stream());

        assertThatThrownBy(open::close).isInstanceOf(AssertionError.class)
                .hasMessageContaining("a listener still waited");
        assertThat(seen).containsExactly("let go");
        assertThat(open.stream().isClosed()).isTrue();
    }

    @Test
    void a_stuck_listener_fails_the_test() {
        MovedClock impatient = new MovedClock(millis(50));
        CountDownLatch stuck = new CountDownLatch(1);
        try (MovedClock.OpenEvents open = impatient.openEvents()) {
            open.stream().subscribe(event -> {
                try {
                    stuck.await();
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                }
            });
            announceSomethingTo(open.stream());

            assertThatThrownBy(() -> impatient.sleep(millis(1))).isInstanceOf(AssertionError.class)
                    .hasMessageContaining("a listener was busy");
            stuck.countDown();
            // Closing waits for the listener only as long as the clock's patience, which a slow
            // machine may pass.
            open.stream().awaitDelivery(Duration.ofSeconds(10));
        }
    }

    @Test
    void a_loop_that_never_waits_fails_the_test() throws InterruptedException {
        readTheTime(900_000);
        clock.sleep(millis(1));
        readTheTime(900_000);

        assertThatThrownBy(() -> readTheTime(200_000)).isInstanceOf(AssertionError.class)
                .hasMessageContaining("without waiting");
    }

    @Test
    void an_interruption_ends_every_wait() {
        try (MovedClock.OpenEvents open = clock.openEvents()) {
            Thread.currentThread().interrupt();
            assertThatThrownBy(() -> clock.sleep(millis(10)))
                    .isInstanceOf(InterruptedException.class);

            Thread.currentThread().interrupt();
            assertThatThrownBy(() -> clock.tryAcquire(new Semaphore(1), 1, millis(10)))
                    .isInstanceOf(InterruptedException.class);

            clock.after(millis(5), Thread.currentThread()::interrupt);
            assertThatThrownBy(() -> clock.sleep(millis(10)))
                    .isInstanceOf(InterruptedException.class);
            assertThat(clock.passed()).isEqualTo(millis(5));

            Thread.currentThread().interrupt();
            assertThat(clock.awaitDelivery(open.stream(), millis(10))).isFalse();
            assertThat(Thread.interrupted()).describedAs("it stays interrupted").isTrue();
        }
    }

    @Test
    void the_reading_does_not_follow_the_hour() throws InterruptedException {
        Instant before = clock.instant();
        long began = clock.nanoTime();

        clock.moveTheHourBy(Duration.ofHours(-1));
        clock.sleep(millis(200));

        assertThat(clock.instant()).isEqualTo(before.minus(Duration.ofHours(1)).plusMillis(200));
        assertThat(clock.nanoTime()).describedAs("the reading went round").isLessThan(began);
        assertThat(Duration.ofNanos(clock.nanoTime() - began)).isEqualTo(millis(200));
    }

    private void due(int millis, String what) {
        clock.after(millis(millis), () -> see(what));
    }

    private void see(String what) {
        seen.add(what + " at " + clock.passed().toMillis());
    }

    private void readTheTime(int times) {
        for (int i = 0; i < times; i++) {
            clock.instant();
        }
    }

    private void announceSomethingTo(EventStream events) {
        events.publish(new RunEvent.PhaseStarted(Instant.EPOCH, "any"));
    }

    private static Duration millis(int millis) {
        return Duration.ofMillis(millis);
    }
}
