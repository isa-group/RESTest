package io.restest.exec;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.http.Fault;
import io.restest.core.exec.EngineSettings;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.InteractionOutcome;
import io.restest.core.execution.Payload;
import io.restest.core.model.HttpMethod;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class EngineFaultsTest {

    private static final int LARGER_THAN_HELD_BACK = 32 * 1024 * 1024;

    private static WireMockServer api;

    @BeforeAll
    static void startTheStubApi() {
        api = new WireMockServer(options().dynamicPort());
        api.start();
    }

    @AfterAll
    static void stopTheStubApi() {
        api.stop();
    }

    @BeforeEach
    void resetTheStubApi() {
        api.resetAll();
    }

    @Test
    @DisplayName("a refused connection is reported, and the engine sends the next request")
    void a_refused_connection_is_reported() throws IOException {
        int nothingListening;
        try (ServerSocket closed = new ServerSocket(0)) {
            nothingListening = closed.getLocalPort();
        }
        api.stubFor(get(urlEqualTo("/after")).willReturn(aResponse().withStatus(200)));

        try (OkHttpEngine engine = new OkHttpEngine()) {
            Interaction refused = engine.send(Requests.testCase(HttpMethod.GET, "/gone"),
                    Requests.get("http://localhost:" + nothingListening + "/gone"));

            assertThat(refused.outcome()).isInstanceOf(InteractionOutcome.TransportFailure.class);
            assertThat(((InteractionOutcome.TransportFailure) refused.outcome()).reason())
                    .isNotBlank();
            assertThat(waitOf(refused)).describedAs("a refusal is no time limit running out")
                    .isEmpty();
            assertThat(engine.send(Requests.testCase(HttpMethod.GET, "/after"),
                    Requests.get(api.baseUrl() + "/after")).isAnswered()).isTrue();
        }
    }

    @Test
    @DisplayName("an API that never answers costs us the timeout, not the run")
    void a_read_timeout_is_reported() {
        api.stubFor(get(urlEqualTo("/slow")).willReturn(aResponse()
                .withStatus(200)
                .withFixedDelay(2000)));

        try (OkHttpEngine engine = new OkHttpEngine(
                EngineSettings.defaults().withReadTimeout(Duration.ofMillis(200)))) {
            Interaction interaction = engine.send(Requests.testCase(HttpMethod.GET, "/slow"),
                    Requests.get(api.baseUrl() + "/slow"));

            assertThat(interaction.isAnswered()).isFalse();
            assertThat(interaction.outcome().toString()).containsIgnoringCase("timeout");
            assertThat(waitOf(interaction))
                    .describedAs("the API had the request on an open connection and said nothing")
                    .contains(InteractionOutcome.TransportFailure.Wait.REPLY);
        }
    }

    @Test
    @DisplayName("a reply whose first line never finishes arriving is no reply once the whole "
            + "request has taken as long as it may")
    void a_status_line_that_never_finishes_is_no_reply() throws Exception {
        try (ServerSocket trickles = new ServerSocket(0)) {
            Thread server = Thread.ofVirtual().start(() -> trickle(trickles, "", "H"));
            Duration wait = Duration.ofMillis(500);
            EngineSettings settings = EngineSettings.defaults().withConnectTimeout(wait)
                    .withReadTimeout(wait).withWriteTimeout(wait)
                    .withCallTimeout(Duration.ofSeconds(1));
            try (OkHttpEngine engine = new OkHttpEngine(settings)) {
                Interaction interaction = engine.send(Requests.testCase(HttpMethod.GET, "/slow"),
                        Requests.get("http://localhost:" + trickles.getLocalPort() + "/slow"));

                assertThat(interaction.outcome())
                        .isInstanceOf(InteractionOutcome.TransportFailure.class);
                assertThat(waitOf(interaction))
                        .contains(InteractionOutcome.TransportFailure.Wait.REPLY);
            }
            server.join(Duration.ofSeconds(35));
        }
    }

    @Test
    @DisplayName("a connection that never finishes being made is a wait for a connection, not for "
            + "a reply")
    void a_connection_that_never_finishes_is_not_a_wait_for_a_reply() throws Exception {
        try (ServerSocket silent = new ServerSocket(0)) {
            try (OkHttpEngine engine = new OkHttpEngine(
                    EngineSettings.defaults().withReadTimeout(Duration.ofMillis(300)))) {
                Interaction interaction = engine.send(Requests.testCase(HttpMethod.GET, "/pets"),
                        Requests.get("https://127.0.0.1:" + silent.getLocalPort() + "/pets"));

                assertThat(interaction.outcome())
                        .isInstanceOf(InteractionOutcome.TransportFailure.class);
                assertThat(waitOf(interaction))
                        .contains(InteractionOutcome.TransportFailure.Wait.CONNECTION);
            }
        }
    }

    @Test
    @DisplayName("a redirection to an address that cannot be reached in time is a wait for a "
            + "connection, though the first address answered")
    void a_redirection_nowhere_is_a_wait_for_a_connection() throws Exception {
        try (ServerSocket silent = new ServerSocket(0);
                ServerSocket answersFirst = new ServerSocket()) {
            // Little kept unread on this side, so that the body is many times what both sides
            // hold back together - but not so little that it slows the body down.
            answersFirst.setReceiveBufferSize(64 * 1024);
            answersFirst.bind(new InetSocketAddress(0));
            Thread server = Thread.ofVirtual().start(() -> answerBeforeReading(answersFirst,
                    "HTTP/1.1 302 Found\r\n"
                            + "Location: https://127.0.0.1:" + silent.getLocalPort() + "/there\r\n"
                            + "Content-Length: 0\r\n"
                            + "Connection: close\r\n"
                            + "\r\n"));
            try (OkHttpEngine engine = new OkHttpEngine(EngineSettings.defaults()
                    .withReadTimeout(Duration.ofMillis(300)).withFollowRedirects(true))) {
                Interaction interaction = engine.send(Requests.testCase(HttpMethod.POST, "/moved"),
                        new HttpRequestRecord(HttpMethod.POST,
                                "http://localhost:" + answersFirst.getLocalPort() + "/moved",
                                List.of(), Optional.of(Payload.of(new byte[LARGER_THAN_HELD_BACK],
                                        "application/octet-stream"))));

                assertThat(waitOf(interaction))
                        .contains(InteractionOutcome.TransportFailure.Wait.CONNECTION);
            }
            server.join(Duration.ofSeconds(5));
        }
    }

    @Test
    @DisplayName("an API that hangs up without answering at all is reported")
    void an_empty_reply_is_reported() {
        api.stubFor(get(urlEqualTo("/nothing"))
                .willReturn(aResponse().withFault(Fault.EMPTY_RESPONSE)));

        try (OkHttpEngine engine = new OkHttpEngine()) {
            Interaction interaction = engine.send(Requests.testCase(HttpMethod.GET, "/nothing"),
                    Requests.get(api.baseUrl() + "/nothing"));

            assertThat(interaction.outcome())
                    .isInstanceOf(InteractionOutcome.TransportFailure.class);
            assertThat(waitOf(interaction)).describedAs("hanging up is no time limit running out")
                    .isEmpty();
        }
    }

    @Test
    @DisplayName("an API that sends nonsense instead of a reply is reported")
    void garbage_instead_of_a_reply_is_reported() {
        api.stubFor(get(urlEqualTo("/garbage"))
                .willReturn(aResponse().withFault(Fault.RANDOM_DATA_THEN_CLOSE)));

        try (OkHttpEngine engine = new OkHttpEngine()) {
            Interaction interaction = engine.send(Requests.testCase(HttpMethod.GET, "/garbage"),
                    Requests.get(api.baseUrl() + "/garbage"));

            assertThat(interaction.isAnswered()).isFalse();
            assertThat(waitOf(interaction)).isEmpty();
        }
    }

    @Test
    @DisplayName("a reply that stops halfway keeps its status, its headers and the part that arrived")
    void a_reply_that_stops_halfway_is_malformed_rather_than_lost() throws Exception {
        try (ServerSocket cutsOff = new ServerSocket(0)) {
            Thread server = Thread.ofVirtual().start(() -> serveHalfAReply(cutsOff));
            try (OkHttpEngine engine = new OkHttpEngine()) {
                Interaction interaction = engine.send(Requests.testCase(HttpMethod.GET, "/half"),
                        Requests.get("http://localhost:" + cutsOff.getLocalPort() + "/half"));

                assertThat(interaction.outcome())
                        .isInstanceOf(InteractionOutcome.MalformedResponse.class);
                InteractionOutcome.MalformedResponse malformed =
                        (InteractionOutcome.MalformedResponse) interaction.outcome();
                assertThat(malformed.statusLine().orElseThrow().statusCode()).isEqualTo(200);
                assertThat(malformed.headers()).isNotEmpty();
                assertThat(new String(malformed.partial().orElseThrow().content(),
                        StandardCharsets.UTF_8)).isEqualTo("half");
                assertThat(malformed.reason()).contains("stopped after 4 bytes");
            }
            server.join(Duration.ofSeconds(5));
        }
    }

    @Test
    @DisplayName("a reply whose body stops arriving keeps its status, and is no wait for a reply")
    void a_reply_whose_body_stalls_is_malformed_and_no_wait() throws Exception {
        try (ServerSocket stalls = new ServerSocket(0)) {
            Thread server = Thread.ofVirtual().start(() -> sayThenWait(stalls, "HTTP/1.1 200 OK\r\n"
                    + "Content-Type: application/json\r\n"
                    + "Content-Length: 100\r\n"
                    + "\r\n"
                    + "{\"par"));
            try (OkHttpEngine engine = new OkHttpEngine(
                    EngineSettings.defaults().withReadTimeout(Duration.ofMillis(300)))) {
                Interaction interaction = engine.send(Requests.testCase(HttpMethod.GET, "/records"),
                        Requests.get("http://localhost:" + stalls.getLocalPort() + "/records"));

                assertThat(interaction.outcome())
                        .isInstanceOf(InteractionOutcome.MalformedResponse.class);
                assertThat(interaction.statusCode()).contains(200);
                assertThat(interaction.isReplyTimeout()).isFalse();
            }
            server.join(Duration.ofSeconds(5));
        }
    }

    @Test
    @DisplayName("a reply that never stops arriving is cut off once the whole request has taken as "
            + "long as it may, keeping what arrived")
    void a_reply_that_never_ends_is_cut_off() throws Exception {
        try (ServerSocket streams = new ServerSocket(0)) {
            Thread server = Thread.ofVirtual().start(() -> trickle(streams, "HTTP/1.1 200 OK\r\n"
                    + "Content-Type: text/event-stream\r\n"
                    + "Transfer-Encoding: chunked\r\n"
                    + "\r\n", "1\r\nx\r\n"));
            Duration wait = Duration.ofMillis(500);
            EngineSettings settings = EngineSettings.defaults().withConnectTimeout(wait)
                    .withReadTimeout(wait).withWriteTimeout(wait)
                    .withCallTimeout(Duration.ofSeconds(1));
            try (OkHttpEngine engine = new OkHttpEngine(settings)) {
                long startedAt = System.nanoTime();
                Interaction interaction = engine.send(Requests.testCase(HttpMethod.GET, "/events"),
                        Requests.get("http://localhost:" + streams.getLocalPort() + "/events"));
                Duration took = Duration.ofNanos(System.nanoTime() - startedAt);

                assertThat(took)
                        .describedAs("the server would go on sending for half a minute")
                        .isLessThan(Duration.ofSeconds(15));
                assertThat(interaction.outcome())
                        .isInstanceOf(InteractionOutcome.MalformedResponse.class);
                InteractionOutcome.MalformedResponse cut =
                        (InteractionOutcome.MalformedResponse) interaction.outcome();
                assertThat(cut.statusLine().orElseThrow().statusCode()).isEqualTo(200);
                assertThat(new String(cut.partial().orElseThrow().content(),
                        StandardCharsets.UTF_8)).startsWith("x");
                assertThat(cut.reason()).contains("stopped after");
            }
            server.join(Duration.ofSeconds(35));
        }
    }

    private static void trickle(ServerSocket socket, String beginning, String every) {
        try (Socket connection = socket.accept()) {
            connection.getInputStream().read(new byte[1024]);
            OutputStream out = connection.getOutputStream();
            out.write(beginning.getBytes(StandardCharsets.UTF_8));
            long until = System.nanoTime() + Duration.ofSeconds(30).toNanos();
            while (System.nanoTime() < until) {
                out.write(every.getBytes(StandardCharsets.UTF_8));
                out.flush();
                Thread.sleep(100);
            }
        } catch (IOException | InterruptedException e) {
            // The client hanging up is how this test is meant to end; nothing to do.
        }
    }

    private static void answerBeforeReading(ServerSocket socket, String answer) {
        try (Socket connection = socket.accept()) {
            OutputStream out = connection.getOutputStream();
            out.write(answer.getBytes(StandardCharsets.UTF_8));
            out.flush();
            InputStream in = connection.getInputStream();
            byte[] read = new byte[64 * 1024];
            while (in.read(read) != -1) {
                // Read only so that the request can be sent in full.
            }
        } catch (IOException e) {
            // The client hanging up is how this test is meant to end; nothing to do.
        }
    }

    private static void sayThenWait(ServerSocket socket, String said) {
        try (Socket connection = socket.accept()) {
            InputStream in = connection.getInputStream();
            in.read(new byte[1024]);
            OutputStream out = connection.getOutputStream();
            out.write(said.getBytes(StandardCharsets.UTF_8));
            out.flush();
            while (in.read() != -1) {
                // Nothing the client sends now is answered.
            }
        } catch (IOException e) {
            // The client hanging up is how this test is meant to end; nothing to do.
        }
    }

    private static Optional<InteractionOutcome.TransportFailure.Wait> waitOf(
            Interaction interaction) {
        return interaction.outcome() instanceof InteractionOutcome.TransportFailure failure
                ? failure.timedOutWaitingFor() : Optional.empty();
    }

    private static void serveHalfAReply(ServerSocket socket) {
        try (Socket connection = socket.accept()) {
            connection.getInputStream().read(new byte[1024]);
            OutputStream out = connection.getOutputStream();
            out.write(("HTTP/1.1 200 OK\r\n"
                    + "Content-Type: application/json\r\n"
                    + "Content-Length: 100\r\n"
                    + "\r\n"
                    + "half").getBytes(StandardCharsets.UTF_8));
            out.flush();
        } catch (IOException e) {
            // The client hanging up first is one of the ways this test can end; nothing to do.
        }
    }
}
