package io.restest.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.event.Waited;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.TestCase;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.OperationId;
import io.restest.core.settings.LengthOfTime;
import io.restest.core.settings.ScheduleSettings;
import io.restest.core.settings.Settings;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ToldToWaitTest {

    private static final Instant START = Instant.parse("2026-10-29T10:00:00Z");

    private static final Instant DEADLINE = START.plus(Duration.ofHours(1));

    private static final OperationId CREATE = OperationId.synthesised(HttpMethod.POST, "/tans");
    private static final OperationId READ = OperationId.synthesised(HttpMethod.GET, "/tans/{id}");
    private static final OperationId LIST = OperationId.synthesised(HttpMethod.GET, "/tans");

    private static final ScheduleSettings SETTINGS = settings(true, Duration.ofSeconds(1),
            Duration.ofSeconds(4));

    private final Clock clock = new Clock(START);

    @Test
    void a_429_without_a_header_waits_the_first_guess() {
        ToldToWait waits = watching(SETTINGS);

        assertThat(waits.settled(CREATE, reply(429, START))).isEmpty();

        assertThat(waits.ownWaitAllowsSending(CREATE)).isFalse();
        assertThat(waits.ownWaitAllowsSending(READ)).isTrue();
        assertThat(waits.wholeApiWaitsUntil()).isEmpty();
        clock.at(START.plusMillis(999));
        assertThat(waits.ownWaitAllowsSending(CREATE)).isFalse();
        clock.at(START.plusSeconds(1));
        assertThat(waits.ownWaitAllowsSending(CREATE)).isTrue();
    }

    @Test
    void the_guess_doubles_up_to_the_ceiling() {
        ToldToWait waits = watching(SETTINGS);
        List<Duration> lengths = new ArrayList<>();
        Instant at = START;
        for (int i = 0; i < 5; i++) {
            clock.at(at);
            waits.settled(CREATE, reply(429, at));
            lengths.add(Duration.between(at, waits.soonestEnd().orElseThrow()));
            at = waits.soonestEnd().orElseThrow();
        }

        assertThat(lengths).containsExactly(Duration.ofSeconds(1), Duration.ofSeconds(2),
                Duration.ofSeconds(4), Duration.ofSeconds(4), Duration.ofSeconds(4));
    }

    @Test
    void only_an_answer_sent_after_the_wait_brings_the_guess_back() {
        ToldToWait waits = watching(SETTINGS);
        waits.settled(CREATE, reply(429, START));
        Instant afterTheFirst = START.plusSeconds(1);
        clock.at(afterTheFirst);
        waits.settled(CREATE, reply(429, afterTheFirst));
        Instant afterTheSecond = afterTheFirst.plusSeconds(2);
        clock.at(afterTheSecond);

        // Sent before the second wait was over, and arriving after it: it had not heard of it.
        waits.settled(CREATE, reply(201, afterTheFirst.plusMillis(500)));
        waits.settled(CREATE, reply(429, afterTheSecond));
        assertThat(waits.soonestEnd()).contains(afterTheSecond.plusSeconds(4));

        Instant afterTheThird = afterTheSecond.plusSeconds(4);
        clock.at(afterTheThird);
        waits.settled(CREATE, reply(201, afterTheThird));
        waits.settled(CREATE, reply(429, afterTheThird));
        assertThat(waits.soonestEnd()).contains(afterTheThird.plusSeconds(1));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(ints = {200, 400, 404, 500, 503})
    void any_answer_without_a_wait_sent_after_the_wait_brings_the_guess_back(int status) {
        ToldToWait waits = watching(SETTINGS);
        waits.settled(CREATE, reply(429, START));
        Instant over = START.plusSeconds(1);
        clock.at(over);

        waits.settled(CREATE, reply(status, over));
        waits.settled(CREATE, reply(429, over));

        assertThat(waits.soonestEnd()).contains(over.plusSeconds(1));
    }

    @Test
    void a_503_with_a_header_brings_no_guess_back() {
        ToldToWait waits = watching(SETTINGS);
        waits.settled(CREATE, reply(429, START));
        Instant over = START.plusSeconds(1);
        clock.at(over);
        waits.settled(CREATE, reply(503, over, "Retry-After", "0"));

        waits.settled(CREATE, reply(429, over));

        assertThat(waits.soonestEnd()).contains(over.plusSeconds(2));
    }

    @Test
    void no_reply_says_nothing_and_brings_no_guess_back() {
        ToldToWait waits = watching(SETTINGS);
        waits.settled(CREATE, reply(429, START));
        clock.at(START.plusSeconds(1));
        waits.settled(CREATE, Interaction.transportFailure(testCase(CREATE), request(),
                "connection reset", START.plusSeconds(1), Duration.ZERO));
        waits.settled(CREATE, reply(429, START.plusSeconds(1)));

        assertThat(waits.soonestEnd()).contains(START.plusSeconds(3));
    }

    @Test
    void a_stated_wait_is_obeyed_and_the_guess_stays_where_it_was() {
        ToldToWait waits = watching(SETTINGS);
        waits.settled(CREATE, reply(429, START, "Retry-After", "10"));
        assertThat(waits.soonestEnd()).contains(START.plusSeconds(10));

        Instant later = START.plusSeconds(10);
        clock.at(later);
        waits.settled(CREATE, reply(429, later));
        assertThat(waits.soonestEnd()).contains(later.plusSeconds(1));
    }

    @Test
    void a_503_waits_only_with_a_header() {
        ToldToWait waits = watching(SETTINGS);

        waits.settled(CREATE, reply(503, START));
        assertThat(waits.ownWaitAllowsSending(CREATE)).isTrue();
        waits.settled(CREATE, reply(503, START, "Retry-After", "soon"));
        assertThat(waits.ownWaitAllowsSending(CREATE)).isTrue();

        waits.settled(CREATE, reply(503, START, "Retry-After", "5"));
        assertThat(waits.ownWaitAllowsSending(CREATE)).isFalse();
        assertThat(waits.soonestEnd()).contains(START.plusSeconds(5));
    }

    @Test
    void a_refusal_sent_before_the_wait_moves_its_end_later_only() {
        ToldToWait waits = watching(SETTINGS);
        waits.settled(CREATE, reply(429, START, "Retry-After", "5"));
        Instant sentBefore = START.minusMillis(10);

        waits.settled(CREATE, reply(429, sentBefore));
        waits.settled(CREATE, reply(429, sentBefore, "Retry-After", "2"));
        assertThat(waits.soonestEnd()).contains(START.plusSeconds(5));

        waits.settled(CREATE, reply(429, sentBefore, "Retry-After", "8"));
        assertThat(waits.soonestEnd()).contains(START.plusSeconds(8));
        assertThat(summary(waits).operations()).singleElement()
                .extracting(Waited.ForOperation::times).isEqualTo(1L);
    }

    @Test
    void a_second_operation_makes_the_whole_api_wait_and_holds_the_engine() {
        ToldToWait waits = watching(SETTINGS);
        assertThat(waits.settled(CREATE, reply(429, START))).isEmpty();

        clock.at(START.plusMillis(200));
        Optional<Duration> hold = waits.settled(READ, reply(429, START.plusMillis(100)));

        assertThat(hold).contains(Duration.ofSeconds(1));
        assertThat(waits.wholeApiWaitsUntil()).contains(START.plusMillis(1200));
        assertThat(waits.ownWaitAllowsSending(LIST))
                .describedAs("whether the whole API waits is a question of its own").isTrue();
    }

    @Test
    void the_whole_api_doubles_its_own_wait() {
        ToldToWait waits = watching(settings(true, Duration.ofSeconds(1), Duration.ofSeconds(60)));
        waits.settled(CREATE, reply(429, START));
        waits.settled(READ, reply(429, START));
        Instant over = START.plusSeconds(1);
        clock.at(over);

        // Both operations' own waits are over too; one is told again, then the other.
        waits.settled(CREATE, reply(429, over));
        Optional<Duration> hold = waits.settled(READ, reply(429, over));

        assertThat(hold).contains(Duration.ofSeconds(2));
        assertThat(summary(waits).wholeApi().times()).isEqualTo(2);
    }

    @Test
    void a_later_moment_moves_the_whole_apis_wait() {
        ToldToWait waits = watching(SETTINGS);
        waits.settled(CREATE, reply(429, START));
        waits.settled(READ, reply(429, START));

        Optional<Duration> hold = waits.settled(LIST,
                reply(429, START.minusMillis(5), "Retry-After", "30"));

        assertThat(hold).contains(Duration.ofSeconds(30));
        assertThat(waits.wholeApiWaitsUntil()).contains(START.plusSeconds(30));
        assertThat(waits.settled(LIST, reply(429, START.minusMillis(5), "Retry-After", "3")))
                .describedAs("a shorter one changes nothing").isEmpty();
    }

    @Test
    void an_ordinary_answer_makes_nobody_else_wait() {
        ToldToWait waits = watching(SETTINGS);
        waits.settled(CREATE, reply(429, START));

        assertThat(waits.settled(READ, reply(200, START))).isEmpty();
        assertThat(waits.ownWaitAllowsSending(READ)).isTrue();
        assertThat(waits.wholeApiWaitsUntil()).isEmpty();
    }

    @Test
    void a_hostile_header_never_fails_and_no_wait_outlasts_the_run() {
        ToldToWait waits = watching(SETTINGS);
        for (String value : List.of("100000000000000000", "9223372036854775807",
                "99999999999999999999999", "Fri, 31 Dec 9999 23:59:59 GMT", "-1", "\u0000")) {
            waits.settled(CREATE, reply(429, START.minusSeconds(1), "Retry-After", value));
            waits.settled(READ, reply(503, START.minusSeconds(1), "Retry-After", value));
        }

        assertThat(waits.soonestEnd()).hasValueSatisfying(end ->
                assertThat(end).isBeforeOrEqualTo(DEADLINE));
        assertThat(waits.wholeApiWaitsUntil()).contains(DEADLINE);
    }

    @Test
    void switched_off_nothing_waits_and_nothing_is_said() {
        ToldToWait waits = watching(settings(false, Duration.ofSeconds(1),
                Duration.ofSeconds(4)));

        assertThat(waits.settled(CREATE, reply(429, START, "Retry-After", "30"))).isEmpty();
        assertThat(waits.settled(READ, reply(429, START))).isEmpty();
        assertThat(waits.ownWaitAllowsSending(CREATE)).isTrue();
        assertThat(waits.wholeApiWaitsUntil()).isEmpty();
        assertThat(waits.summary()).isEmpty();
    }

    @Test
    void a_run_never_told_to_wait_says_so() {
        ToldToWait waits = watching(SETTINGS);
        waits.settled(CREATE, reply(200, START));

        assertThat(waits.summary()).contains(Waited.never());
    }

    @Test
    void the_summary_counts_waits_turns_skipped_and_time_until_sending_stopped() {
        ToldToWait waits = watching(SETTINGS);
        waits.settled(CREATE, reply(429, START));
        waits.ownWaitAllowsSending(CREATE);
        waits.ownWaitAllowsSending(CREATE);
        Instant second = START.plusSeconds(1);
        clock.at(second);
        waits.settled(CREATE, reply(429, second, "Retry-After", "10"));
        waits.ownWaitAllowsSending(CREATE);
        clock.at(second.plusSeconds(3));
        waits.stoppedSending();
        // Heard after sending stopped: counted nowhere.
        waits.settled(READ, reply(429, second.plusSeconds(3)));
        waits.idleWhileWaiting(Duration.ofMillis(700));

        Waited said = summary(waits);

        assertThat(said.operations()).containsExactly(new Waited.ForOperation(CREATE, 2, 1,
                Duration.ofSeconds(4), 3));
        assertThat(said.wholeApi()).isEqualTo(new Waited.WholeApi(0, Duration.ZERO));
        assertThat(said.idle()).isEqualTo(Duration.ofMillis(700));
    }

    @Test
    void nothing_heard_once_the_time_is_up_begins_a_wait() {
        ToldToWait waits = watching(SETTINGS);
        waits.settled(READ, reply(429, START, "Retry-After", "7200"));
        assertThat(waits.ownWaitAllowsSending(READ)).isFalse();

        // The time is up, and with it the wait. A request sent at that very moment is refused in
        // the same words, and the first refusals of two other operations arrive with it and after.
        clock.at(DEADLINE);
        assertThat(waits.settled(READ, reply(429, DEADLINE, "Retry-After", "7200"))).isEmpty();
        assertThat(waits.settled(CREATE, reply(429, DEADLINE.minusMillis(5)))).isEmpty();
        clock.at(DEADLINE.plusMillis(1));
        assertThat(waits.settled(LIST, reply(503, DEADLINE.minusMillis(5), "Retry-After", "5")))
                .isEmpty();
        waits.stoppedSending();

        Waited said = summary(waits);
        assertThat(said.operations())
                .describedAs("one wait, an hour long, and nothing begun once the time was up")
                .containsExactly(new Waited.ForOperation(READ, 1, 1, Duration.ofHours(1), 1));
        assertThat(said.wholeApi()).isEqualTo(new Waited.WholeApi(0, Duration.ZERO));
    }

    @Test
    void the_soonest_end_is_the_earliest_end_of_any_wait_the_whole_apis_included() {
        ToldToWait waits = watching(SETTINGS);
        assertThat(waits.soonestEnd()).isEmpty();
        waits.settled(CREATE, reply(429, START, "Retry-After", "20"));
        waits.settled(READ, reply(429, START, "Retry-After", "5"));

        assertThat(waits.soonestEnd()).contains(START.plusSeconds(5));
        clock.at(START.plusSeconds(6));
        assertThat(waits.soonestEnd()).contains(START.plusSeconds(20));
    }

    @Test
    void refusals_settled_at_once_begin_one_wait() throws InterruptedException {
        ToldToWait waits = watching(SETTINGS);
        CountDownLatch go = new CountDownLatch(1);
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < 16; i++) {
            threads.add(Thread.ofPlatform().start(() -> {
                try {
                    go.await();
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                    return;
                }
                waits.settled(CREATE, reply(429, START));
            }));
        }
        go.countDown();
        // The thread that decides asks all the while, as the run's does.
        for (int i = 0; i < 1_000; i++) {
            waits.ownWaitAllowsSending(CREATE);
            waits.wholeApiWaitsUntil();
        }
        for (Thread thread : threads) {
            thread.join();
        }

        assertThat(summary(waits).operations()).singleElement()
                .extracting(Waited.ForOperation::times).isEqualTo(1L);
        assertThat(waits.soonestEnd()).contains(START.plusSeconds(1));
        assertThat(waits.wholeApiWaitsUntil()).isEmpty();
    }

    private ToldToWait watching(ScheduleSettings settings) {
        return ToldToWait.watching(settings, DEADLINE, clock);
    }

    private static Waited summary(ToldToWait waits) {
        return waits.summary().orElseThrow();
    }

    private static ScheduleSettings settings(boolean wait, Duration first, Duration longest) {
        return Settings.from(Map.of("schedule.waitWhenToldTo", String.valueOf(wait),
                "schedule.firstGuessedWait", LengthOfTime.written(first),
                "schedule.longestGuessedWait", LengthOfTime.written(longest))).schedule();
    }

    private static Interaction reply(int status, Instant sentAt, String... namesAndValues) {
        return RetryAfterTest.reply(status, sentAt, namesAndValues);
    }

    private static TestCase testCase(OperationId operation) {
        return TestCase.of(operation, List.of());
    }

    private static HttpRequestRecord request() {
        return HttpRequestRecord.of(HttpMethod.POST, "http://localhost/tans");
    }

    private static final class Clock implements InstantSource {

        private final AtomicReference<Instant> now;

        Clock(Instant start) {
            this.now = new AtomicReference<>(start);
        }

        void at(Instant moment) {
            now.set(moment);
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    }
}
