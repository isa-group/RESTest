package io.restest.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.any;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.auth.Secrets;
import io.restest.core.json.JsonText;
import io.restest.core.json.JsonValue;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class RefusedOpeningLapCommandTest {

    private static final String KEY = AuthCommandTest.KEY;
    private static final String CORE = AuthCommandTest.CORE;

    private static final String BUDGET = "30s";

    private static final String BEHIND_A_KEY = """
            openapi: 3.0.3
            info: {title: Shelter behind a key, version: '1'}
            security: [{shelterKey: []}]
            paths:
              /pets:
                get: {operationId: listPets, responses: {'200': {description: every pet}}}
              /pets/{petId}:
                get:
                  operationId: getPet
                  parameters:
                    - {name: petId, in: path, required: true, schema: {type: integer, minimum: 1, maximum: 9}}
                  responses: {'200': {description: the pet}}
            components:
              securitySchemes:
                shelterKey: {type: apiKey, name: X-Shelter-Key, in: header}
            """;

    private static final String BEHIND_A_TOKEN = """
            openapi: 3.0.3
            info: {title: Shelter behind a token, version: '1'}
            security: [{bearerAuth: []}]
            paths:
              /pets:
                get: {operationId: listPets, responses: {'200': {description: every pet}}}
            components:
              securitySchemes:
                bearerAuth: {type: http, scheme: bearer}
            """;

    private static final String BEHIND_A_PASSWORD = """
            openapi: 3.0.3
            info: {title: Shelter behind a password, version: '1'}
            security: [{basicAuth: []}]
            paths:
              /pets:
                get: {operationId: listPets, responses: {'200': {description: every pet}}}
            components:
              securitySchemes:
                basicAuth: {type: http, scheme: basic}
            """;

    private static final String NO_SCHEME = """
            openapi: 3.0.3
            info: {title: Shelter that says nothing of keys, version: '1'}
            paths:
              /pets:
                get: {operationId: listPets, responses: {'200': {description: every pet}}}
              /shelters:
                get: {operationId: listShelters, responses: {'200': {description: every shelter}}}
            """;

    private static final String A_KEY_AND_A_TOKEN = """
            openapi: 3.0.3
            info: {title: Shelter with two ways in, version: '1'}
            paths:
              /pets:
                get:
                  operationId: listPets
                  security: [{shelterKey: []}]
                  responses: {'200': {description: every pet}}
              /shelters:
                get:
                  operationId: listShelters
                  security: [{oauth: []}]
                  responses: {'200': {description: every shelter}}
            components:
              securitySchemes:
                shelterKey: {type: apiKey, name: X-Shelter-Key, in: header}
                oauth:
                  type: oauth2
                  flows: {implicit: {authorizationUrl: 'https://example.com/authorize', scopes: {}}}
            """;

    private static final String A_KEY_WITH_A_TOKEN = """
            openapi: 3.0.3
            info: {title: Shelter asking for both, version: '1'}
            security: [{shelterKey: [], oauth: []}]
            paths:
              /pets:
                get: {operationId: listPets, responses: {'200': {description: every pet}}}
            components:
              securitySchemes:
                shelterKey: {type: apiKey, name: X-Shelter-Key, in: header}
                oauth:
                  type: oauth2
                  flows: {implicit: {authorizationUrl: 'https://example.com/authorize', scopes: {}}}
            """;

    private static final String A_CERTIFICATE = """
            openapi: 3.1.0
            info: {title: Shelter behind a certificate, version: '1'}
            security: [{cert: []}]
            paths:
              /pets:
                get: {operationId: listPets, responses: {'200': {description: every pet}}}
            components:
              securitySchemes:
                cert: {type: mutualTLS}
            """;

    @RegisterExtension
    static final CommandAgainstSimulatedApi COMMAND = new CommandAgainstSimulatedApi();

    @BeforeEach
    void refuseEverything() {
        COMMAND.api().stubFor(any(anyUrl()).atPriority(9).willReturn(aResponse().withStatus(401)));
    }

    @Test
    void a_refused_run_handed_no_key_says_how_to_give_one_and_ends_with_5() throws IOException {
        long began = System.nanoTime();
        int answer = COMMAND.run(BEHIND_A_KEY, BUDGET);
        Duration took = Duration.ofNanos(System.nanoTime() - began);

        assertThat(answer).describedAs("%s%s", COMMAND.screen(), COMMAND.problems()).isEqualTo(5);
        assertThat(ARun.verdictIn(COMMAND.out())).isEqualTo("unauthorized");
        JsonValue.JsonObject stopped = block();
        assertThat(number(stopped, "lapRequests")).describedAs("one request per operation")
                .isEqualTo(2);
        assertThat(((JsonValue.JsonArray) stopped.member("keysHeld").orElseThrow()).elements())
                .describedAs("it held no key").isEmpty();
        assertThat(COMMAND.screen().toString())
                .contains(", stopped: the API answered 401 to every request of the opening lap");
        assertThat(COMMAND.problems().toString())
                .contains("restest: the API answered 401 to each of the 2 requests of the opening "
                        + "lap, so the run stopped sending after ")
                .contains("(schedule.stopWhenTheOpeningLapIsRefused)")
                .contains("It was handed no key, and the document asks for an API key "
                        + "(shelterKey, in the header X-Shelter-Key): --auth <key> gives it.")
                .describedAs("what is said of a run that nothing answered is not said of this one")
                .doesNotContain("answered any of the");
        assertThat(asked())
                .describedAs("nothing more than the lap, and what was already on its way")
                .isLessThanOrEqualTo(2 + 32);
        assertThat(took).describedAs("thirty seconds were given").isLessThan(Duration.ofSeconds(20));
    }

    @Test
    void the_advice_says_how_a_token_or_any_header_goes() throws IOException {
        assertThat(COMMAND.run(BEHIND_A_TOKEN, BUDGET)).describedAs("%s", COMMAND.problems()).isEqualTo(5);
        assertThat(COMMAND.problems().toString())
                .contains("It was handed no key, and the document asks for a bearer token "
                        + "(bearerAuth): --auth 'header:Authorization=Bearer <token>' gives it. "
                        + "RESTest does not yet sign in by itself to get a token.");

        assertThat(COMMAND.run(NO_SCHEME, BUDGET)).describedAs("%s", COMMAND.problems()).isEqualTo(5);
        assertThat(COMMAND.problems().toString())
                .contains("It was handed no key, and the document declares none: --auth "
                        + "'header:<name>=<value>' sends one with every request.");
    }

    @Test
    void a_user_and_password_are_told_how_they_go() throws IOException {
        assertThat(COMMAND.run(BEHIND_A_PASSWORD, BUDGET)).describedAs("%s", COMMAND.problems()).isEqualTo(5);
        assertThat(COMMAND.problems().toString())
                .contains(" of its 30s budget (schedule.stopWhenTheOpeningLapIsRefused). It was "
                        + "handed no key, and the document asks for a user and password "
                        + "(basicAuth, HTTP basic): --auth 'header:Authorization=Basic "
                        + "<user:password in Base64>' gives them." + System.lineSeparator())
                .doesNotContain("sign in");
    }

    @Test
    void a_refused_key_is_named_by_where_it_went_and_never_written() throws IOException {
        int answer = COMMAND.run(BEHIND_A_KEY, BUDGET, "--auth", KEY, "--store");

        assertThat(answer).describedAs("%s%s", COMMAND.screen(), COMMAND.problems()).isEqualTo(5);
        assertThat(COMMAND.problems().toString()).contains("It held the key given with --auth, in the header "
                + "X-Shelter-Key, and the API refused it: check that it is the right one and that "
                + "it has not expired.");
        JsonValue.JsonArray held = (JsonValue.JsonArray) block().member("keysHeld").orElseThrow();
        assertThat(held.elements()).hasSize(1);
        assertThat(written(held)).contains("\"in\":\"header\"").contains("\"name\":\"X-Shelter-Key\"");

        String report = Files.readString(COMMAND.out().resolve("report.json"));
        assertThat(report)
                .describedAs("the premise: the requests the report quotes carry the key's mask")
                .contains(Secrets.MARKER);
        List<String> written = new ArrayList<>(List.of(COMMAND.screen().toString(),
                COMMAND.problems().toString(), report,
                Files.readString(COMMAND.out().resolve("report.html")),
                new String(Files.readAllBytes(COMMAND.out().resolve("run.sqlite")),
                        StandardCharsets.ISO_8859_1)));
        assertThat(written).allSatisfy(text -> assertThat(text).doesNotContain(CORE));
    }

    @Test
    void a_key_held_and_one_missing_are_both_said() throws IOException {
        assertThat(COMMAND.run(A_KEY_AND_A_TOKEN, BUDGET, "--auth", KEY)).describedAs("%s", COMMAND.problems())
                .isEqualTo(5);
        assertThat(COMMAND.problems().toString())
                .contains("It held the key given with --auth, in the header X-Shelter-Key, and the "
                        + "API refused it")
                .contains("The operations no key went with ask for a token for oauth (oauth2): "
                        + "--auth 'header:Authorization=Bearer <token>' gives one you already "
                        + "have. RESTest does not yet sign in by itself to get a token.");
    }

    @Test
    void a_key_never_sent_is_not_a_key_never_given() throws IOException {
        assertThat(COMMAND.run(A_KEY_WITH_A_TOKEN, BUDGET, "--auth", "shelterKey=" + KEY))
                .describedAs("%s", COMMAND.problems()).isEqualTo(5);
        assertThat(COMMAND.problems().toString())
                .contains("The key given with --auth was never sent: ")
                .contains("The operations no key went with ask for ")
                .doesNotContain("It was handed no key");
    }

    @Test
    void a_document_asking_for_a_certificate_is_told_restest_cannot_present_one() throws IOException {
        assertThat(COMMAND.run(A_CERTIFICATE, BUDGET)).describedAs("%s", COMMAND.problems()).isEqualTo(5);
        assertThat(COMMAND.problems().toString())
                .contains("It was handed no key, and the document asks for a client certificate "
                        + "(cert, mutualTLS), which RESTest cannot present.")
                .doesNotContain("Bearer")
                .doesNotContain("sign in");
    }

    @Test
    void a_key_in_the_environment_is_named_as_restest_auth() throws IOException {
        assertThat(COMMAND.run(BEHIND_A_KEY, BUDGET, Map.of("RESTEST_AUTH", KEY))).isEqualTo(5);
        assertThat(COMMAND.problems().toString()).contains("It held the key in RESTEST_AUTH, in the header "
                + "X-Shelter-Key, and the API refused it");
    }

    @Test
    void switched_off_a_refused_run_goes_on_until_its_time_is_up() throws IOException {
        int answer = COMMAND.run(BEHIND_A_KEY, "2s", "--set",
                "schedule.stopWhenTheOpeningLapIsRefused=false");

        assertThat(answer).describedAs("%s%s", COMMAND.screen(), COMMAND.problems()).isZero();
        assertThat(ARun.verdictIn(COMMAND.out())).isEqualTo("noErrorsFound");
        assertThat(COMMAND.report().member("unauthorized")).contains(JsonValue.NULL);
        assertThat(asked()).describedAs("it kept sending").isGreaterThan(2 + 32);
    }

    @Test
    void an_api_answering_403_to_everything_is_not_stopped() throws IOException {
        COMMAND.api().stubFor(any(anyUrl()).atPriority(1).willReturn(aResponse().withStatus(403)));

        int answer = COMMAND.run(BEHIND_A_KEY, "2s");

        assertThat(answer).describedAs("%s%s", COMMAND.screen(), COMMAND.problems()).isZero();
        assertThat(COMMAND.report().member("unauthorized")).contains(JsonValue.NULL);
    }

    @Test
    void a_lap_request_never_answered_keeps_the_run_going_and_ends_with_1() throws IOException {
        COMMAND.api().stubFor(any(urlPathMatching("/pets/.*")).atPriority(1)
                .willReturn(aResponse().withStatus(200).withFixedDelay(1_500)));

        int answer = COMMAND.run(BEHIND_A_KEY, "3s", "--set", "engine.readTimeout=200ms");

        assertThat(answer).describedAs("a reply that never came is an error, F312: %s%s", COMMAND.screen(),
                COMMAND.problems()).isEqualTo(1);
        assertThat(COMMAND.report().member("unauthorized")).contains(JsonValue.NULL);
        assertThat(asked()).describedAs("it kept sending").isGreaterThan(2 + 32);
    }

    @Test
    void a_switch_given_neither_true_nor_false_is_refused_with_2() throws IOException {
        int answer = COMMAND.run(BEHIND_A_KEY, BUDGET, "--set",
                "schedule.stopWhenTheOpeningLapIsRefused=maybe");

        assertThat(answer).isEqualTo(2);
        assertThat(COMMAND.problems().toString()).contains("schedule.stopWhenTheOpeningLapIsRefused");
        assertThat(asked()).describedAs("nothing was sent").isZero();
    }

    private static JsonValue.JsonObject block() {
        return (JsonValue.JsonObject) COMMAND.report().member("unauthorized").orElseThrow();
    }

    private static long number(JsonValue.JsonObject object, String member) {
        return ((JsonValue.JsonNumber) object.member(member).orElseThrow()).value()
                .longValueExact();
    }

    private static String written(JsonValue value) {
        return JsonText.write(value);
    }

    private static int asked() {
        return COMMAND.api().countRequestsMatching(anyRequestedFor(anyUrl()).build()).getCount();
    }
}
