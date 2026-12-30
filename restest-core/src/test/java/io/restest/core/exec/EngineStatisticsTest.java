package io.restest.core.exec;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class EngineStatisticsTest {

    @Test
    void none_has_no_requests_and_a_zero_idle_fraction_busy_time_and_mean_response_time() {
        EngineStatistics none = EngineStatistics.none();

        assertThat(none.requestsSent()).isZero();
        assertThat(none.idleFraction()).isZero();
        assertThat(none.busy()).isEqualTo(Duration.ZERO);
        assertThat(none.meanResponseTime()).isEqualTo(Duration.ZERO);
    }

    @Test
    void idle_and_busy_split_the_wall_clock() {
        EngineStatistics statistics = new EngineStatistics(10, Duration.ofSeconds(20),
                Duration.ofSeconds(5), Duration.ofSeconds(30), 4, 8);

        assertThat(statistics.idleFraction()).isEqualTo(0.25);
        assertThat(statistics.busy()).isEqualTo(Duration.ofSeconds(15));
    }

    @Test
    void mean_response_time_is_derived_from_the_total() {
        EngineStatistics statistics = new EngineStatistics(4, Duration.ofSeconds(10),
                Duration.ZERO, Duration.ofSeconds(20), 4, 4);

        assertThat(statistics.totalResponseTime()).isGreaterThan(statistics.wallClock());
        assertThat(statistics.meanResponseTime()).isEqualTo(Duration.ofSeconds(5));
    }

    @Test
    void idle_time_beyond_the_wall_clock_is_refused() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new EngineStatistics(1, Duration.ofSeconds(1),
                        Duration.ofSeconds(2), Duration.ZERO, 1, 1))
                .withMessageContaining("cannot exceed the wall clock");
    }

    @Test
    void idle_keeping_to_the_rate_beyond_the_idle_time_is_refused() {
        EngineStatistics kept = new EngineStatistics(10, Duration.ofSeconds(10),
                Duration.ofSeconds(8), Duration.ofSeconds(2), 1, 4, Duration.ofSeconds(7));

        assertThat(kept.idleKeepingToTheRate()).isEqualTo(Duration.ofSeconds(7));
        assertThat(EngineStatistics.none().idleKeepingToTheRate())
                .describedAs("an engine that keeps to no rate").isZero();
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new EngineStatistics(10, Duration.ofSeconds(10),
                        Duration.ofSeconds(8), Duration.ofSeconds(2), 1, 4, Duration.ofSeconds(9)))
                .withMessageContaining("cannot exceed the idle time");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new EngineStatistics(10, Duration.ofSeconds(10),
                        Duration.ofSeconds(8), Duration.ofSeconds(2), 1, 4, Duration.ofSeconds(-1)))
                .withMessageContaining("idleKeepingToTheRate");
    }

    @Test
    void negative_counts_and_durations_are_refused() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new EngineStatistics(-1, Duration.ZERO, Duration.ZERO,
                        Duration.ZERO, 0, 0))
                .withMessageContaining("requestsSent");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new EngineStatistics(0, Duration.ofSeconds(-1), Duration.ZERO,
                        Duration.ZERO, 0, 0))
                .withMessageContaining("wallClock");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new EngineStatistics(0, Duration.ZERO, Duration.ZERO,
                        Duration.ZERO, -1, 0))
                .withMessageContaining("peakConcurrency");
    }

    @Test
    void to_string_states_the_idle_share() {
        EngineStatistics statistics = new EngineStatistics(2, Duration.ofSeconds(10),
                Duration.ofSeconds(1), Duration.ofSeconds(4), 2, 4);

        assertThat(statistics).hasToString(
                "EngineStatistics[2 requests in PT10S, idle 10%, mean response PT2S, "
                        + "peak concurrency 2, limit 4]");
    }
}
