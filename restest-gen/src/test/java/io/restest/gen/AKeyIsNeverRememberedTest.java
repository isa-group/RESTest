package io.restest.gen;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.auth.AuthGiven;
import io.restest.core.auth.CredentialPlan;
import io.restest.core.auth.CredentialedEngine;
import io.restest.core.event.RunEvent;
import io.restest.core.exec.EngineStatistics;
import io.restest.core.exec.HttpEngine;
import io.restest.core.execution.BodyValue;
import io.restest.core.execution.Header;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.HttpResponseRecord;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.ParameterValue;
import io.restest.core.execution.Payload;
import io.restest.core.execution.StatusLine;
import io.restest.core.execution.TestCase;
import io.restest.core.execution.ValueOrigin;
import io.restest.core.gen.ValueRequest;
import io.restest.core.json.JsonText;
import io.restest.core.json.JsonValue;
import io.restest.core.model.ApiModel;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.Parameter;
import io.restest.core.model.ParameterLocation;
import io.restest.core.model.RequestBodyModel;
import io.restest.core.schema.ObjectSchema;
import io.restest.core.schema.StringSchema;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AKeyIsNeverRememberedTest {

    private static final String KEY = "sk-live-4f9c2e7a1b";

    private static final OperationId REGISTER = OperationId.of("register");

    private static final ApiModel API = ApiModel.of("keys", "1", List.of(
            Operation.of(HttpMethod.POST, "/users", List.of(
                            Parameter.of("X-API-Key", ParameterLocation.HEADER, false,
                                    StringSchema.of())))
                    .withId(REGISTER)
                    .withRequestBody(RequestBodyModel.json(ObjectSchema.of(Map.of(
                            "apiKey", StringSchema.of(), "email", StringSchema.of())), true))));

    @Test
    @DisplayName("a key handed over is in no memory, though the API accepted the request it went "
            + "with and repeated it back")
    void the_key_is_never_remembered() {
        CredentialPlan.Found plan = CredentialPlan.gather(
                List.of(AuthGiven.typed("header:X-API-Key=" + KEY, 1)), API, false);
        assertThat(plan.refusals()).describedAs("the key has to be taken for the test to mean "
                + "anything").isEmpty();
        Echoing api = new Echoing();
        CredentialedEngine door = new CredentialedEngine(api, plan.plan());
        TestCase sent = TestCase.of(REGISTER, List.of(ParameterValue.of("X-API-Key",
                        ParameterLocation.HEADER, JsonValue.of("made up"),
                        new ValueOrigin.Generated("random"))),
                new BodyValue("application/json", JsonValue.object(Map.of(
                        "email", JsonValue.of("ana@example.com"))),
                        new ValueOrigin.Generated("random")));
        Interaction exchange = door.send(sent, new HttpRequestRecord(HttpMethod.POST,
                "https://api.example/users", List.of(Header.of("X-API-Key", "made up")),
                Optional.of(Payload.text("{\"email\":\"ana@example.com\"}", "application/json"))));
        ObservedValues seen = new ObservedValues(API);
        assertThat(api.lastKeySeen).describedAs("the key went to the API").isEqualTo(KEY);
        assertThat(exchange.response().orElseThrow().body().orElseThrow().content())
                .asString().describedAs("and came back from it, hidden").contains("REDACTED-AUTH")
                .doesNotContain(KEY);

        seen.on(new RunEvent.InteractionCompleted(Instant.EPOCH, exchange));

        for (String name : List.of("X-API-Key", "apiKey", "email")) {
            assertThat(seen.underTheirOwnNames().valuesFor(ValueRequest.of(REGISTER, name,
                    ParameterLocation.BODY, StringSchema.of())))
                    .describedAs(name)
                    .allSatisfy(value -> assertThat(JsonText.write(value)).doesNotContain(KEY));
        }
        assertThat(seen.underTheirOwnNames().valuesFor(ValueRequest.of(REGISTER, "email",
                ParameterLocation.BODY, StringSchema.of())))
                .describedAs("the request was learned from, so the test is not empty by accident")
                .contains(JsonValue.of("ana@example.com"));
    }

    @Test
    @DisplayName("nor is a key that found its way into the request RESTest built")
    void a_key_inside_the_test_case_is_never_remembered() {
        CredentialPlan.Found plan = CredentialPlan.gather(
                List.of(AuthGiven.typed("header:X-API-Key=" + KEY, 1)), API, false);
        CredentialedEngine door = new CredentialedEngine(new Echoing(), plan.plan());
        TestCase carryingIt = TestCase.of(REGISTER, List.of(),
                new BodyValue("application/json", JsonValue.object(Map.of(
                        "apiKey", JsonValue.of(KEY), "email", JsonValue.of("ana@example.com"))),
                        new ValueOrigin.Generated("random")));
        Interaction exchange = door.send(carryingIt, new HttpRequestRecord(HttpMethod.POST,
                "https://api.example/users", List.of(),
                Optional.of(Payload.text("{\"apiKey\":\"" + KEY + "\"}", "application/json"))));
        ObservedValues seen = new ObservedValues(API);

        seen.on(new RunEvent.InteractionCompleted(Instant.EPOCH, exchange));

        assertThat(seen.underTheirOwnNames().valuesFor(ValueRequest.of(REGISTER, "apiKey",
                ParameterLocation.BODY, StringSchema.of())))
                .allSatisfy(value -> assertThat(JsonText.write(value)).doesNotContain(KEY));
    }

    private static final class Echoing implements HttpEngine {

        private String lastKeySeen = "";

        @Override
        public CompletableFuture<Interaction> sendAsync(TestCase testCase,
                HttpRequestRecord request) {
            String key = request.headers().stream()
                    .filter(header -> header.name().equalsIgnoreCase("X-API-Key"))
                    .map(Header::value).findFirst().orElse("");
            lastKeySeen = key;
            return CompletableFuture.completedFuture(Interaction.answered(testCase, request,
                    new HttpResponseRecord(StatusLine.of(201),
                            List.of(Header.of("Content-Type", "application/json")),
                            Optional.of(Payload.text("{\"apiKey\":\"" + key + "\",\"X-API-Key\":\""
                                    + key + "\"}", "application/json"))),
                    Instant.EPOCH, Duration.ZERO));
        }

        @Override
        public void holdFor(Duration howLong) {
        }

        @Override
        public void dropWhatIsHeld() {
        }

        @Override
        public EngineStatistics statistics() {
            return new EngineStatistics(0, Duration.ZERO, Duration.ZERO, Duration.ZERO, 0, 1);
        }

        @Override
        public void close() {
        }
    }
}
