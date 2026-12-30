package io.restest.core.exec;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class EngineSettingsTest {

    @Test
    void defaults_set_the_timeouts_concurrency_retention_and_user_agent() {
        EngineSettings settings = EngineSettings.defaults();

        assertThat(settings.connectTimeout()).isEqualTo(Duration.ofSeconds(10));
        assertThat(settings.readTimeout()).isEqualTo(Duration.ofSeconds(30));
        assertThat(settings.writeTimeout()).isEqualTo(Duration.ofSeconds(10));
        assertThat(settings.callTimeout())
                .describedAs("twice the read timeout, so a reply that has started arriving gets as "
                        + "long again to finish")
                .isEqualTo(Duration.ofSeconds(60));
        assertThat(settings.minConcurrency()).isEqualTo(1);
        assertThat(settings.initialConcurrency()).isEqualTo(4);
        assertThat(settings.maxConcurrency()).isEqualTo(16);
        assertThat(settings.maxRetainedResponseBytes())
                .isEqualTo(EngineSettings.DEFAULT_MAX_RETAINED_RESPONSE_BYTES);
        assertThat(settings.userAgent()).isEqualTo("RESTest/2.0");
    }

    @Test
    void redirects_are_not_followed_by_default() {
        assertThat(EngineSettings.defaults().followRedirects()).isFalse();
        assertThat(EngineSettings.defaults().withFollowRedirects(true).followRedirects()).isTrue();
    }

    @Test
    void with_methods_change_only_what_they_name() {
        EngineSettings changed = EngineSettings.defaults()
                .withReadTimeout(Duration.ofSeconds(5))
                .withUserAgent("RESTest/2.0 (smoke test)")
                .withMaxRetainedResponseBytes(64);

        assertThat(changed.readTimeout()).isEqualTo(Duration.ofSeconds(5));
        assertThat(changed.userAgent()).isEqualTo("RESTest/2.0 (smoke test)");
        assertThat(changed.maxRetainedResponseBytes()).isEqualTo(64);
        assertThat(changed.connectTimeout()).isEqualTo(EngineSettings.defaults().connectTimeout());
        assertThat(changed.maxConcurrency()).isEqualTo(EngineSettings.defaults().maxConcurrency());
    }

    @Test
    void without_concurrency_pins_the_range_to_one() {
        EngineSettings single = EngineSettings.defaults().withoutConcurrency();

        assertThat(single.minConcurrency()).isEqualTo(1);
        assertThat(single.initialConcurrency()).isEqualTo(1);
        assertThat(single.maxConcurrency()).isEqualTo(1);
    }

    @Test
    void impossible_concurrency_ranges_are_refused() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> EngineSettings.defaults().withConcurrency(0, 1, 4))
                .withMessageContaining("minConcurrency must be at least 1");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> EngineSettings.defaults().withConcurrency(4, 4, 2))
                .withMessageContaining("leaves no room");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> EngineSettings.defaults().withConcurrency(2, 9, 4))
                .withMessageContaining("outside the range");
    }

    @Test
    void a_call_timeout_shorter_than_the_read_or_connect_timeout_is_refused() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> EngineSettings.defaults().withReadTimeout(Duration.ofMinutes(2)))
                .withMessageContaining("readTimeout (2m) is longer than callTimeout (1m)");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> EngineSettings.defaults().withCallTimeout(Duration.ofSeconds(5)))
                .withMessageContaining("connectTimeout (10s) is longer than callTimeout (5s)");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> EngineSettings.defaults().withCallTimeout(Duration.ZERO))
                .withMessageContaining("callTimeout");
        assertThat(EngineSettings.defaults().withCallTimeout(Duration.ofSeconds(30)).callTimeout())
                .describedAs("as long as the longest wait inside it is long enough")
                .isEqualTo(Duration.ofSeconds(30));
    }

    @Test
    void non_positive_timeouts_are_refused() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> EngineSettings.defaults().withReadTimeout(Duration.ZERO))
                .withMessageContaining("readTimeout");
        assertThatIllegalArgumentException()
                .isThrownBy(() ->
                        EngineSettings.defaults().withConnectTimeout(Duration.ofSeconds(-1)))
                .withMessageContaining("connectTimeout");
        assertThatNullPointerException()
                .isThrownBy(() -> EngineSettings.defaults().withWriteTimeout(null));
    }

    @Test
    void the_rate_is_not_limited_by_default() {
        assertThat(EngineSettings.defaults().limitTheRate()).isFalse();
        assertThat(EngineSettings.defaults().mostRequestsPerMinute()).isEqualTo(600);
        assertThat(EngineSettings.defaults().timeBetweenRequests()).isEmpty();
    }

    @Test
    void most_requests_per_minute_gives_the_time_between_requests_rounded_up() {
        assertThat(EngineSettings.defaults().withMostRequestsPerMinute(600).timeBetweenRequests())
                .contains(Duration.ofMillis(100));
        assertThat(EngineSettings.defaults().withMostRequestsPerMinute(1).timeBetweenRequests())
                .contains(Duration.ofMinutes(1));
        assertThat(EngineSettings.defaults().withMostRequestsPerMinute(7).timeBetweenRequests())
                .describedAs("rounded up to the nanosecond, so that the rate is never exceeded")
                .contains(Duration.ofNanos(8_571_428_572L));
        assertThat(EngineSettings.defaults().withMostRequestsPerMinute(Integer.MAX_VALUE)
                .timeBetweenRequests())
                .hasValueSatisfying(gap -> assertThat(gap).isPositive());
    }

    @Test
    void most_requests_per_minute_below_one_is_refused_naming_the_switch() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> EngineSettings.defaults().withMostRequestsPerMinute(0))
                .withMessageContaining("mostRequestsPerMinute (0) must be at least 1")
                .withMessageContaining("engine.limitTheRate=false");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> EngineSettings.defaults().withMostRequestsPerMinute(-1))
                .withMessageContaining("at least 1");
    }

    @Test
    void zero_max_retained_response_bytes_and_a_blank_user_agent_are_refused() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> EngineSettings.defaults().withMaxRetainedResponseBytes(0))
                .withMessageContaining("nothing to judge");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> EngineSettings.defaults().withUserAgent("  "))
                .withMessageContaining("User-Agent");
    }
}
