package io.restest.gen;

import static io.restest.gen.TheCorpus.operation;
import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.execution.Header;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.HttpResponseRecord;
import io.restest.core.execution.Intent;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.InteractionId;
import io.restest.core.execution.ParameterValue;
import io.restest.core.execution.Payload;
import io.restest.core.execution.SequenceStep;
import io.restest.core.execution.StatusLine;
import io.restest.core.execution.TestCase;
import io.restest.core.execution.ValueOrigin;
import io.restest.core.gen.ValueProvider;
import io.restest.core.json.JsonText;
import io.restest.core.json.JsonValue;
import io.restest.core.model.ApiModel;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.Parameter;
import io.restest.core.model.ParameterLocation;
import io.restest.core.model.RequestBodyModel;
import io.restest.core.schema.CanonicalSchema;
import io.restest.core.schema.NumberKind;
import io.restest.core.schema.NumberSchema;
import io.restest.core.schema.ObjectSchema;
import io.restest.core.schema.StringSchema;
import io.restest.core.exec.EngineSettings;
import io.restest.core.settings.MemorySettings;
import io.restest.core.settings.ScheduleSettings;
import io.restest.core.settings.SequenceSettings;
import io.restest.core.settings.Settings;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.function.Function;
import java.util.random.RandomGenerator;
import org.junit.jupiter.api.Test;

class SequencesTest {

    private static final ApiModel PET_CLINIC = TheCorpus.priority("pet-clinic");
    private static final long SEED = 20261003L;
    private static final Operation ADD_OWNER = operation(PET_CLINIC, HttpMethod.POST, "/owners");

    private static final CanonicalSchema ANY_WHOLE_NUMBER = NumberSchema.of(NumberKind.INTEGER);

    private static final List<String> SHAPES = List.of("readAfterDelete", "deleteTwice",
            "writeUnderDeleted", "putTwice", "safeGet", "createTwice");

    @Test
    void create_twice_sends_the_same_creation_again_once_the_first_was_accepted() {
        List<Sent> sent = run(Sequences.Shape.CREATE_TWICE, ADD_OWNER, created("{\"id\":895}"));

        assertThat(sent).hasSize(2);
        TestCase first = sent.get(0).request();
        TestCase again = sent.get(1).request();
        assertThat(again.operation()).isEqualTo(ADD_OWNER.id());
        assertThat(again.parameterValues()).isEqualTo(first.parameterValues());
        assertThat(again.body()).isEqualTo(first.body());
        assertThat(again.id()).isNotEqualTo(first.id());
        assertThat(again.intent()).isEqualTo(Intent.UNKNOWN);
        assertThat(again.sequence().orElseThrow())
                .returns("createTwice", SequenceStep::shape)
                .returns(2, SequenceStep::step)
                .returns(List.of(sent.get(0).answer().id()), SequenceStep::follows);
    }

    @Test
    void a_refused_creation_ends_the_sequence() {
        List<Sent> sent = run(Sequences.Shape.CREATE_TWICE, ADD_OWNER, request -> reply(request,
                400, "{\"message\":\"no\"}"));

        assertThat(sent).hasSize(1);
    }

    @Test
    void read_after_delete_reads_deletes_reads_again_and_reads_what_hung_from_it() {
        List<Sent> sent = run(Sequences.Shape.READ_AFTER_DELETE, ADD_OWNER, request ->
                switch (method(request)) {
                    case POST -> reply(request, 201, "{\"firstName\":\"George\",\"id\":895}");
                    case DELETE -> reply(request, 204, "");
                    default -> reply(request, deleted(request) ? 404 : 200, "{\"id\":895}");
                });

        assertThat(sent).extracting(each -> method(each.request()) + " " + path(each.request()))
                .containsExactly(
                        "POST /owners",
                        "GET /owners/{ownerId}",
                        "DELETE /owners/{ownerId}",
                        "GET /owners/{ownerId}",
                        "GET /owners/{ownerId}/pets/{petId}");
        for (Sent later : sent.subList(1, sent.size())) {
            ParameterValue owner = later.request().parameterValue("ownerId",
                    ParameterLocation.PATH).orElseThrow();
            assertThat(owner.value()).isEqualTo(JsonValue.of(new BigDecimal("895")));
            assertThat(owner.origin())
                    .describedAs("every identifier the series uses is the one it created")
                    .isEqualTo(new ValueOrigin.Derived(sent.get(0).answer().id(),
                            "the 'id' of what POST /owners created, earlier in this series"));
        }
        assertThat(sent).extracting(each -> each.request().intent())
                .containsExactly(Intent.UNKNOWN, Intent.UNKNOWN, Intent.UNKNOWN,
                        Intent.REFUSAL_EXPECTED, Intent.REFUSAL_EXPECTED);
        InteractionId creation = sent.get(0).answer().id();
        InteractionId deletion = sent.get(2).answer().id();
        assertThat(sent.get(3).request().sequence().orElseThrow().follows())
                .describedAs("the read after the deletion names what it follows")
                .containsExactly(creation, deletion);
        assertThat(sent.get(3).request().parameterValues())
                .describedAs("the second read is the first one again")
                .isEqualTo(sent.get(1).request().parameterValues());
    }

    @Test
    void a_refused_deletion_ends_the_sequence() {
        List<Sent> sent = run(Sequences.Shape.READ_AFTER_DELETE, ADD_OWNER, request ->
                switch (method(request)) {
                    case POST -> reply(request, 201, "{\"id\":895}");
                    case DELETE -> reply(request, 409, "{\"message\":\"has pets\"}");
                    default -> reply(request, 200, "{\"id\":895}");
                });

        assertThat(sent).extracting(each -> method(each.request()))
                .containsExactly(HttpMethod.POST, HttpMethod.GET, HttpMethod.DELETE);
    }

    @Test
    void with_nothing_in_the_response_the_identifier_is_read_from_the_location_header() {
        List<Sent> sent = run(Sequences.Shape.DELETE_TWICE, ADD_OWNER, request ->
                method(request) == HttpMethod.POST
                        ? reply(request, 201, "", "Location", "/api/owners/895")
                        : reply(request, 204, ""));

        assertThat(sent).hasSize(3);
        ParameterValue owner = sent.get(1).request().parameterValue("ownerId",
                ParameterLocation.PATH).orElseThrow();
        assertThat(owner.value())
                .describedAs("a number, because the gap is declared as one; and matched by the end "
                        + "of the address, since pet-clinic leaves out the base it is served under")
                .isEqualTo(JsonValue.of(new BigDecimal("895")));
        assertThat(owner.origin()).isEqualTo(new ValueOrigin.Derived(sent.get(0).answer().id(),
                "the identifier in the Location header POST /owners answered with, earlier in "
                        + "this series"));
    }

    @Test
    void delete_twice_deletes_the_same_thing_twice_and_expects_nothing_of_the_second() {
        List<Sent> sent = run(Sequences.Shape.DELETE_TWICE, ADD_OWNER, request ->
                method(request) == HttpMethod.POST
                        ? reply(request, 201, "{\"id\":895}")
                        : reply(request, deleted(request) ? 404 : 204, ""));

        assertThat(sent).extracting(each -> method(each.request()))
                .containsExactly(HttpMethod.POST, HttpMethod.DELETE, HttpMethod.DELETE);
        assertThat(sent.get(2).request().intent())
                .describedAs("a second deletion may answer 404 or a success; only a failure is "
                        + "wrong")
                .isEqualTo(Intent.UNKNOWN);
        assertThat(sent.get(2).request().parameterValues())
                .isEqualTo(sent.get(1).request().parameterValues());
    }

    @Test
    void an_identifier_that_cannot_be_read_ends_the_sequence_before_anything_is_sent() {
        List<Sent> sent = run(Sequences.Shape.DELETE_TWICE, ADD_OWNER, request ->
                reply(request, 201, "{\"firstName\":\"George\"}"));

        assertThat(sent).hasSize(1);
    }

    @Test
    void a_pet_is_identified_by_its_own_id_and_deleted_where_pets_are() {
        Operation addPet = operation(PET_CLINIC, HttpMethod.POST, "/owners/{ownerId}/pets");

        List<Sent> sent = run(Sequences.Shape.DELETE_TWICE, addPet, request ->
                method(request) == HttpMethod.POST
                        ? reply(request, 201, "{\"name\":\"Leo\",\"id\":14,\"ownerId\":11}")
                        : reply(request, 204, ""));

        assertThat(sent.get(1).request().operation())
                .isEqualTo(operation(PET_CLINIC, HttpMethod.DELETE, "/pets/{petId}").id());
        assertThat(sent.get(1).request().parameterValue("petId", ParameterLocation.PATH)
                .orElseThrow().value()).isEqualTo(JsonValue.of(new BigDecimal("14")));
    }

    @Test
    void write_under_deleted_deletes_the_thing_then_adds_or_changes_something_under_it() {
        List<Sent> sent = run(Sequences.Shape.WRITE_UNDER_DELETED, ADD_OWNER, request ->
                switch (method(request)) {
                    case POST -> path(request).equals("/owners")
                            ? reply(request, 201, "{\"id\":895}")
                            : reply(request, 404, "{\"message\":\"no such owner\"}");
                    case DELETE -> reply(request, 204, "");
                    default -> reply(request, 404, "");
                });

        assertThat(sent).hasSize(3);
        TestCase write = sent.get(2).request();
        assertThat(path(write)).startsWith("/owners/{ownerId}/pets");
        assertThat(write.parameterValue("ownerId", ParameterLocation.PATH).orElseThrow().value())
                .isEqualTo(JsonValue.of(new BigDecimal("895")));
        assertThat(write.sequence().orElseThrow().follows())
                .containsExactly(sent.get(0).answer().id(), sent.get(1).answer().id());
        assertThat(write.intent())
                .describedAs("adding or changing something under a thing the API deleted should "
                        + "be refused")
                .isEqualTo(method(write) == HttpMethod.DELETE
                        ? Intent.UNKNOWN : Intent.REFUSAL_EXPECTED);
    }

    @Test
    void put_twice_sends_the_same_replacement_twice_reading_after_each() {
        Operation addPetType = operation(PET_CLINIC, HttpMethod.POST, "/pettypes");

        List<Sent> sent = run(Sequences.Shape.PUT_TWICE, addPetType, request ->
                switch (method(request)) {
                    case POST -> reply(request, 201, "{\"name\":\"cat\",\"id\":835}");
                    case PUT -> reply(request, 204, "");
                    default -> reply(request, 200, "{\"name\":\"cat\",\"id\":835}");
                });

        assertThat(sent).extracting(each -> method(each.request()))
                .containsExactly(HttpMethod.POST, HttpMethod.PUT, HttpMethod.GET, HttpMethod.PUT,
                        HttpMethod.GET);
        TestCase put = sent.get(1).request();
        assertThat(put.parameterValue("petTypeId", ParameterLocation.PATH).orElseThrow().value())
                .isEqualTo(JsonValue.of(new BigDecimal("835")));
        assertThat(((JsonValue.JsonObject) put.body().orElseThrow().value()).member("id"))
                .describedAs("PetType declares its id as something a request may send, so the "
                        + "replacement says which thing it replaces with the thing's own")
                .contains(JsonValue.of(new BigDecimal("835")));
        assertThat(sent.get(3).request().body()).isEqualTo(put.body());
        assertThat(sent.get(4).request().sequence().orElseThrow().follows())
                .describedAs("the last read names the read it should agree with")
                .containsExactly(sent.get(0).answer().id(), sent.get(2).answer().id(),
                        sent.get(3).answer().id());
    }

    @Test
    void safe_get_reads_the_thing_reads_around_it_and_reads_it_again() {
        List<Sent> sent = run(Sequences.Shape.SAFE_GET, ADD_OWNER, request ->
                method(request) == HttpMethod.POST
                        ? reply(request, 201, "{\"id\":895}")
                        : reply(request, 200, "{\"id\":895}"));

        assertThat(sent).extracting(each -> method(each.request()) + " " + path(each.request()))
                .containsExactly(
                        "POST /owners",
                        "GET /owners/{ownerId}",
                        "GET /owners",
                        "GET /owners/{ownerId}");
        assertThat(sent.get(3).request().parameterValues())
                .isEqualTo(sent.get(1).request().parameterValues());
        assertThat(sent).extracting(each -> each.request().intent())
                .containsOnly(Intent.UNKNOWN);
    }

    @Test
    void no_response_to_a_step_the_question_needs_ends_the_sequence() {
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(PET_CLINIC, SEED,
                List.of(), Plans.onlySequences(), Settings.defaults().withSequences(
                        only(Sequences.Shape.READ_AFTER_DELETE)));
        Sequences series = generator.sequences().orElseThrow();
        TestCase first = firstStepOf(generator, ADD_OWNER);

        Optional<Sequences.Next> read = series.heard(first,
                Optional.of(reply(first, 201, "{\"id\":895}")));
        TestCase built = series.build(read.orElseThrow()).orElseThrow();

        assertThat(series.heard(built, Optional.empty())).isEmpty();
    }

    @Test
    void a_number_too_long_to_write_out_is_no_identifier() {
        ApiModel api = things(ANY_WHOLE_NUMBER, ANY_WHOLE_NUMBER, ANY_WHOLE_NUMBER);
        List<Function<TestCase, Interaction>> answers = List.of(
                request -> reply(request, 201, "{\"id\":1e2147483647}"),
                request -> reply(request, 201, "{\"id\":\"1e2147483647\"}"),
                request -> reply(request, 201, "", "Location", "/things/1e2147483647"));

        for (Function<TestCase, Interaction> answer : answers) {
            assertThat(run(api, Sequences.Shape.DELETE_TWICE, addThing(api), answer))
                    .describedAs("two thousand million digits do not fit in an address, nor in "
                            + "the memory of the machine writing one")
                    .hasSize(1);
        }
        ApiModel words = things(StringSchema.of(), StringSchema.of(), StringSchema.of());
        assertThat(run(words, Sequences.Shape.DELETE_TWICE, addThing(words), request ->
                reply(request, 201, "{\"id\":1e2147483647}")))
                .describedAs("nor as a word, where the gap wants one")
                .hasSize(1);
    }

    @Test
    void a_word_longer_than_any_number_is_not_read_as_a_number() {
        ApiModel api = things(ANY_WHOLE_NUMBER, ANY_WHOLE_NUMBER, ANY_WHOLE_NUMBER);
        String digits = "9".repeat(JsonText.LONGEST_NUMBER_IN_A_REPLY + 1);

        assertThat(run(api, Sequences.Shape.DELETE_TWICE, addThing(api), request ->
                reply(request, 201, "{\"id\":\"" + digits + "\"}")))
                .describedAs("reading a number takes longer the longer it is, on the thread that "
                        + "decides what to send")
                .hasSize(1);
    }

    @Test
    void an_identifier_found_as_a_word_is_not_read_as_a_number_too_large_for_a_body() {
        ApiModel api = things(StringSchema.of(), StringSchema.of(), StringSchema.of());

        List<Sent> sent = run(api, Sequences.Shape.PUT_TWICE, addThing(api), request ->
                request.operation().value().equals("addThing")
                        ? reply(request, 201, "{\"id\":\"1e2146483646\"}")
                        : reply(request, 200, ""));

        TestCase put = sent.get(1).request();
        assertThat(put.parameterValue("thingId", ParameterLocation.PATH).orElseThrow().value())
                .isEqualTo(JsonValue.of("1e2146483646"));
        assertThat(((JsonValue.JsonObject) put.body().orElseThrow().value()).member("id"))
                .describedAs("the body's id is a number, and this word as a number is two "
                        + "thousand million digits long")
                .isNotEqualTo(Optional.of(JsonValue.of(new BigDecimal("1e2146483646"))));
    }

    @Test
    void a_number_goes_where_a_word_is_wanted_only_in_a_name_of_identifiers() {
        ApiModel teams = ApiModel.of("Teams", "1.0", List.of(
                Operation.of(HttpMethod.POST, "/teams").withRequestBody(RequestBodyModel.json(
                                ObjectSchema.of(Map.of("name", StringSchema.of()), Set.of("name")),
                                true))
                        .withId(OperationId.of("addTeam")),
                Operation.of(HttpMethod.DELETE, "/teams/{team_slug}", List.of(Parameter.of(
                                "team_slug", ParameterLocation.PATH, true, StringSchema.of())))
                        .withId(OperationId.of("deleteTeam"))));

        List<Sent> sent = run(teams, Sequences.Shape.DELETE_TWICE,
                teams.operation(OperationId.of("addTeam")).orElseThrow(), request ->
                        reply(request, 201, "{\"id\":1234567,\"slug\":\"justice-league\"}"));

        assertThat(sent)
                .describedAs("a team's number is not its slug, so nothing is deleted by it")
                .hasSize(1);
    }

    @Test
    void past_twice_the_requests_in_flight_the_oldest_waiting_step_is_forgotten_with_its_sequence() {
        ScheduleSettings schedule = ScheduleSettings.defaults();
        Settings oneAtATime = Settings.defaults()
                .withSchedule(new ScheduleSettings(1, schedule.announcementsAllowedToPileUp(),
                        schedule.stragglerGrace(), schedule.interruptGrace(), schedule.openingLap(),
                        schedule.openingLapPatience(), schedule.stopAfterRequests(),
                        schedule.requestsBeforeStopping(), schedule.interruptWritingGrace(),
                        schedule.interruptLookingGrace(),
                        schedule.stopWhenTheOpeningLapIsRefused(), schedule.waitWhenToldTo(),
                        schedule.firstGuessedWait(), schedule.longestGuessedWait()))
                .withEngine(EngineSettings.defaults().withConcurrency(1, 1, 1))
                .withSequences(only(Sequences.Shape.CREATE_TWICE));
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(PET_CLINIC, SEED,
                List.of(), Plans.onlySequences(), oneAtATime);
        Sequences series = generator.sequences().orElseThrow();

        TestCase oldest = firstStepOf(generator, ADD_OWNER);
        TestCase second = firstStepOf(generator, ADD_OWNER);
        TestCase third = firstStepOf(generator, ADD_OWNER);

        assertThat(series.stepsPlanned(oldest)).isZero();
        assertThat(series.stepsPlanned(second)).isEqualTo(2);
        assertThat(series.stepsPlanned(third)).isEqualTo(2);
        assertThat(series.heard(oldest, Optional.of(reply(oldest, 201, "{\"id\":895}"))))
                .isEmpty();
    }

    @Test
    void a_creation_answered_with_an_array_names_no_thing_and_a_wrapper_is_looked_inside() {
        assertThat(run(Sequences.Shape.DELETE_TWICE, ADD_OWNER, request ->
                reply(request, 201, "[{\"id\":895}]"))).hasSize(1);

        List<Sent> wrapped = run(Sequences.Shape.DELETE_TWICE, ADD_OWNER, request ->
                method(request) == HttpMethod.POST
                        ? reply(request, 201, "{\"data\":{\"id\":895}}")
                        : reply(request, 204, ""));
        assertThat(wrapped).hasSize(3);
        assertThat(wrapped.get(1).request().parameterValue("ownerId", ParameterLocation.PATH)
                .orElseThrow().value()).isEqualTo(JsonValue.of(new BigDecimal("895")));
    }

    @Test
    void a_response_handing_back_the_owner_names_no_pet() {
        Operation addPet = operation(PET_CLINIC, HttpMethod.POST, "/owners/{ownerId}/pets");

        List<Sent> sent = run(Sequences.Shape.DELETE_TWICE, addPet, request -> {
            if (method(request) != HttpMethod.POST) {
                return reply(request, 204, "");
            }
            JsonValue owner = request.parameterValue("ownerId", ParameterLocation.PATH)
                    .orElseThrow().value();
            return reply(request, 201, "{\"id\":" + JsonText.write(owner)
                    + ",\"firstName\":\"George\",\"pets\":[{\"id\":14}]}");
        });

        assertThat(sent)
                .describedAs("the id is the one the creation was sent in its own address, and "
                        + "the pet inside the list is not looked for")
                .hasSize(1);
    }

    @Test
    void after_a_deletion_only_accepted_no_refusal_is_expected() {
        List<Sent> sent = run(Sequences.Shape.READ_AFTER_DELETE, ADD_OWNER, request ->
                switch (method(request)) {
                    case POST -> reply(request, 201, "{\"id\":895}");
                    case DELETE -> reply(request, 202, "");
                    default -> reply(request, 200, "{\"id\":895}");
                });

        assertThat(sent).hasSize(5);
        assertThat(sent).extracting(each -> each.request().intent())
                .describedAs("202 promises a deletion without saying it is done, so the thing may "
                        + "rightly be there a moment later")
                .containsOnly(Intent.UNKNOWN);
    }

    @Test
    void a_step_the_identifier_does_not_fit_is_left_out() {
        ApiModel api = things(StringSchema.ofFormat("uuid"), ANY_WHOLE_NUMBER, ANY_WHOLE_NUMBER);

        List<Sent> sent = run(api, Sequences.Shape.PUT_TWICE, addThing(api), request ->
                request.operation().value().equals("addThing")
                        ? reply(request, 201, "{\"id\":12}")
                        : reply(request, 200, ""));

        assertThat(sent).extracting(each -> each.request().operation().value())
                .describedAs("the reads want a uuid and the thing is 12, so neither is sent; the "
                        + "second replacement, which is the question, still is")
                .containsExactly("addThing", "replaceThing", "replaceThing");
    }

    @Test
    void an_identifier_given_as_a_number_fills_a_gap_declared_as_a_string() {
        ApiModel api = things(ANY_WHOLE_NUMBER, ANY_WHOLE_NUMBER, StringSchema.of());

        List<Sent> sent = run(api, Sequences.Shape.DELETE_TWICE, addThing(api), request ->
                request.operation().value().equals("addThing")
                        ? reply(request, 201, "{\"id\":12}")
                        : reply(request, 204, ""));

        assertThat(sent).hasSize(3);
        assertThat(sent.get(1).request().parameterValue("thingId", ParameterLocation.PATH)
                .orElseThrow().value()).isEqualTo(JsonValue.of("12"));
    }

    @Test
    void the_parts_of_a_location_are_split_before_their_escapes_are_undone() {
        ApiModel api = things(StringSchema.of(), StringSchema.of(), StringSchema.of());

        List<Sent> sent = run(api, Sequences.Shape.DELETE_TWICE, addThing(api), request ->
                request.operation().value().equals("addThing")
                        ? reply(request, 201, "", "Location", "/api/things/a%2Fb+c")
                        : reply(request, 204, ""));

        assertThat(sent).hasSize(3);
        assertThat(sent.get(1).request().parameterValue("thingId", ParameterLocation.PATH)
                .orElseThrow().value()).isEqualTo(JsonValue.of("a/b+c"));
    }

    @Test
    void a_sequence_reads_the_response_to_its_creation_whatever_the_memory_settings() {
        MemorySettings readsNothing = MemorySettings.defaults();
        readsNothing = new MemorySettings(readsNothing.mostValuesUnderOneName(),
                readsNothing.mostNames(), 0, 0, 0, readsNothing.identifiersByResource(),
                readsNothing.identifiersByResourceFirst(), false, readsNothing.pluralIdentifiers(),
                readsNothing.namesByResource());
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(PET_CLINIC, SEED,
                List.of(), Plans.onlySequences(), Settings.defaults().withMemory(readsNothing)
                        .withSequences(only(Sequences.Shape.DELETE_TWICE)));

        List<Sent> sent = run(generator, ADD_OWNER, request -> method(request) == HttpMethod.POST
                ? reply(request, 201, "{\"id\":895}")
                : reply(request, 204, ""));

        assertThat(sent).hasSize(3);
    }

    @Test
    void with_every_shape_switched_off_no_creation_starts_a_sequence() {
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(PET_CLINIC, SEED,
                List.of(), Plans.onlySequences(), Settings.defaults().withSequences(
                        SequenceSettings.noneSent()));

        assertThat(generator.sequences()).isEmpty();
        assertThat(generator.generate(ADD_OWNER).orElseThrow().sequence()).isEmpty();
    }

    @Test
    void each_shape_is_switched_on_by_its_own_setting_alone() {
        for (String name : SHAPES) {
            Map<String, String> given = new HashMap<>();
            for (String each : SHAPES) {
                given.put("sequences." + each, String.valueOf(each.equals(name)));
            }
            SequenceSettings only = Settings.from(given).sequences();

            assertThat(Arrays.stream(Sequences.Shape.values()).filter(shape -> shape.isOn(only))
                            .map(Sequences.Shape::named))
                    .describedAs("switched on with only sequences.%s", name)
                    .containsExactly(name);
        }
    }

    @Test
    void the_shapes_keep_the_order_the_draw_follows() {
        assertThat(Arrays.stream(Sequences.Shape.values()).map(Sequences.Shape::named))
                .containsExactlyElementsOf(SHAPES);
    }

    @Test
    void every_shape_sends_each_step_it_plans_numbered_with_what_it_follows_expects_and_does() {
        assertThat(lines(PET_CLINIC, Sequences.Shape.READ_AFTER_DELETE, ADD_OWNER)).containsExactly(
                "1 of 5, POST /owners, after [], UNKNOWN: create a thing to read after deleting it",
                "2 of 5, GET /owners/{ownerId}, after [1], UNKNOWN: read what was created: it "
                        + "should be there",
                "3 of 5, DELETE /owners/{ownerId}, after [1], UNKNOWN: delete it",
                "4 of 5, GET /owners/{ownerId}, after [1, 3], REFUSAL_EXPECTED: read it again: the "
                        + "API said it deleted it, so it should be gone",
                "5 of 5, GET /owners/{ownerId}/pets/{petId}, after [1, 3], REFUSAL_EXPECTED: read "
                        + "/owners/{ownerId}/pets/{petId} under what was deleted: it should be gone "
                        + "too");
        assertThat(lines(PET_CLINIC, Sequences.Shape.DELETE_TWICE, ADD_OWNER)).containsExactly(
                "1 of 3, POST /owners, after [], UNKNOWN: create a thing to delete twice",
                "2 of 3, DELETE /owners/{ownerId}, after [1], UNKNOWN: delete what was created",
                "3 of 3, DELETE /owners/{ownerId}, after [1, 2], UNKNOWN: delete it again: not "
                        + "found and a success are both right answers, a server error is not");
        assertThat(lines(PET_CLINIC, Sequences.Shape.WRITE_UNDER_DELETED, ADD_OWNER))
                .containsExactly(
                        "1 of 3, POST /owners, after [], UNKNOWN: create a thing to write under "
                                + "once it has been deleted",
                        "2 of 3, DELETE /owners/{ownerId}, after [1], UNKNOWN: delete what was "
                                + "created",
                        "3 of 3, POST /owners/{ownerId}/pets/{petId}/visits, after [1, 2], "
                                + "REFUSAL_EXPECTED: POST /owners/{ownerId}/pets/{petId}/visits "
                                + "under what was deleted: it should be refused");
        assertThat(lines(PET_CLINIC, Sequences.Shape.PUT_TWICE,
                operation(PET_CLINIC, HttpMethod.POST, "/pettypes"))).containsExactly(
                "1 of 5, POST /pettypes, after [], UNKNOWN: create a thing to replace twice",
                "2 of 5, PUT /pettypes/{petTypeId}, after [1], UNKNOWN: replace what was created",
                "3 of 5, GET /pettypes/{petTypeId}, after [1, 2], UNKNOWN: read it: it should be "
                        + "what was sent",
                "4 of 5, PUT /pettypes/{petTypeId}, after [1, 2], UNKNOWN: the same replacement "
                        + "again",
                "5 of 5, GET /pettypes/{petTypeId}, after [1, 3, 4], UNKNOWN: read it again: it "
                        + "should be as it was after the first replacement");
        ApiModel notes = notes();
        assertThat(lines(notes, Sequences.Shape.SAFE_GET,
                notes.operation(OperationId.of("addNote")).orElseThrow())).containsExactly(
                "1 of 6, POST /notes, after [], UNKNOWN: create a thing to read around",
                "2 of 6, GET /notes/{noteId}, after [1], UNKNOWN: read what was created",
                "3 of 6, GET /notes/{noteId}, after [1], UNKNOWN: read it with some of its "
                        + "optional parameters",
                "4 of 6, HEAD /notes/{noteId}, after [1], UNKNOWN: ask for its headers only",
                "5 of 6, GET /notes, after [1], UNKNOWN: read the list it belongs to",
                "6 of 6, GET /notes/{noteId}, after [1, 2], UNKNOWN: read it once more: reading "
                        + "should have changed nothing");
        assertThat(lines(PET_CLINIC, Sequences.Shape.CREATE_TWICE, ADD_OWNER)).containsExactly(
                "1 of 2, POST /owners, after [], UNKNOWN: create a thing, to send the same "
                        + "creation again",
                "2 of 2, POST /owners, after [1], UNKNOWN: the same creation again: refused as a "
                        + "duplicate or made twice, but not a server error");
    }

    @Test
    void a_step_left_out_keeps_the_numbering_and_a_step_follows_only_answered_steps() {
        ApiModel api = things(StringSchema.ofFormat("uuid"), ANY_WHOLE_NUMBER, ANY_WHOLE_NUMBER);
        List<Step> unbuilt = drive(generatorFor(api, Sequences.Shape.PUT_TWICE), addThing(api),
                request -> Optional.of(request.operation().value().equals("addThing")
                        ? reply(request, 201, "{\"id\":12}")
                        : reply(request, 200, "")));

        assertThat(lines(api, unbuilt))
                .describedAs("the reads want a uuid and the thing is 12, so steps 3 and 5 are "
                        + "never built")
                .containsExactly(
                        "1 of 5, POST /things, after [], UNKNOWN: create a thing to replace twice",
                        "2 of 5, PUT /things/{thingId}, after [1], UNKNOWN: replace what was "
                                + "created",
                        "4 of 5, PUT /things/{thingId}, after [1, 2], UNKNOWN: the same "
                                + "replacement again");

        Operation addPetType = operation(PET_CLINIC, HttpMethod.POST, "/pettypes");
        List<Step> unanswered = drive(generatorFor(PET_CLINIC, Sequences.Shape.PUT_TWICE),
                addPetType, request -> request.sequence().orElseThrow().step() == 3
                        ? Optional.empty()
                        : Optional.of(reply(request, method(request) == HttpMethod.POST ? 201 : 200,
                                "{\"id\":835}")));

        assertThat(lines(PET_CLINIC, unanswered))
                .extracting(line -> line.substring(0, line.indexOf(", after ")))
                .containsExactly("1 of 5, POST /pettypes", "2 of 5, PUT /pettypes/{petTypeId}",
                        "3 of 5, GET /pettypes/{petTypeId}", "4 of 5, PUT /pettypes/{petTypeId}",
                        "5 of 5, GET /pettypes/{petTypeId}");
        assertThat(lines(PET_CLINIC, unanswered).get(4))
                .describedAs("the last read follows steps 1, 3 and 4, and nothing answered step 3")
                .contains(" after [1, 4], ");
    }

    @Test
    void the_write_under_a_deleted_thing_draws_once_or_not_at_all() {
        Creations creations = Creations.among(PET_CLINIC.operations());
        Operation addPet = operation(PET_CLINIC, HttpMethod.POST, "/owners/{ownerId}/pets");
        assertThat(StepsOfASequence.writesUnder(creations.of(addPet).orElseThrow()))
                .extracting(under -> under.operation().method() + " " + under.operation().path())
                .containsExactly("POST /owners/{ownerId}/pets/{petId}/visits");
        assertThat(StepsOfASequence.writesUnder(creations.of(ADD_OWNER).orElseThrow()))
                .hasSizeGreaterThan(1);
        CountingDraws shapes = new CountingDraws(SEED);
        Sequences series = new Sequences(PET_CLINIC, creations,
                only(Sequences.Shape.WRITE_UNDER_DELETED), 8, 16,
                new Sequences.Draws(shapes, new SplittableRandom(SEED)),
                (operation, values, optional) -> Optional.of(TestCase.of(operation.id(),
                        List.of())));
        ValueProvider nothing = request -> Optional.empty();

        assertThat(series.begin(addPet, nothing, nothing)).isPresent();
        assertThat(shapes.draws)
                .describedAs("one kind switched on, one write under a pet: nothing to choose")
                .isZero();
        assertThat(series.begin(ADD_OWNER, nothing, nothing)).isPresent();
        assertThat(shapes.draws)
                .describedAs("one kind switched on, several writes under an owner")
                .isEqualTo(1);
    }

    // --- driving a series ----------------------------------------------------------------------

    private record Sent(TestCase request, Interaction answer) {
    }

    // planned: how many steps its series plans, asked while the step awaits its answer.
    private record Step(TestCase request, int planned, Optional<Interaction> answer) {
    }

    // Every step answered with a success.
    private static List<String> lines(ApiModel model, Sequences.Shape shape, Operation creation) {
        return lines(model, drive(generatorFor(model, shape), creation, request -> Optional.of(
                switch (model.operation(request.operation()).orElseThrow().method()) {
                    case POST -> reply(request, 201, "{\"id\":895}");
                    case DELETE -> reply(request, 204, "");
                    default -> reply(request, 200, "{\"id\":895}");
                })));
    }

    // Each step as its number and the plan's size, operation, the steps whose exchanges it follows,
    // intent and description.
    private static List<String> lines(ApiModel model, List<Step> steps) {
        Map<InteractionId, Integer> stepOf = new HashMap<>();
        for (Step step : steps) {
            step.answer().ifPresent(answer -> stepOf.put(answer.id(),
                    step.request().sequence().orElseThrow().step()));
        }
        List<String> lines = new ArrayList<>();
        for (Step step : steps) {
            SequenceStep where = step.request().sequence().orElseThrow();
            Operation operation = model.operation(step.request().operation()).orElseThrow();
            lines.add(where.step() + " of " + step.planned() + ", " + operation.method() + " "
                    + operation.path() + ", after "
                    + where.follows().stream().map(stepOf::get).toList() + ", "
                    + step.request().intent() + ": " + where.description());
        }
        return lines;
    }

    private static List<Step> drive(RandomTestCaseGenerator generator, Operation creation,
            Function<TestCase, Optional<Interaction>> api) {
        Sequences series = generator.sequences().orElseThrow();
        List<Step> steps = new ArrayList<>();
        TestCase step = firstStepOf(generator, creation);
        while (true) {
            int planned = series.stepsPlanned(step);
            Optional<Interaction> answer = api.apply(step);
            steps.add(new Step(step, planned, answer));
            Optional<Sequences.Next> next = series.heard(step, answer);
            Optional<TestCase> built = Optional.empty();
            while (next.isPresent() && built.isEmpty()) {
                built = series.build(next.get());
                if (built.isEmpty()) {
                    next = series.notBuilt(next.get());
                }
            }
            if (built.isEmpty()) {
                return steps;
            }
            step = built.get();
        }
    }

    private static RandomTestCaseGenerator generatorFor(ApiModel model, Sequences.Shape shape) {
        return new RandomTestCaseGenerator(model, SEED, List.of(), Plans.onlySequences(),
                Settings.defaults().withSequences(only(shape)));
    }

    private static final class CountingDraws implements RandomGenerator {

        private final SplittableRandom numbers;
        private int draws;

        private CountingDraws(long seed) {
            this.numbers = new SplittableRandom(seed);
        }

        @Override
        public long nextLong() {
            draws++;
            return numbers.nextLong();
        }

        @Override
        public int nextInt() {
            draws++;
            return numbers.nextInt();
        }

        @Override
        public int nextInt(int bound) {
            draws++;
            return numbers.nextInt(bound);
        }
    }

    // A read that takes an optional parameter, a HEAD at the same address, and a list beside the
    // creation: every step a safeGet can plan.
    private static ApiModel notes() {
        Parameter noteId = Parameter.of("noteId", ParameterLocation.PATH, true, ANY_WHOLE_NUMBER);
        return ApiModel.of("Notes", "1.0", List.of(
                Operation.of(HttpMethod.POST, "/notes").withRequestBody(RequestBodyModel.json(
                                ObjectSchema.of(Map.of("text", StringSchema.of()), Set.of("text")),
                                true))
                        .withId(OperationId.of("addNote")),
                Operation.of(HttpMethod.GET, "/notes").withId(OperationId.of("listNotes")),
                Operation.of(HttpMethod.GET, "/notes/{noteId}", List.of(noteId, Parameter.of(
                                "fields", ParameterLocation.QUERY, false, StringSchema.of())))
                        .withId(OperationId.of("getNote")),
                Operation.of(HttpMethod.HEAD, "/notes/{noteId}", List.of(noteId))
                        .withId(OperationId.of("headNote"))));
    }

    private static List<Sent> run(Sequences.Shape shape, Operation creation,
            Function<TestCase, Interaction> api) {
        return run(PET_CLINIC, shape, creation, api);
    }

    private static List<Sent> run(ApiModel model, Sequences.Shape shape, Operation creation,
            Function<TestCase, Interaction> api) {
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(model, SEED, List.of(),
                Plans.onlySequences(), Settings.defaults().withSequences(only(shape)));
        List<Sent> sent = run(generator, creation, api);
        assertThat(sent.get(0).request().sequence().orElseThrow().shape())
                .isEqualTo(shape.named());
        return sent;
    }

    private static List<Sent> run(RandomTestCaseGenerator generator, Operation creation,
            Function<TestCase, Interaction> api) {
        return drive(generator, creation, request -> Optional.of(api.apply(request))).stream()
                .map(step -> new Sent(step.request(), step.answer().orElseThrow()))
                .toList();
    }

    private static TestCase firstStepOf(RandomTestCaseGenerator generator, Operation creation) {
        return generator.generate(creation).orElseThrow();
    }

    private static SequenceSettings only(Sequences.Shape shape) {
        return new SequenceSettings(
                shape == Sequences.Shape.READ_AFTER_DELETE,
                shape == Sequences.Shape.DELETE_TWICE,
                shape == Sequences.Shape.WRITE_UNDER_DELETED,
                shape == Sequences.Shape.PUT_TWICE,
                shape == Sequences.Shape.SAFE_GET,
                shape == Sequences.Shape.CREATE_TWICE);
    }

    private static ApiModel things(CanonicalSchema read, CanonicalSchema replace,
            CanonicalSchema delete) {
        RequestBodyModel named = RequestBodyModel.json(ObjectSchema.of(Map.of("name",
                StringSchema.of()), Set.of("name")), true);
        // A replacement says which thing it replaces, by a number of its own.
        RequestBodyModel replacement = RequestBodyModel.json(ObjectSchema.of(Map.of("name",
                StringSchema.of(), "id", ANY_WHOLE_NUMBER), Set.of("name", "id")), true);
        return ApiModel.of("Things", "1.0", List.of(
                Operation.of(HttpMethod.POST, "/things").withRequestBody(named)
                        .withId(OperationId.of("addThing")),
                Operation.of(HttpMethod.GET, "/things/{thingId}", List.of(thingId(read)))
                        .withId(OperationId.of("getThing")),
                Operation.of(HttpMethod.PUT, "/things/{thingId}", List.of(thingId(replace)))
                        .withRequestBody(replacement).withId(OperationId.of("replaceThing")),
                Operation.of(HttpMethod.DELETE, "/things/{thingId}", List.of(thingId(delete)))
                        .withId(OperationId.of("deleteThing"))));
    }

    private static Parameter thingId(CanonicalSchema schema) {
        return Parameter.of("thingId", ParameterLocation.PATH, true, schema);
    }

    private static Operation addThing(ApiModel things) {
        return things.operation(OperationId.of("addThing")).orElseThrow();
    }

    private static Function<TestCase, Interaction> created(String body) {
        return request -> reply(request, method(request) == HttpMethod.POST ? 201 : 200, body);
    }

    private static boolean deleted(TestCase request) {
        return request.intent() == Intent.REFUSAL_EXPECTED
                || request.sequence().map(step -> step.step() > 2
                        && step.shape().equals("deleteTwice")).orElse(false);
    }

    private static Interaction reply(TestCase request, int status, String body,
            String... header) {
        List<Header> headers = new ArrayList<>();
        headers.add(Header.of("Content-Type", "application/json"));
        for (int at = 0; at + 1 < header.length; at += 2) {
            headers.add(Header.of(header[at], header[at + 1]));
        }
        HttpResponseRecord response = new HttpResponseRecord(StatusLine.of(status), headers,
                body.isEmpty() ? Optional.empty()
                        : Optional.of(Payload.text(body, "application/json")));
        Optional<Operation> atPetClinic = PET_CLINIC.operation(request.operation());
        return Interaction.answered(request, HttpRequestRecord.of(
                        atPetClinic.map(Operation::method).orElse(HttpMethod.GET),
                        "http://localhost/petclinic/api"
                                + atPetClinic.map(Operation::path).orElse("/")),
                response, Instant.EPOCH, Duration.ofMillis(1));
    }

    private static HttpMethod method(TestCase request) {
        return PET_CLINIC.operation(request.operation()).orElseThrow().method();
    }

    private static String path(TestCase request) {
        return PET_CLINIC.operation(request.operation()).orElseThrow().path();
    }
}
