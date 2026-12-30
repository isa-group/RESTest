package io.restest.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.execution.Header;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.HttpResponseRecord;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.InteractionOutcome;
import io.restest.core.execution.StatusLine;
import io.restest.core.execution.TestCase;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.OperationId;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RetryAfterTest {

    private static final Instant NOW = Instant.parse("2026-10-29T10:00:00Z");

    private static final Instant LATEST = NOW.plus(Duration.ofHours(1));

    @Test
    void a_number_of_seconds_is_a_wait_of_that_many_seconds() {
        assertThat(RetryAfter.until(reply("Retry-After", "30"), NOW, LATEST))
                .contains(NOW.plusSeconds(30));
        assertThat(RetryAfter.until(reply("Retry-After", "  7 "), NOW, LATEST))
                .contains(NOW.plusSeconds(7));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"Thu, 29 Oct 2026 10:00:45 GMT", "Thursday, 29-Oct-26 10:00:45 GMT",
            "Thu Oct 29 10:00:45 2026"})
    void a_moment_is_read_in_each_way_http_writes_one(String moment) {
        assertThat(RetryAfter.until(reply("Retry-After", moment), NOW, LATEST))
                .contains(NOW.plusSeconds(45));
    }

    @Test
    void a_moment_with_a_wrong_day_name_is_read_by_its_date() {
        // 29 October 2026 is a Thursday.
        for (String moment : List.of("Wed, 29 Oct 2026 10:00:45 GMT",
                "Wednesday, 29-Oct-26 10:00:45 GMT", "Wed Oct 29 10:00:45 2026")) {
            assertThat(RetryAfter.until(reply("Retry-After", moment), NOW, LATEST))
                    .describedAs(moment).contains(NOW.plusSeconds(45));
        }
    }

    @Test
    void an_asctime_day_of_one_digit_padded_with_a_space_is_read() {
        Instant fifth = Instant.parse("2026-11-05T09:00:00Z");

        assertThat(RetryAfter.until(reply("Retry-After", "Thu Nov  5 09:00:30 2026"), fifth,
                fifth.plus(Duration.ofHours(1)))).contains(fifth.plusSeconds(30));
    }

    @Test
    void a_two_digit_year_over_fifty_years_ahead_is_in_the_century_before() {
        // 1994, not 2094: a wait of no time at all, never one past the end of the run.
        assertThat(RetryAfter.until(reply("Retry-After", "Sunday, 06-Nov-94 08:49:37 GMT"), NOW,
                LATEST)).contains(NOW);
    }

    @Test
    void a_moment_is_measured_from_the_replys_date() {
        // The API's clock is five minutes behind ours; it asks for twenty seconds.
        Interaction reply = reply("Date", "Thu, 29 Oct 2026 09:55:00 GMT",
                "Retry-After", "Thu, 29 Oct 2026 09:55:20 GMT");

        assertThat(RetryAfter.until(reply, NOW, LATEST)).contains(NOW.plusSeconds(20));
    }

    @Test
    void an_unreadable_date_falls_back_to_the_clock() {
        Interaction reply = reply("Date", "yesterday",
                "Retry-After", "Thu, 29 Oct 2026 10:00:20 GMT");

        assertThat(RetryAfter.until(reply, NOW, LATEST)).contains(NOW.plusSeconds(20));
    }

    @Test
    void a_moment_already_past_and_zero_are_a_wait_of_no_time() {
        assertThat(RetryAfter.until(reply("Retry-After", "Thu, 29 Oct 2026 09:00:00 GMT"), NOW,
                LATEST)).contains(NOW);
        assertThat(RetryAfter.until(reply("Retry-After", "0"), NOW, LATEST)).contains(NOW);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"86400", "100000000000000000", "9223372036854775807",
            "99999999999999999999999999", "Fri, 31 Dec 9999 23:59:59 GMT"})
    void a_wait_past_the_end_ends_with_the_run(String value) {
        assertThat(RetryAfter.until(reply("Retry-After", value), NOW, LATEST)).contains(LATEST);
    }

    @ParameterizedTest(name = "\"{0}\"")
    @ValueSource(strings = {"", "soon", "-5", "1.5", "1e3", "+30", "Thu, 32 Oct 2026 10:00:00 GMT",
            "Sunday, 06-Xyz-94 08:49:37 GMT", "Sun Nov 31 08:49:37 1994"})
    void what_cannot_be_read_is_as_if_the_header_were_not_there(String value) {
        assertThat(RetryAfter.until(reply("Retry-After", value), NOW, LATEST)).isEmpty();
    }

    @Test
    void a_reply_without_the_header_says_nothing() {
        assertThat(RetryAfter.until(reply(), NOW, LATEST)).isEmpty();
    }

    @Test
    void the_first_readable_header_counts() {
        assertThat(RetryAfter.until(reply("Retry-After", "later", "Retry-After", "12",
                "Retry-After", "40"), NOW, LATEST)).contains(NOW.plusSeconds(12));
    }

    @Test
    void a_run_past_its_end_waits_nothing() {
        assertThat(RetryAfter.until(reply("Retry-After", "30"), NOW, NOW.minusSeconds(1)))
                .contains(NOW);
    }

    @Test
    void the_headers_of_a_reply_cut_short_are_read() {
        Interaction cutShort = Interaction.malformedResponse(testCase(),
                HttpRequestRecord.of(HttpMethod.GET, "http://localhost/pets"),
                new InteractionOutcome.MalformedResponse("the reply stopped after 3 bytes",
                        Optional.of(StatusLine.of(503)), List.of(Header.of("Retry-After", "5")),
                        Optional.empty()),
                NOW, Duration.ZERO);

        assertThat(RetryAfter.until(cutShort, NOW, LATEST)).contains(NOW.plusSeconds(5));
    }

    private static Interaction reply(String... namesAndValues) {
        return reply(429, NOW, namesAndValues);
    }

    static Interaction reply(int status, Instant sentAt, String... namesAndValues) {
        List<Header> headers = new ArrayList<>();
        for (int i = 0; i < namesAndValues.length; i += 2) {
            headers.add(Header.of(namesAndValues[i], namesAndValues[i + 1]));
        }
        return Interaction.answered(testCase(),
                HttpRequestRecord.of(HttpMethod.GET, "http://localhost/pets"),
                new HttpResponseRecord(StatusLine.of(status), headers, Optional.empty()), sentAt,
                Duration.ZERO);
    }

    private static TestCase testCase() {
        return TestCase.of(OperationId.synthesised(HttpMethod.GET, "/pets"), List.of());
    }
}
