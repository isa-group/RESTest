package io.restest.report;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.event.RunEvent;
import io.restest.core.execution.Interaction;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class TimelineTest {

    private static final Instant START = Instant.parse("2026-10-25T10:00:00Z");

    private final Timeline timeline = new Timeline(60);

    @Test
    void a_minute_is_cut_into_sixty_intervals_of_a_second() {
        ran(Duration.ofMinutes(1), Duration.ofMinutes(1));

        assertThat(timeline.budget()).isEqualTo(Duration.ofMinutes(1));
        assertThat(timeline.interval()).isEqualTo(Duration.ofSeconds(1));
        assertThat(timeline.intervals()).hasSize(60);
        assertThat(timeline.startedAt()).isEqualTo(START);
    }

    @ParameterizedTest
    @CsvSource({"PT10S, PT0.167S, 60", "PT0.03S, PT0.001S, 30"})
    void an_interval_is_a_whole_millisecond_and_never_shorter_than_one(
            Duration budgetAndElapsed, Duration interval, int intervals) {
        ran(budgetAndElapsed, budgetAndElapsed);

        assertThat(timeline.interval()).isEqualTo(interval);
        assertThat(timeline.intervals()).hasSize(intervals);
    }

    @Test
    void a_run_given_centuries_is_cut_like_any_other() {
        Duration aThousandYears = Duration.ofDays(365L * 1_000);
        timeline.on(started(aThousandYears));
        completed(Runs.sentAt(START.plusSeconds(1), 200));
        timeline.on(finishedAfter(Duration.ofMinutes(1)));

        assertThat(timeline.interval()).isEqualTo(Duration.ofMillis(
                Math.ceilDiv(aThousandYears.toMillis(), 60)));
        assertThat(timeline.intervals()).containsExactly(new TreeMap<>(Map.of("2xx", 1)));
    }

    @Test
    void the_number_of_intervals_is_what_it_is_told() {
        Timeline four = new Timeline(4);
        four.on(started(Duration.ofMinutes(1)));
        four.on(finishedAfter(Duration.ofMinutes(1)));

        assertThat(four.interval()).isEqualTo(Duration.ofSeconds(15));
        assertThat(four.intervals()).hasSize(4);
    }

    @Test
    void a_reply_counts_where_its_request_was_sent() {
        timeline.on(started(Duration.ofMinutes(1)));
        completed(Runs.sentAt(START.plusMillis(500), 200));
        completed(Runs.sentAt(START.plusMillis(700), 404));
        completed(Runs.sentAt(START.plusMillis(900), 201));
        completed(Runs.sentAt(START.plusSeconds(30).plusMillis(200), 500));
        // Sent with half a second to go, and given up on five seconds later, after the time was up.
        completed(Runs.unansweredSentAt(START.plusSeconds(59).plusMillis(500),
                Duration.ofSeconds(5)));
        // Sent just before an interval ended, and answered in the next.
        completed(Runs.sentAt(START.plusMillis(990), Duration.ofMillis(210), 204));
        timeline.on(finishedAfter(Duration.ofSeconds(65)));

        List<SortedMap<String, Integer>> intervals = timeline.intervals();
        assertThat(intervals).hasSize(60);
        assertThat(intervals.get(0)).containsExactly(Map.entry("2xx", 3), Map.entry("4xx", 1));
        assertThat(intervals.get(30)).containsExactly(Map.entry("5xx", 1));
        assertThat(intervals.get(59)).containsExactly(Map.entry("noReply", 1));
        assertThat(intervals.get(1))
                .describedAs("an interval nothing came back in is shown, and is empty")
                .isEmpty();
    }

    @Test
    void an_interval_holds_its_start_and_not_its_end() {
        timeline.on(started(Duration.ofMinutes(1)));
        completed(Runs.sentAt(START.plusSeconds(1), 200));
        completed(Runs.sentAt(START.minusMillis(5), 201));
        completed(Runs.sentAt(START.plusSeconds(60), 202));
        completed(Runs.sentAt(START.plusSeconds(75), 203));
        timeline.on(finishedAfter(Duration.ofSeconds(80)));

        List<SortedMap<String, Integer>> intervals = timeline.intervals();
        assertThat(intervals.get(0)).containsExactly(Map.entry("2xx", 1));
        assertThat(intervals.get(1)).containsExactly(Map.entry("2xx", 1));
        assertThat(intervals.get(59)).containsExactly(Map.entry("2xx", 2));
    }

    @Test
    void a_run_that_ends_early_shows_only_what_it_used() {
        ran(Duration.ofMinutes(1), Duration.ofSeconds(15));

        assertThat(timeline.intervals())
                .describedAs("the interval beginning at 15 s began as the run ended, not before")
                .hasSize(15);

        Timeline cutShort = new Timeline(60);
        cutShort.on(started(Duration.ofMinutes(1)));
        cutShort.on(finishedAfter(Duration.ofMillis(15_001)));
        assertThat(cutShort.intervals()).hasSize(16);
    }

    @Test
    void the_intervals_reach_the_last_reply() {
        timeline.on(started(Duration.ofMinutes(1)));
        completed(Runs.sentAt(START.plusSeconds(8), 200));
        timeline.on(finishedAfter(Duration.ofSeconds(5)));

        assertThat(timeline.intervals()).hasSize(9);
    }

    @Test
    void a_reply_before_the_start_is_in_no_interval() {
        completed(Runs.sentAt(START.plusSeconds(1), 200));
        timeline.on(started(Duration.ofMinutes(1)));
        timeline.on(finishedAfter(Duration.ofMinutes(1)));

        assertThat(timeline.intervals()).hasSize(60)
                .allSatisfy(interval -> assertThat(interval).isEmpty());
    }

    @Test
    void a_second_start_is_ignored() {
        timeline.on(started(Duration.ofMinutes(1)));
        timeline.on(Runs.started(START.plusSeconds(30), Duration.ofSeconds(10)));
        timeline.on(finishedAfter(Duration.ofMinutes(1)));

        assertThat(timeline.startedAt()).isEqualTo(START);
        assertThat(timeline.interval()).isEqualTo(Duration.ofSeconds(1));
    }

    @Test
    void a_run_that_never_began_has_no_intervals() {
        completed(Runs.sentAt(START.plusSeconds(1), 200));
        timeline.on(finishedAfter(Duration.ofSeconds(12)));

        assertThat(timeline.budget()).isEqualTo(Duration.ZERO);
        assertThat(timeline.interval()).isEqualTo(Duration.ZERO);
        assertThat(timeline.intervals()).isEmpty();
        assertThat(timeline.startedAt()).isEqualTo(START);
    }

    private void ran(Duration budget, Duration took) {
        timeline.on(started(budget));
        timeline.on(finishedAfter(took));
    }

    private static RunEvent.RunStarted started(Duration budget) {
        return Runs.started(START, budget);
    }

    private static RunEvent.RunFinished finishedAfter(Duration took) {
        return new RunEvent.RunFinished(START.plus(took), took, Runs.engine());
    }

    private void completed(Interaction interaction) {
        timeline.on(new RunEvent.InteractionCompleted(
                interaction.sentAt().plus(interaction.elapsed()), interaction));
    }
}
