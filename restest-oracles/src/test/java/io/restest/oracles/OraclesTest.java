package io.restest.oracles;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.event.EventStream;
import io.restest.core.event.RunEvent;
import io.restest.core.execution.Interaction;
import io.restest.core.model.ApiModel;
import io.restest.core.model.OperationId;
import io.restest.core.oracle.CouldNotJudge;
import io.restest.core.oracle.Finding;
import io.restest.core.oracle.Oracle;
import io.restest.core.oracle.RestestFault;
import io.restest.core.oracle.WfcFault;
import io.restest.core.oracle.WhyNotJudged;
import io.restest.core.settings.CheckSettings;
import io.restest.core.settings.Settings;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class OraclesTest {

    private static final List<String> SHIPPED = List.of("server-error", "other-server-error",
            "response-schema", "not-implemented", "invalid-data-accepted", "no-reply-in-time",
            "undeclared-status-code", "undeclared-content-type");

    @Test
    void the_standard_oracles_are_the_eight_shipped_in_fault_order() {
        assertThat(Oracles.standard(CheckSettings.defaults())).extracting(Oracle::name)
                .containsExactlyElementsOf(SHIPPED);
    }

    @ParameterizedTest
    @CsvSource({
            "checks.internalServerError, server-error",
            "checks.otherServerError, other-server-error",
            "checks.replyOffSchema, response-schema",
            "checks.notImplemented, not-implemented",
            "checks.invalidDataAccepted, invalid-data-accepted",
            "checks.noReplyInTime, no-reply-in-time",
            "checks.undeclaredStatusCode, undeclared-status-code",
            "checks.undeclaredContentType, undeclared-content-type"})
    void a_check_switched_off_leaves_out_its_oracle_only(String check, String rule) {
        assertThat(Oracles.standard(Settings.from(Map.of(check, "false")).checks()))
                .extracting(Oracle::name)
                .containsExactlyElementsOf(SHIPPED.stream()
                        .filter(name -> !name.equals(rule))
                        .toList());
    }

    @Test
    void every_check_off_leaves_no_oracle() {
        assertThat(Oracles.standard(new CheckSettings(false, false, false, false, false, false,
                false, false, false)))
                .describedAs("every check off is a run that judges nothing, which an experiment "
                        + "measuring what judging costs may want")
                .isEmpty();
    }

    @Test
    void the_oracles_are_discovered() {
        assertThat(Oracles.discovered()).extracting(Oracle::name)
                .containsExactly("invalid-data-accepted", "no-reply-in-time", "not-implemented",
                        "other-server-error", "response-schema", "server-error",
                        "undeclared-content-type", "undeclared-status-code");
    }

    @Test
    void the_listener_judges_with_the_checks_left_on() {
        try (EventStream events = new EventStream()) {
            assertThat(OracleListener.standard(Specifications.pets(),
                    Settings.from(Map.of("checks.internalServerError", "false")).checks(), events)
                    .oracles())
                    .describedAs("with the check for a 500 off, the other checks are still made")
                    .extracting(Oracle::name)
                    .containsExactlyElementsOf(SHIPPED.subList(1, SHIPPED.size()));
        }
    }

    @Test
    void every_oracle_describes_itself() {
        assertThat(Oracles.standard(CheckSettings.defaults())).allSatisfy(oracle -> {
            assertThat(oracle.name()).isNotBlank();
            assertThat(oracle.description()).isNotBlank();
        });
    }

    @Test
    void the_listener_publishes_what_the_oracles_find() {
        List<Finding> announced = new CopyOnWriteArrayList<>();
        ApiModel api = Specifications.pets();

        try (EventStream events = new EventStream()) {
            events.subscribe(event -> {
                if (event instanceof RunEvent.FaultFound found) {
                    announced.add(found.finding());
                }
            });
            events.subscribe(OracleListener.standard(api, CheckSettings.defaults(), events));

            events.publish(new RunEvent.InteractionCompleted(Instant.EPOCH,
                    Attempts.answered(OperationId.of("GET /pets/{petId}"), "/pets/7", 500,
                            "application/json", "{\"id\": \"seven\"}")));
        }

        assertThat(announced).extracting(Finding::category)
                .containsExactly(WfcFault.HTTP_STATUS_500, WfcFault.SCHEMA_INVALID_RESPONSE);
    }

    @Test
    void a_clean_attempt_publishes_no_fault() {
        List<RunEvent> announced = new CopyOnWriteArrayList<>();
        ApiModel api = Specifications.pets();

        try (EventStream events = new EventStream()) {
            events.subscribe(event -> {
                if (event instanceof RunEvent.FaultFound) {
                    announced.add(event);
                }
            });
            events.subscribe(OracleListener.standard(api, CheckSettings.defaults(), events));

            events.publish(new RunEvent.InteractionCompleted(Instant.EPOCH,
                    Attempts.answered(OperationId.of("GET /pets/{petId}"), "/pets/7", 200,
                            "application/json", "{\"id\": 7, \"name\": \"Rex\"}")));
        }

        assertThat(announced).isEmpty();
    }

    @Test
    void a_run_started_event_publishes_no_fault() {
        List<RunEvent> announced = new CopyOnWriteArrayList<>();
        ApiModel api = Specifications.pets();

        try (EventStream events = new EventStream()) {
            events.subscribe(event -> {
                if (event instanceof RunEvent.FaultFound) {
                    announced.add(event);
                }
            });
            OracleListener listener = new OracleListener(api,
                    Oracles.standard(CheckSettings.defaults()), events,
                    Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
            events.subscribe(listener);

            events.publish(new RunEvent.RunStarted(Instant.EPOCH, "Pets", Attempts.BASE,
                    Duration.ofSeconds(10)));

            assertThat(listener.oracles()).hasSize(SHIPPED.size());
        }

        assertThat(announced)
                .describedAs("a test case that has only been planned has not been answered, so "
                        + "there is nothing yet for any rule to have an opinion about")
                .isEmpty();
    }

    @Test
    void a_throwing_oracle_does_not_stop_the_oracles_after_it() {
        List<RunEvent> announced = new CopyOnWriteArrayList<>();
        ApiModel api = Specifications.pets();
        OracleListener listener;

        try (EventStream events = new EventStream()) {
            events.subscribe(event -> {
                if (event instanceof RunEvent.FaultFound) {
                    announced.add(event);
                }
            });
            // The broken rule goes first, so that a rule giving up on the whole attempt would take
            // the server-error rule with it and the 500 below would go unreported.
            listener = new OracleListener(api, List.of(new AlwaysThrows(), new ServerErrorOracle()),
                    events, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
            events.subscribe(listener);

            events.publish(new RunEvent.InteractionCompleted(Instant.EPOCH,
                    Attempts.answered(OperationId.of("GET /pets"), "/pets", 500,
                            "application/json", "{}")));
        }

        assertThat(announced)
                .describedAs("the rule after the broken one still had to judge this attempt")
                .hasSize(1);
        assertThat(listener.failures())
                .describedAs("and the run still has to admit that one rule did not do its job, or "
                        + "a half-judged reply reads exactly like one that passed every rule")
                .isEqualTo(1);
    }

    @Test
    void a_throwing_oracle_counts_once_however_often_it_fails() {
        ApiModel api = Specifications.pets();
        OracleListener listener;

        try (EventStream events = new EventStream()) {
            listener = new OracleListener(api, List.of(new AlwaysThrows()), events,
                    Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
            events.subscribe(listener);

            for (int reply = 0; reply < 3; reply++) {
                events.publish(new RunEvent.InteractionCompleted(Instant.EPOCH,
                        Attempts.answered(OperationId.of("GET /pets"), "/pets", 200,
                                "application/json", "[]")));
            }
        }

        // Both numbers, because they say different things and only one of them is the size of the
        // problem. Against a fast API a rule that fails on everything fails thousands of times in a
        // minute; reporting that as thousands of broken listeners would describe a catastrophe
        // where there is one rule to fix.
        assertThat(listener.failures()).isEqualTo(3);
        assertThat(listener.rulesThatFailed()).isEqualTo(1);
    }

    @Test
    void a_reply_not_judged_is_published_once_with_every_oracle_that_could_not() {
        List<RunEvent.ReplyNotJudged> announced = new CopyOnWriteArrayList<>();
        Interaction attempt = Attempts.answered(OperationId.of("GET /noreply"), "/noreply", 200,
                "application/json", "{\"anything\": true}");

        try (EventStream events = new EventStream()) {
            events.subscribe(event -> {
                if (event instanceof RunEvent.ReplyNotJudged notJudged) {
                    announced.add(notJudged);
                }
            });
            events.subscribe(new OracleListener(Specifications.pets(),
                    Oracles.standard(CheckSettings.defaults()), events,
                    Clock.fixed(Instant.EPOCH, ZoneOffset.UTC)));

            events.publish(new RunEvent.InteractionCompleted(Instant.EPOCH, attempt));
        }

        // The document declares the 200 and describes it only in words: no shape for its body,
        // and no type for it either. Its status code it declares, so that is judged, and fine.
        assertThat(announced).singleElement().satisfies(notJudged -> {
            assertThat(notJudged.at()).isEqualTo(Instant.EPOCH);
            assertThat(notJudged.interaction()).isEqualTo(attempt);
            assertThat(notJudged.checks()).containsExactly(
                    new CouldNotJudge(WfcFault.SCHEMA_INVALID_RESPONSE, "the shape",
                            WhyNotJudged.NO_SHAPE_DECLARED),
                    new CouldNotJudge(RestestFault.UNDECLARED_CONTENT_TYPE, "the content type",
                            WhyNotJudged.NO_CONTENT_TYPE_DECLARED));
        });
    }

    @Test
    void a_response_every_oracle_judged_is_no_reply_not_judged() {
        List<RunEvent> announced = new CopyOnWriteArrayList<>();

        try (EventStream events = new EventStream()) {
            events.subscribe(event -> {
                if (event instanceof RunEvent.ReplyNotJudged) {
                    announced.add(event);
                }
            });
            events.subscribe(OracleListener.standard(Specifications.pets(),
                    CheckSettings.defaults(), events));

            events.publish(new RunEvent.InteractionCompleted(Instant.EPOCH,
                    Attempts.answered(OperationId.of("GET /pets/{petId}"), "/pets/7", 200,
                            "application/json", "{\"id\": 7, \"name\": \"Rex\"}")));
            events.publish(new RunEvent.InteractionCompleted(Instant.EPOCH,
                    Attempts.neverAnswered(OperationId.of("GET /pets/{petId}"), "/pets/7")));
        }

        assertThat(announced).isEmpty();
    }

    @Test
    void a_throwing_oracle_is_no_reply_not_judged() {
        List<RunEvent.ReplyNotJudged> announced = new CopyOnWriteArrayList<>();
        OracleListener listener;

        try (EventStream events = new EventStream()) {
            events.subscribe(event -> {
                if (event instanceof RunEvent.ReplyNotJudged notJudged) {
                    announced.add(notJudged);
                }
            });
            listener = new OracleListener(Specifications.pets(),
                    List.of(new AlwaysThrows(), new ResponseSchemaOracle()), events,
                    Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
            events.subscribe(listener);

            events.publish(new RunEvent.InteractionCompleted(Instant.EPOCH,
                    Attempts.answered(OperationId.of("GET /unsaid"), "/unsaid", 200,
                            "application/json", "{}")));
        }

        assertThat(listener.failures()).isEqualTo(1);
        assertThat(announced).singleElement().satisfies(notJudged ->
                assertThat(notJudged.checks()).extracting(CouldNotJudge::why)
                        .containsExactly(WhyNotJudged.NO_SHAPE_DECLARED));
    }

    @Test
    void every_oracle_that_says_why_not_judges_as_its_judgement() {
        ApiModel api = Specifications.pets();
        // A body off its shape, a status the document leaves out, a type it leaves out, and a body
        // where it declares none.
        List<Interaction> attempts = List.of(
                Attempts.answered(OperationId.of("GET /pets/{petId}"), "/pets/7", 200,
                        "application/json", "{\"id\": \"seven\"}"),
                Attempts.answered(OperationId.of("GET /pets"), "/pets", 418, "text/html", "<p>"),
                Attempts.answered(OperationId.of("GET /pets"), "/pets", 200, "text/html", "<p>"),
                Attempts.answered(OperationId.of("GET /noreply"), "/noreply", 200,
                        "application/json", "{}"));
        List<SaysWhyNot> rules = Oracles.standard(CheckSettings.defaults()).stream()
                .filter(SaysWhyNot.class::isInstance).map(SaysWhyNot.class::cast).toList();
        assertThat(rules).extracting(Oracle::name).containsExactly("response-schema",
                "undeclared-status-code", "undeclared-content-type");

        for (SaysWhyNot rule : rules) {
            // Two empty lists would agree whatever the rule did.
            assertThat(attempts).describedAs("%s finds a fault in one of the attempts", rule.name())
                    .anySatisfy(attempt ->
                            assertThat(rule.judgement(attempt, api).findings()).isNotEmpty());
            attempts.forEach(attempt -> assertThat(rule.judge(attempt, api))
                    .describedAs(rule.name())
                    .isEqualTo(rule.judgement(attempt, api).findings()));
        }
    }

    private static final class AlwaysThrows implements Oracle {

        @Override
        public String name() {
            return "always-throws";
        }

        @Override
        public String description() {
            return "fails on every attempt, to prove that the rules after it still run";
        }

        @Override
        public List<Finding> judge(Interaction interaction, ApiModel api) {
            throw new IllegalStateException("this rule is broken");
        }
    }
}
