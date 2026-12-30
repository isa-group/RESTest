package io.restest.core.auth;

import static io.restest.core.auth.CredentialModels.KEY;
import static io.restest.core.auth.CredentialModels.PLAIN_PART_OF_KEY;
import static io.restest.core.auth.CredentialModels.gather;
import static io.restest.core.auth.CredentialModels.get;
import static io.restest.core.auth.CredentialModels.model;
import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.exec.EngineStatistics;
import io.restest.core.exec.HttpEngine;
import io.restest.core.execution.BodyValue;
import io.restest.core.execution.Header;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.HttpResponseRecord;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.Payload;
import io.restest.core.execution.StatusLine;
import io.restest.core.execution.TestCase;
import io.restest.core.execution.ValueOrigin;
import io.restest.core.json.JsonValue;
import io.restest.core.model.ApiModel;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.OperationId;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

class CredentialedEngineTest {

    private final Recording api = new Recording();

    @Test
    void a_header_key_replaces_a_header_of_its_name_whatever_its_capitals_and_is_hidden() {
        CredentialedEngine engine = new CredentialedEngine(api,
                gather(listPets(), AuthGiven.typed("header:X-API-Key=" + KEY, 1)).plan());

        Interaction interaction = engine.send(testCase("listPets"),
                new HttpRequestRecord(HttpMethod.GET, "http://api/pets",
                        List.of(Header.of("x-api-key", "made up"), Header.of("Accept", "*/*")),
                        Optional.empty()));

        assertThat(api.received().headers())
                .containsExactly(Header.of("Accept", "*/*"), Header.of("X-API-Key", KEY));
        assertThat(interaction.request().headers())
                .contains(Header.of("X-API-Key", "REDACTED-AUTH.header.X-API-Key"));
        assertThat(SecretsTest.writtenOut(interaction)).doesNotContain(PLAIN_PART_OF_KEY);
    }

    @Test
    void a_query_key_is_percent_encoded_before_the_fragment_in_place_of_one_of_its_name() {
        CredentialedEngine engine = new CredentialedEngine(api,
                gather(listPets(), AuthGiven.typed("query:api key=" + KEY, 1)).plan());

        engine.send(testCase("listPets"), HttpRequestRecord.of(HttpMethod.GET, "http://api/pets"));
        String alone = api.received().url();
        engine.send(testCase("listPets"),
                HttpRequestRecord.of(HttpMethod.GET, "http://api/pets?a=1&api+key=old&b=2#top"));
        String among = api.received().url();

        String encoded = "api%20key=" + Encoding.percent(KEY);
        assertThat(alone).isEqualTo("http://api/pets?" + encoded);
        assertThat(among).isEqualTo("http://api/pets?a=1&b=2&" + encoded + "#top");
    }

    @Test
    void a_cookie_key_goes_as_given_into_the_one_cookie_header_in_place_of_its_name() {
        CredentialedEngine engine = new CredentialedEngine(api,
                gather(listPets(), AuthGiven.typed("cookie:sid=" + KEY, 1)).plan());

        engine.send(testCase("listPets"), HttpRequestRecord.of(HttpMethod.GET, "http://api/pets"));
        List<Header> alone = api.received().headers();
        engine.send(testCase("listPets"), new HttpRequestRecord(HttpMethod.GET, "http://api/pets",
                List.of(Header.of("Cookie", "theme=dark; sid=old")), Optional.empty()));
        List<Header> among = api.received().headers();

        assertThat(alone).containsExactly(Header.of("Cookie", "sid=" + KEY));
        assertThat(among).containsExactly(Header.of("Cookie", "theme=dark; sid=" + KEY));
    }

    @Test
    void every_other_cookie_is_kept_as_written() {
        List<Header> written = Placing.withCookie(List.of(Header.of("Accept", "*/*"),
                Header.of("cookie", "theme=dark;lang = es ;sid=old;")), "sid", KEY);

        assertThat(written).containsExactly(Header.of("Accept", "*/*"),
                Header.of("cookie", "theme=dark;lang = es ;; sid=" + KEY));
        assertThat(Placing.withCookie(List.of(Header.of("Cookie", " ")), "sid", KEY))
                .containsExactly(Header.of("Cookie", "sid=" + KEY));
    }

    @Test
    void a_key_field_goes_only_into_a_form_body_built_from_its_fields() {
        ApiModel languageTool = CredentialModels.languageTool();
        CredentialedEngine engine = new CredentialedEngine(api,
                gather(languageTool, AuthGiven.typed("query:apiKey=" + KEY, 1)).plan());
        String field = "apiKey=" + Encoding.percent(KEY);

        engine.send(withABody("addWord", form(Optional.empty())),
                formRequest("word=a&apiKey=old"));
        assertThat(bodyReceived()).isEqualTo("word=a&" + field);

        engine.send(withABody("addWord", form(Optional.empty())), formRequest(""));
        assertThat(bodyReceived()).isEqualTo(field);

        engine.send(withABody("addWord", form(Optional.of("{\"broken\":"))),
                formRequest("{\"broken\":"));
        assertThat(bodyReceived())
                .describedAs("a body a change made on purpose is sent as that change made it")
                .isEqualTo("{\"broken\":");

        engine.send(withABody("addWord", new BodyValue("application/json",
                        JsonValue.object(Map.of()), ValueOrigin.DECLARED)),
                new HttpRequestRecord(HttpMethod.POST, "http://api/words/add",
                        List.of(), Optional.of(Payload.text("{}", "application/json"))));
        assertThat(bodyReceived()).isEqualTo("{}");

        engine.send(testCase("addWord"),
                HttpRequestRecord.of(HttpMethod.POST, "http://api/words/add"));
        assertThat(api.received().body()).isEmpty();
    }

    @Test
    void an_operation_without_a_key_is_sent_as_it_was_and_its_response_hidden() {
        ApiModel model = CredentialModels.petstore();
        CredentialedEngine engine = new CredentialedEngine(api,
                gather(model, AuthGiven.typed(KEY, 1)).plan());
        HttpRequestRecord asked = HttpRequestRecord.of(HttpMethod.GET, "http://api/users");
        api.echo("{\"yourKey\":\"" + KEY + "\"}");

        Interaction interaction = engine.send(testCase("listUsers"), asked);

        assertThat(api.received()).isSameAs(asked);
        assertThat(new String(interaction.response().orElseThrow().body().orElseThrow().content(),
                StandardCharsets.UTF_8)).isEqualTo("{\"yourKey\":\"REDACTED-AUTH\"}");
    }

    @Test
    void send_async_adds_the_key_and_statistics_and_close_are_the_inner_engines() throws Exception {
        CredentialedEngine engine = new CredentialedEngine(api,
                gather(listPets(), AuthGiven.typed("header:X-API-Key=" + KEY, 1)).plan());

        Interaction later = engine.sendAsync(testCase("listPets"),
                HttpRequestRecord.of(HttpMethod.GET, "http://api/pets")).get();

        assertThat(later.request().headers())
                .containsExactly(Header.of("X-API-Key", "REDACTED-AUTH.header.X-API-Key"));
        assertThat(engine.statistics()).isSameAs(api.statistics);
        assertThat(engine.hiddenWhole()).isZero();
        engine.close();
        assertThat(api.closed).isTrue();
    }

    private static ApiModel listPets() {
        return model(Map.of(), Optional.empty(), get("listPets", "/pets"));
    }

    private static TestCase testCase(String operation) {
        return TestCase.of(OperationId.of(operation), List.of());
    }

    private static TestCase withABody(String operation, BodyValue body) {
        return TestCase.of(OperationId.of(operation), List.of(), body);
    }

    private static BodyValue form(Optional<String> sentAs) {
        BodyValue fields = new BodyValue(ModelToFillIn.FORM,
                JsonValue.object(Map.of("word", JsonValue.of("a"))), ValueOrigin.DECLARED);
        return sentAs.map(text -> fields.withTextSent(ModelToFillIn.FORM, text)).orElse(fields);
    }

    private static HttpRequestRecord formRequest(String body) {
        return new HttpRequestRecord(HttpMethod.POST, "http://api/words/add", List.of(),
                Optional.of(Payload.text(body, ModelToFillIn.FORM)));
    }

    private String bodyReceived() {
        return new String(api.received().body().orElseThrow().content(), StandardCharsets.UTF_8);
    }

    @Test
    void a_null_from_the_inner_engine_is_passed_on_as_null() throws Exception {
        HttpEngine handsBackNothing = new Recording() {
            @Override
            public CompletableFuture<Interaction> sendAsync(TestCase testCase,
                    HttpRequestRecord request) {
                return CompletableFuture.completedFuture(null);
            }
        };
        CredentialedEngine engine = new CredentialedEngine(handsBackNothing,
                gather(listPets(), AuthGiven.typed("header:X-API-Key=" + KEY, 1)).plan());

        assertThat(engine.sendAsync(testCase("listPets"),
                HttpRequestRecord.of(HttpMethod.GET, "http://api/pets")).get()).isNull();
        assertThat(engine.hiddenWhole()).isZero();
    }

    @Test
    void with_the_keys_hidden_hides_the_key_in_a_text_the_run_writes() {
        CredentialedEngine engine = new CredentialedEngine(api,
                gather(listPets(), AuthGiven.typed("header:X-API-Key=" + KEY, 1)).plan());

        assertThat(engine.withTheKeysHidden("java.lang.IllegalStateException: sent " + KEY))
                .isEqualTo("java.lang.IllegalStateException: sent REDACTED-AUTH.header.X-API-Key");
    }

    @Test
    void hold_for_reaches_the_inner_engine() {
        CredentialedEngine engine = new CredentialedEngine(api,
                gather(listPets(), AuthGiven.typed("header:X-API-Key=" + KEY, 1)).plan());

        engine.holdFor(Duration.ofSeconds(3));

        assertThat(api.holds).containsExactly(Duration.ofSeconds(3));
    }

    @Test
    void drop_what_is_held_reaches_the_inner_engine() {
        CredentialedEngine engine = new CredentialedEngine(api,
                gather(listPets(), AuthGiven.typed("header:X-API-Key=" + KEY, 1)).plan());

        engine.dropWhatIsHeld();

        assertThat(api.drops).isEqualTo(1);
    }

    @Test
    void until_its_turn_comes_from_the_inner_engine() {
        api.untilItsTurn = Duration.ofMillis(700);
        CredentialedEngine engine = new CredentialedEngine(api,
                gather(listPets(), AuthGiven.typed("header:X-API-Key=" + KEY, 1)).plan());

        assertThat(engine.untilItsTurn()).isEqualTo(Duration.ofMillis(700));
    }

    private static class Recording implements HttpEngine {

        private final List<HttpRequestRecord> received = new ArrayList<>();
        private final List<Duration> holds = new ArrayList<>();
        private int drops;
        private final EngineStatistics statistics = new EngineStatistics(0, Duration.ZERO,
                Duration.ZERO, Duration.ZERO, 0, 1);
        private String echo = "";
        private boolean closed;
        private Duration untilItsTurn = Duration.ZERO;

        void echo(String body) {
            this.echo = body;
        }

        HttpRequestRecord received() {
            return received.get(received.size() - 1);
        }

        @Override
        public CompletableFuture<Interaction> sendAsync(TestCase testCase,
                HttpRequestRecord request) {
            received.add(request);
            return CompletableFuture.completedFuture(Interaction.answered(testCase, request,
                    new HttpResponseRecord(StatusLine.of(200), List.of(),
                            echo.isEmpty() ? Optional.empty()
                                    : Optional.of(Payload.text(echo, "application/json"))),
                    Instant.now(), Duration.ZERO));
        }

        @Override
        public void holdFor(Duration howLong) {
            holds.add(howLong);
        }

        @Override
        public void dropWhatIsHeld() {
            drops++;
        }

        @Override
        public Duration untilItsTurn() {
            return untilItsTurn;
        }

        @Override
        public EngineStatistics statistics() {
            return statistics;
        }

        @Override
        public void close() {
            closed = true;
        }
    }
}
