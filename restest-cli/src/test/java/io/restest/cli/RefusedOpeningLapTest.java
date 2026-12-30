package io.restest.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.event.Unauthorized;
import java.time.Instant;
import java.time.InstantSource;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class RefusedOpeningLapTest {

    private static final Instant NOW = Instant.parse("2026-10-28T12:00:00Z");

    private static final InstantSource CLOCK = InstantSource.fixed(NOW);

    @Test
    void a_lap_answered_401_throughout_is_refused_once_it_has_settled() {
        RefusedOpeningLap lap = RefusedOpeningLap.watching(true, CLOCK);
        sendInTheLap(lap, 3);
        lap.lapIsOver();
        lap.settled(Optional.of(401), true);
        lap.settled(Optional.of(401), true);

        assertThat(lap.refused()).describedAs("one request of the lap is still on its way")
                .isEmpty();

        lap.settled(Optional.of(401), true);
        assertThat(lap.refused()).contains(new Unauthorized(NOW, 3));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("everyAnswerButA401")
    void any_answer_but_a_401_or_no_reply_rules_the_stop_out(Optional<Integer> status) {
        RefusedOpeningLap lap = RefusedOpeningLap.watching(true, CLOCK);
        sendInTheLap(lap, 2);
        lap.lapIsOver();
        lap.settled(Optional.of(401), true);
        lap.settled(status, true);

        assertThat(lap.refused()).isEmpty();
    }

    static Stream<Optional<Integer>> everyAnswerButA401() {
        return Stream.concat(IntStream.of(200, 201, 302, 400, 403, 404, 500).mapToObj(Optional::of),
                Stream.of(Optional.empty()));
    }

    @Test
    void an_answer_but_a_401_after_the_lap_rules_the_stop_out_and_no_reply_does_not() {
        RefusedOpeningLap refusedAfter = RefusedOpeningLap.watching(true, CLOCK);
        sendInTheLap(refusedAfter, 2);
        refusedAfter.lapIsOver();
        refusedAfter.settled(Optional.of(401), true);
        refusedAfter.settled(Optional.empty(), false);
        refusedAfter.settled(Optional.of(401), false);
        refusedAfter.settled(Optional.of(401), true);
        assertThat(refusedAfter.refused()).isPresent();

        RefusedOpeningLap acceptedAfter = RefusedOpeningLap.watching(true, CLOCK);
        sendInTheLap(acceptedAfter, 2);
        acceptedAfter.lapIsOver();
        acceptedAfter.settled(Optional.of(401), true);
        acceptedAfter.settled(Optional.of(200), false);
        acceptedAfter.settled(Optional.of(401), true);
        assertThat(acceptedAfter.refused()).isEmpty();
    }

    @Test
    void a_lap_nothing_answered_is_never_refused_by_a_later_401() {
        RefusedOpeningLap lap = RefusedOpeningLap.watching(true, CLOCK);
        sendInTheLap(lap, 2);
        lap.lapIsOver();
        lap.settled(Optional.empty(), true);
        lap.settled(Optional.empty(), true);
        assertThat(lap.refused()).isEmpty();

        lap.settled(Optional.of(401), false);
        assertThat(lap.refused())
                .describedAs("a 401 that comes after the decision was given changes nothing")
                .isEmpty();
    }

    @Test
    void nothing_is_refused_before_the_lap_is_over_with_no_lap_or_switched_off() {
        RefusedOpeningLap notOver = RefusedOpeningLap.watching(true, CLOCK);
        sendInTheLap(notOver, 1);
        notOver.settled(Optional.of(401), true);
        assertThat(notOver.refused()).describedAs("the lap is still going").isEmpty();
        notOver.lapIsOver();
        assertThat(notOver.refused()).isPresent();

        RefusedOpeningLap sentNothing = RefusedOpeningLap.watching(true, CLOCK);
        sentNothing.lapIsOver();
        sentNothing.settled(Optional.of(401), false);
        assertThat(sentNothing.refused()).isEmpty();

        RefusedOpeningLap switchedOff = RefusedOpeningLap.watching(false, CLOCK);
        sendInTheLap(switchedOff, 1);
        switchedOff.lapIsOver();
        switchedOff.settled(Optional.of(401), true);
        assertThat(switchedOff.refused()).isEmpty();
    }

    @Test
    void a_lap_is_never_seen_refused_while_its_last_200_settles_on_another_thread() throws InterruptedException {
        // The 200 settles on a thread of its own while the deciding thread keeps asking. Were the
        // 200 counted as settled before it was counted as something else, a question asked in
        // between would see a lap refused whole.
        for (int attempt = 0; attempt < 2_000; attempt++) {
            RefusedOpeningLap lap = lapWithOneUnsettled(16);
            CountDownLatch go = new CountDownLatch(1);
            Thread last = startSettling200After(go, lap);
            go.countDown();
            Optional<Unauthorized> said = lap.refused();
            while (said.isEmpty() && last.isAlive()) {
                said = lap.refused();
            }
            last.join();
            assertThat(said.isPresent() ? said : lap.refused())
                    .describedAs("attempt %d", attempt).isEmpty();
        }
    }

    private static RefusedOpeningLap lapWithOneUnsettled(int requests) {
        RefusedOpeningLap lap = RefusedOpeningLap.watching(true, CLOCK);
        sendInTheLap(lap, requests);
        lap.lapIsOver();
        for (int i = 0; i < requests - 1; i++) {
            lap.settled(Optional.of(401), true);
        }
        return lap;
    }

    private static Thread startSettling200After(CountDownLatch go, RefusedOpeningLap lap) {
        return Thread.ofPlatform().start(() -> {
            try {
                go.await();
            } catch (InterruptedException stopped) {
                return;
            }
            lap.settled(Optional.of(200), true);
        });
    }

    private static void sendInTheLap(RefusedOpeningLap lap, int requests) {
        for (int i = 0; i < requests; i++) {
            lap.sentInTheLap();
        }
    }
}
