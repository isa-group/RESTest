package io.restest.exec;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.execution.InteractionOutcome.TransportFailure.Wait;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.ConnectException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class TimedOutWaitingForTest {

    @ParameterizedTest(name = "{0}, connection open {1}: {2}")
    @MethodSource("timeouts")
    void a_timeout_is_a_wait_for_the_reply_with_a_connection_open_and_for_the_connection_without_one(
            InterruptedIOException timeout, boolean connected, Wait wait) {
        assertThat(OkHttpEngine.timedOutWaitingFor(timeout, connected)).contains(wait);
    }

    static Stream<Arguments> timeouts() {
        return Stream.of(
                Arguments.of(new SocketTimeoutException("read timed out"), true, Wait.REPLY),
                Arguments.of(new SocketTimeoutException("connect timed out"), false, Wait.CONNECTION),
                Arguments.of(new InterruptedIOException("call timed out"), true, Wait.REPLY),
                Arguments.of(new InterruptedIOException("call timed out"), false, Wait.CONNECTION));
    }

    @Test
    void an_interrupted_thread_is_not_a_timeout() {
        Thread.currentThread().interrupt();
        try {
            assertThat(OkHttpEngine.timedOutWaitingFor(
                    new InterruptedIOException("interrupted"), true)).isEmpty();
        } finally {
            Thread.interrupted();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("failuresOtherThanTimeouts")
    void other_failures_are_no_timeout(Exception failure) {
        assertThat(OkHttpEngine.timedOutWaitingFor(failure, true)).isEmpty();
        assertThat(OkHttpEngine.timedOutWaitingFor(failure, false)).isEmpty();
    }

    static Stream<Exception> failuresOtherThanTimeouts() {
        return Stream.of(
                new ConnectException("Failed to connect to localhost/127.0.0.1:1"),
                new UnknownHostException("nowhere.invalid"),
                new SocketException("Connection reset"),
                new IOException("unexpected end of stream on http://localhost:9966/..."),
                new IllegalStateException("something of RESTest's own went wrong"));
    }
}
