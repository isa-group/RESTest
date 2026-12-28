package io.restest.exec;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import io.restest.core.exec.EngineSettings;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class ConcurrencyLimiterTest {

    private static final long FAST = Duration.ofMillis(1).toNanos();
    private static final long USUAL = Duration.ofMillis(50).toNanos();
    private static final long SLOW = Duration.ofMillis(400).toNanos();

    @Test
    void the_limit_starts_at_the_configured_value() {
        assertThat(limiter(1, 4, 16).limit()).isEqualTo(4);
    }

    @Test
    void quick_answers_with_slots_left_do_not_raise_the_limit() {
        ConcurrencyLimiter limiter = limiter(1, 4, 16);

        for (int i = 0; i < 20; i++) {
            limiter.observe(FAST, false);
        }

        assertThat(limiter.limit()).isEqualTo(4);
    }

    @Test
    void running_out_of_slots_and_answering_quickly_raises_the_limit()
            throws InterruptedException {
        ConcurrencyLimiter limiter = limiter(1, 2, 16);

        useEverySlot(limiter);

        assertThat(limiter.limit()).isEqualTo(3);
    }

    @Test
    void a_slowdown_lowers_the_limit() throws InterruptedException {
        ConcurrencyLimiter limiter = limiter(1, 4, 16);
        for (int i = 0; i < 5; i++) {
            limiter.observe(FAST, false);
        }

        limiter.observe(SLOW, false);

        assertThat(limiter.limit()).isEqualTo(3);
    }

    @Test
    void a_single_fast_answer_does_not_collapse_the_limit() throws InterruptedException {
        ConcurrencyLimiter limiter = limiter(1, 4, 16);
        for (int i = 0; i < 10; i++) {
            limiter.observe(USUAL, false);
        }
        int before = limiter.limit();

        limiter.observe(FAST, false);
        for (int i = 0; i < 20; i++) {
            limiter.observe(USUAL, false);
        }

        assertThat(limiter.limit())
                .describedAs("ordinary answers after a quick one are still ordinary answers")
                .isEqualTo(before);
    }

    @Test
    void the_limit_climbs_back_after_a_slowdown_ends() throws InterruptedException {
        ConcurrencyLimiter limiter = limiter(1, 4, 16);
        for (int i = 0; i < 10; i++) {
            limiter.observe(USUAL, false);
        }
        for (int i = 0; i < 3; i++) {
            limiter.observe(SLOW, false);
        }
        assertThat(limiter.limit()).isLessThan(4);

        for (int i = 0; i < 6; i++) {
            useEverySlot(limiter);
        }

        assertThat(limiter.limit()).isGreaterThanOrEqualTo(4);
    }

    @Test
    void a_failure_halves_the_limit() {
        ConcurrencyLimiter limiter = limiter(1, 16, 16);

        limiter.observe(FAST, true);

        assertThat(limiter.limit()).isEqualTo(8);
    }

    @Test
    void the_limit_stays_between_the_minimum_and_the_maximum() throws InterruptedException {
        ConcurrencyLimiter falling = limiter(2, 4, 8);
        for (int i = 0; i < 10; i++) {
            falling.observe(FAST, true);
        }
        assertThat(falling.limit()).isEqualTo(2);

        ConcurrencyLimiter rising = limiter(1, 2, 3);
        for (int i = 0; i < 10; i++) {
            useEverySlot(rising);
        }
        assertThat(rising.limit()).isEqualTo(3);
    }

    @Test
    void acquire_waits_for_a_free_slot() throws InterruptedException {
        ConcurrencyLimiter limiter = limiter(1, 1, 1);
        limiter.acquire();
        AtomicBoolean went = new AtomicBoolean();
        CountDownLatch done = new CountDownLatch(1);
        Thread waiting = Thread.ofVirtual().start(() -> {
            try {
                limiter.acquire();
                went.set(true);
                done.countDown();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });

        assertThat(done.await(200, TimeUnit.MILLISECONDS)).isFalse();
        assertThat(went).isFalse();

        limiter.release();

        assertThat(done.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(went).isTrue();
        waiting.join();
    }

    @Test
    void a_hold_gives_no_slot_until_it_is_over() throws InterruptedException {
        ConcurrencyLimiter limiter = limiter(1, 4, 16);
        limiter.holdFor(Duration.ofMillis(300));
        long before = System.nanoTime();

        Took took = takeASlotElsewhere(limiter);

        assertThat(took.done().await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(took.got()).isTrue();
        assertThat(Duration.ofNanos(System.nanoTime() - before))
                .isGreaterThanOrEqualTo(Duration.ofMillis(250));
    }

    @Test
    void a_hold_sends_the_limit_to_the_minimum() throws InterruptedException {
        ConcurrencyLimiter limiter = limiter(1, 8, 16);
        useEverySlot(limiter);
        assertThat(limiter.limit()).isEqualTo(9);

        limiter.holdFor(Duration.ofMillis(300));
        Took took = takeASlotElsewhere(limiter);
        took.waitingOutTheHold();
        limiter.observe(FAST, false);
        assertThat(limiter.limit()).describedAs("waiting out a hold is not running out of room")
                .isEqualTo(1);

        assertThat(took.done().await(5, TimeUnit.SECONDS)).isTrue();
        limiter.release();
        useEverySlot(limiter);
        assertThat(limiter.limit()).describedAs("and it climbs again as it always does")
                .isEqualTo(2);
    }

    @Test
    void a_shorter_hold_leaves_a_longer_one_in_force() throws InterruptedException {
        ConcurrencyLimiter limiter = limiter(1, 4, 16);
        limiter.holdFor(Duration.ofMillis(400));
        limiter.holdFor(Duration.ofMillis(10));

        Took took = takeASlotElsewhere(limiter);

        assertThat(took.done().await(200, TimeUnit.MILLISECONDS)).isFalse();
        assertThat(took.done().await(5, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void a_longer_hold_extends_one_in_force() throws InterruptedException {
        ConcurrencyLimiter limiter = limiter(1, 4, 16);
        limiter.holdFor(Duration.ofMillis(50));
        limiter.holdFor(Duration.ofMillis(500));
        long before = System.nanoTime();

        Took took = takeASlotElsewhere(limiter);

        assertThat(took.done().await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(Duration.ofNanos(System.nanoTime() - before))
                .isGreaterThanOrEqualTo(Duration.ofMillis(450));
    }

    @Test
    void dropping_what_is_held_lets_only_held_requests_go_without_a_slot() throws InterruptedException {
        ConcurrencyLimiter limiter = limiter(1, 1, 1);
        limiter.holdFor(Duration.ofHours(1));
        Took held = takeASlotElsewhere(limiter);
        held.waitingOutTheHold();

        limiter.dropWhatIsHeld();

        assertThat(held.done().await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(held.got()).isFalse();

        ConcurrencyLimiter unheld = limiter(1, 1, 1);
        unheld.acquire();
        Took waiting = takeASlotElsewhere(unheld);
        unheld.dropWhatIsHeld();
        assertThat(waiting.done().await(200, TimeUnit.MILLISECONDS))
                .describedAs("waiting for a slot, not for a hold").isFalse();
        unheld.release();
        assertThat(waiting.done().await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(waiting.got()).isTrue();
    }

    @Test
    void closing_lets_a_held_request_go_without_a_slot() throws InterruptedException {
        ConcurrencyLimiter limiter = limiter(1, 4, 16);
        limiter.holdFor(Duration.ofHours(1));
        Took took = takeASlotElsewhere(limiter);
        assertThat(took.done().await(100, TimeUnit.MILLISECONDS)).isFalse();

        limiter.close();

        assertThat(took.done().await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(took.got()).isFalse();
    }

    @Test
    void a_hold_too_long_for_the_clock_still_holds() throws InterruptedException {
        ConcurrencyLimiter limiter = limiter(1, 4, 16);
        limiter.holdFor(Duration.ofSeconds(Long.MAX_VALUE));
        Took took = takeASlotElsewhere(limiter);

        assertThat(took.done().await(100, TimeUnit.MILLISECONDS)).isFalse();
        limiter.close();
        assertThat(took.done().await(5, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void the_next_request_waits_for_its_turn() throws InterruptedException {
        ConcurrencyLimiter limiter = paced(300);
        long before = System.nanoTime();
        assertThat(limiter.acquire()).isTrue();
        assertThat(Duration.ofNanos(System.nanoTime() - before))
                .isLessThan(Duration.ofMillis(150));

        Took next = takeASlotElsewhere(limiter);

        assertThat(next.done().await(100, TimeUnit.MILLISECONDS))
                .describedAs("a fifth of a second between two requests").isFalse();
        assertThat(next.done().await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(next.got()).isTrue();
        assertThat(Duration.ofNanos(System.nanoTime() - before))
                .isGreaterThanOrEqualTo(Duration.ofMillis(190));
    }

    @Test
    void no_burst_after_a_quiet_spell() throws InterruptedException {
        AtomicLong clock = new AtomicLong();
        ConcurrencyLimiter limiter = new ConcurrencyLimiter(
                EngineSettings.defaults().withMostRequestsPerMinute(300), clock::get);
        goes(limiter);
        limiter.release();
        clock.addAndGet(Duration.ofMillis(600).toNanos());

        assertThat(limiter.untilItsTurn()).describedAs("its turn came long ago").isZero();
        goes(limiter);

        assertThat(limiter.untilItsTurn())
                .describedAs("two turns went unused, and neither is given back")
                .isEqualTo(Duration.ofMillis(200));
    }

    @Test
    void waiting_for_a_turn_does_not_raise_the_limit() throws InterruptedException {
        ConcurrencyLimiter limiter = new ConcurrencyLimiter(EngineSettings.defaults()
                .withConcurrency(1, 2, 16).withMostRequestsPerMinute(1));
        limiter.acquire();
        Took next = takeASlotElsewhere(limiter);
        next.waitingOutTheHold();

        limiter.observe(FAST, false);

        assertThat(limiter.limit()).describedAs("one slot of two was ever in use").isEqualTo(2);
        limiter.close();
    }

    @Test
    void a_hold_while_waiting_for_a_turn_still_holds_after_the_turn() throws InterruptedException {
        ConcurrencyLimiter limiter = paced(300);
        long before = System.nanoTime();
        limiter.acquire();
        limiter.release();
        Took next = takeASlotElsewhere(limiter);
        next.waitingOutTheHold();

        limiter.holdFor(Duration.ofMillis(600));

        assertThat(next.done().await(400, TimeUnit.MILLISECONDS))
                .describedAs("its turn came at a fifth of a second, inside the hold").isFalse();
        assertThat(next.done().await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(next.got()).isTrue();
        assertThat(Duration.ofNanos(System.nanoTime() - before))
                .isGreaterThanOrEqualTo(Duration.ofMillis(550));
    }

    @Test
    void closing_lets_a_request_waiting_for_its_turn_go_without_a_slot() throws InterruptedException {
        ConcurrencyLimiter limiter = paced(1);
        limiter.acquire();
        Took next = takeASlotElsewhere(limiter);
        next.waitingOutTheHold();

        limiter.close();

        assertThat(next.done().await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(next.got()).isFalse();
    }

    @Test
    void dropping_what_is_held_lets_a_request_waiting_for_its_turn_go_without_a_slot() throws InterruptedException {
        ConcurrencyLimiter limiter = paced(1);
        limiter.acquire();
        Took next = takeASlotElsewhere(limiter);
        next.waitingOutTheHold();

        limiter.dropWhatIsHeld();

        assertThat(next.done().await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(next.got()).isFalse();

        AtomicLong clock = new AtomicLong();
        ConcurrencyLimiter full = new ConcurrencyLimiter(EngineSettings.defaults()
                .withoutConcurrency().withMostRequestsPerMinute(6000), clock::get);
        full.acquire();
        clock.addAndGet(Duration.ofMillis(50).toNanos());
        Took waiting = takeASlotElsewhere(full);
        full.dropWhatIsHeld();
        assertThat(waiting.done().await(200, TimeUnit.MILLISECONDS))
                .describedAs("waiting for a slot, its turn already come").isFalse();
        full.release();
        assertThat(waiting.done().await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(waiting.got()).isTrue();
    }

    @Test
    void the_wait_for_a_turn_counts_those_before_it() throws InterruptedException {
        AtomicLong clock = new AtomicLong(1_000);
        ConcurrencyLimiter limiter = new ConcurrencyLimiter(
                EngineSettings.defaults().withMostRequestsPerMinute(600), clock::get);
        assertThat(limiter.untilItsTurn()).isZero();

        limiter.handedOver();
        assertThat(limiter.untilItsTurn())
                .describedAs("its turn is now; one more would come a tenth of a second after it")
                .isEqualTo(Duration.ofMillis(100));
        assertThat(limiter.acquire()).isTrue();
        limiter.handedOver();
        limiter.handedOver();
        assertThat(limiter.untilItsTurn()).isEqualTo(Duration.ofMillis(300));

        clock.addAndGet(Duration.ofMillis(100).toNanos());
        limiter.notGoing();
        assertThat(limiter.untilItsTurn()).isEqualTo(Duration.ofMillis(100));

        ConcurrencyLimiter unpaced = limiter(1, 4, 16);
        unpaced.handedOver();
        unpaced.acquire();
        unpaced.handedOver();
        assertThat(unpaced.untilItsTurn()).describedAs("no rate, no turns").isZero();
    }

    @ParameterizedTest
    @ValueSource(longs = {Long.MIN_VALUE + 5, -1, Long.MAX_VALUE - 5})
    void the_first_turn_is_now_whatever_the_clock(long start) throws InterruptedException {
        AtomicLong clock = new AtomicLong(start);
        ConcurrencyLimiter limiter = new ConcurrencyLimiter(
                EngineSettings.defaults().withMostRequestsPerMinute(600), clock::get);

        goes(limiter);
        assertThat(limiter.untilItsTurn()).isEqualTo(Duration.ofMillis(100));

        clock.addAndGet(Duration.ofMillis(100).toNanos());
        assertThat(limiter.untilItsTurn()).isZero();
        goes(limiter);
    }

    private record Took(CountDownLatch done, AtomicBoolean took, Thread thread) {

        boolean got() {
            return took.get();
        }

        void waitingOutTheHold() {
            long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
            Thread.State state = thread.getState();
            while (state != Thread.State.TIMED_WAITING) {
                if (System.nanoTime() - deadline > 0) {
                    fail("the thread was not waiting out the hold after ten seconds: it is "
                            + state);
                }
                Thread.onSpinWait();
                state = thread.getState();
            }
        }
    }

    private static Took takeASlotElsewhere(ConcurrencyLimiter limiter) {
        CountDownLatch done = new CountDownLatch(1);
        AtomicBoolean took = new AtomicBoolean();
        Thread thread = Thread.ofVirtual().unstarted(() -> {
            try {
                took.set(limiter.acquire());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                done.countDown();
            }
        });
        Took taking = new Took(done, took, thread);
        thread.start();
        return taking;
    }

    private static void useEverySlot(ConcurrencyLimiter limiter) throws InterruptedException {
        int slots = limiter.limit();
        for (int i = 0; i < slots; i++) {
            limiter.acquire();
        }
        limiter.observe(FAST, false);
        for (int i = 0; i < slots; i++) {
            limiter.release();
        }
    }

    @ParameterizedTest(name = "{0}, slowdown factor {1}: limit {4}")
    @MethodSource("slowdownFactors")
    void the_slowdown_factor_decides_whether_a_slower_answer_lowers_the_limit(String setting, double factor,
            long answersBefore, long answerAfter, int expectedLimit, String why) {
        ConcurrencyLimiter limiter = new ConcurrencyLimiter(EngineSettings.defaults()
                .withConcurrency(1, 4, 16)
                .withSlowdownFactor(factor));
        for (int i = 0; i < 5; i++) {
            limiter.observe(answersBefore, false);
        }

        limiter.observe(answerAfter, false);

        assertThat(limiter.limit()).describedAs(why).isEqualTo(expectedLimit);
    }

    static Stream<Arguments> slowdownFactors() {
        return Stream.of(
                Arguments.of("forgiving", 1_000.0, FAST, SLOW, 4,
                        "the same answer lowers the limit at the usual setting, and an API "
                                + "that is simply uneven rather than struggling is what this is for"),
                Arguments.of("strict", 1.01, USUAL, USUAL * 2, 3,
                        "told to be strict, the engine backs off where it would have carried on"));
    }

    private static void goes(ConcurrencyLimiter limiter) {
        limiter.handedOver();
        assertTimeoutPreemptively(Duration.ofSeconds(5),
                () -> assertThat(limiter.acquire()).isTrue());
    }

    private static ConcurrencyLimiter paced(int perMinute) {
        return new ConcurrencyLimiter(
                EngineSettings.defaults().withMostRequestsPerMinute(perMinute));
    }

    private static ConcurrencyLimiter limiter(int minimum, int initial, int maximum) {
        return new ConcurrencyLimiter(
                EngineSettings.defaults().withConcurrency(minimum, initial, maximum));
    }
}
