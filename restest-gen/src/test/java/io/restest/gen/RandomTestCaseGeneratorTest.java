package io.restest.gen;

import static io.restest.gen.Operations.CREATE_PET;
import static io.restest.gen.Operations.LIST_PETS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import io.restest.core.execution.ParameterValue;
import io.restest.core.execution.TestCase;
import io.restest.core.execution.ValueOrigin;
import io.restest.core.json.JsonValue;
import io.restest.core.model.ApiModel;
import io.restest.core.model.BodyContent;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.Parameter;
import io.restest.core.model.ParameterLocation;
import io.restest.core.model.ParameterStyle;
import io.restest.core.model.RequestBodyModel;
import io.restest.core.schema.ChoiceSchema;
import io.restest.core.schema.NothingSchema;
import io.restest.core.schema.ObjectSchema;
import io.restest.core.schema.SchemaMetadata;
import io.restest.core.schema.SchemaReference;
import io.restest.core.schema.StringSchema;
import io.restest.core.schema.UnsupportedSchema;
import io.restest.core.settings.Settings;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class RandomTestCaseGeneratorTest {

    private static final String PINNED_ORDER =
            "stores vets stores pets vets stores stores pets stores stores "
            + "vets stores pets vets vets stores pets pets vets vets";

    private static final Operation UPLOAD_PHOTO = Operation.of(HttpMethod.POST, "/pets/photo")
            .withRequestBody(RequestBodyModel.ofShapes(true,
                    Map.of("multipart/form-data", ObjectSchema.of(Map.of()))));

    private static final List<String> FOUR_OPTIONAL_NAMES = List.of("a", "b", "c", "d");

    private static final Operation FOUR_OPTIONAL_PARAMETERS = Operation.of(HttpMethod.GET, "/search",
            FOUR_OPTIONAL_NAMES.stream()
                    .map(name -> Parameter.of(name, ParameterLocation.QUERY, false, StringSchema.of()))
                    .toList());

    private static final List<String> EIGHT_OPTIONAL_NAMES =
            List.of("opt1", "opt2", "opt3", "opt4", "opt5", "opt6", "opt7", "opt8");

    private static final Operation TWO_REQUIRED_EIGHT_OPTIONAL = Operation.of(HttpMethod.GET,
            "/search", List.of(
                    Parameter.of("q", ParameterLocation.QUERY, true, StringSchema.of()),
                    Parameter.of("opt1", ParameterLocation.QUERY, false, StringSchema.of()),
                    Parameter.of("opt2", ParameterLocation.QUERY, false, StringSchema.of()),
                    Parameter.of("opt3", ParameterLocation.QUERY, false, StringSchema.of()),
                    Parameter.of("opt4", ParameterLocation.QUERY, false, StringSchema.of()),
                    Parameter.of("sort", ParameterLocation.QUERY, true, StringSchema.of()),
                    Parameter.of("opt5", ParameterLocation.QUERY, false, StringSchema.of()),
                    Parameter.of("opt6", ParameterLocation.QUERY, false, StringSchema.of()),
                    Parameter.of("opt7", ParameterLocation.QUERY, false, StringSchema.of()),
                    Parameter.of("opt8", ParameterLocation.QUERY, false, StringSchema.of())));

    private static final Operation MIXED_FILLABILITY = Operation.of(HttpMethod.GET, "/search", List.of(
            Parameter.of("fillableOne", ParameterLocation.QUERY, false, StringSchema.of()),
            Parameter.of("unfillableOne", ParameterLocation.QUERY, false,
                    UnsupportedSchema.of("oneOf is not folded in yet")),
            Parameter.of("fillableTwo", ParameterLocation.QUERY, false, StringSchema.of()),
            Parameter.of("unfillableTwo", ParameterLocation.QUERY, false,
                    UnsupportedSchema.of("oneOf is not folded in yet"))));

    @Test
    @DisplayName("every parameter the API requires is given a value")
    void required_parameters_are_always_filled_in() {
        RandomTestCaseGenerator generator = generatorFor(LIST_PETS);

        TestCase testCase = generator.generate(LIST_PETS).orElseThrow();

        assertThat(testCase.parameterValue("status", ParameterLocation.QUERY)).isPresent();
        assertThat(testCase.operation()).isEqualTo(LIST_PETS.id());
    }

    @Test
    @DisplayName("a parameter the API does not require is sometimes sent and sometimes not")
    void optional_parameters_vary() {
        RandomTestCaseGenerator generator = generatorFor(LIST_PETS);

        List<Boolean> sent = IntStream.range(0, 40)
                .mapToObj(i -> generator.generate(LIST_PETS).orElseThrow())
                .map(testCase -> testCase.parameterValue("limit", ParameterLocation.QUERY)
                        .isPresent())
                .toList();

        assertThat(sent).describedAs("an API behaves differently depending on which optional "
                        + "parameters arrive, so a run has to try it both ways")
                .contains(true).contains(false);
    }

    @Test
    @DisplayName("the request asking for nothing beyond what is required stops being almost "
            + "impossible to draw, however many optional parameters an operation offers")
    void the_required_only_request_is_no_longer_rare() {
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(
                model(TWO_REQUIRED_EIGHT_OPTIONAL), 20260923L, List.of(),
                planOf(step(Campaign.Builtin.RANDOM)));

        List<TestCase> draws = IntStream.range(0, 4000)
                .mapToObj(i -> generator.generate(TWO_REQUIRED_EIGHT_OPTIONAL).orElseThrow())
                .toList();

        assertThat(draws).describedAs("both parameters the API insists on are never left out, "
                        + "whatever else is decided about the eight it merely accepts")
                .allSatisfy(testCase -> {
                    assertThat(testCase.parameterValue("q", ParameterLocation.QUERY)).isPresent();
                    assertThat(testCase.parameterValue("sort", ParameterLocation.QUERY)).isPresent();
                });
        long requiredOnly = draws.stream()
                .filter(testCase -> EIGHT_OPTIONAL_NAMES.stream().noneMatch(name -> testCase
                        .parameterValue(name, ParameterLocation.QUERY).isPresent()))
                .count();
        assertThat(requiredOnly).describedAs("with eight optional parameters, deciding each one "
                        + "with its own independent coin drew this about once in 256 attempts; "
                        + "deciding how many first draws it about half the time, whatever the "
                        + "count - out of %d draws, %d carried none of the eight", draws.size(),
                        requiredOnly)
                .isBetween(1200L, 2800L);
    }

    @Test
    @DisplayName("which optional parameters are chosen does not favour the ones declared first")
    void which_optional_parameters_are_chosen_is_not_positional() {
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(model(FOUR_OPTIONAL_PARAMETERS),
                20260923L, List.of(), planOf(step(Campaign.Builtin.RANDOM)));

        List<TestCase> draws = IntStream.range(0, 4000)
                .mapToObj(i -> generator.generate(FOUR_OPTIONAL_PARAMETERS).orElseThrow())
                .toList();

        List<Long> countPerParameter = FOUR_OPTIONAL_NAMES.stream()
                .map(name -> draws.stream()
                        .filter(testCase -> testCase.parameterValue(name, ParameterLocation.QUERY)
                                .isPresent())
                        .count())
                .toList();

        assertThat(Collections.max(countPerParameter) - Collections.min(countPerParameter))
                .describedAs("how often each of the four was included: %s - a mechanism that "
                        + "settled how many first and then kept adding the earliest-declared ones "
                        + "would spread these far apart instead of keeping them close",
                        countPerParameter)
                .isLessThan(400L);
    }

    @Test
    @DisplayName("with no chance of continuing, a request never carries more than what is required")
    void no_continue_chance_sends_only_what_is_required() {
        Settings none = Settings.from(Map.of("generation.optionalParameterContinueChance", "0"));
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(model(FOUR_OPTIONAL_PARAMETERS),
                20260923L, List.of(), planOf(step(Campaign.Builtin.RANDOM)), none);

        assertThat(IntStream.range(0, 50)
                .mapToObj(i -> generator.generate(FOUR_OPTIONAL_PARAMETERS).orElseThrow()))
                .allSatisfy(testCase -> assertThat(FOUR_OPTIONAL_NAMES).noneMatch(name -> testCase
                        .parameterValue(name, ParameterLocation.QUERY).isPresent()));
    }

    @Test
    @DisplayName("switched off, drawing the count first gives way to one coin per optional parameter")
    void without_drawing_the_count_first_each_optional_parameter_has_its_own_coin() {
        Map<String, String> sure = Map.of("generation.optionalBodyChance", "1",
                "generation.optionalParameterContinueChance", "0");
        Settings off = Settings.from(Map.of("generation.optionalBodyChance", "1",
                "generation.optionalParameterContinueChance", "0",
                "generation.optionalParametersBySize", "false"));
        RandomTestCaseGenerator coins = new RandomTestCaseGenerator(model(FOUR_OPTIONAL_PARAMETERS),
                20260926L, List.of(), planOf(step(Campaign.Builtin.RANDOM)), off);
        RandomTestCaseGenerator bySize = new RandomTestCaseGenerator(model(FOUR_OPTIONAL_PARAMETERS),
                20260926L, List.of(), planOf(step(Campaign.Builtin.RANDOM)), Settings.from(sure));

        assertThat(IntStream.range(0, 50)
                .mapToObj(i -> coins.generate(FOUR_OPTIONAL_PARAMETERS).orElseThrow()))
                .describedAs("each coin comes up yes when its chance is 1")
                .allSatisfy(testCase -> assertThat(FOUR_OPTIONAL_NAMES).allMatch(name -> testCase
                        .parameterValue(name, ParameterLocation.QUERY).isPresent()));
        assertThat(IntStream.range(0, 50)
                .mapToObj(i -> bySize.generate(FOUR_OPTIONAL_PARAMETERS).orElseThrow()))
                .describedAs("switched on, only the count's own chance decides, and it is 0")
                .allSatisfy(testCase -> assertThat(FOUR_OPTIONAL_NAMES).noneMatch(name -> testCase
                        .parameterValue(name, ParameterLocation.QUERY).isPresent()));
    }

    @Test
    @DisplayName("the settings about filling a gap by the kind of thing reach the memory the run keeps")
    void the_settings_about_kinds_of_thing_reach_the_memory() {
        Settings off = Settings.from(Map.of("memory.identifiersByResource", "false",
                "memory.identifiersByResourceFirst", "false"));
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(
                model(FOUR_OPTIONAL_PARAMETERS), 20260926L, List.of(),
                planOf(step(Campaign.Builtin.OBSERVED), step(Campaign.Builtin.RANDOM)), off);

        ObservedValues memory = (ObservedValues) generator.runListeners().get(0);

        assertThat(memory.settings().identifiersByResource()).isFalse();
        assertThat(memory.settings().identifiersByResourceFirst()).isFalse();
    }

    @Test
    @DisplayName("with every optional parameter a candidate, one nothing can fill a value for is "
            + "still left out silently rather than failing the request")
    void full_continue_chance_still_drops_what_cannot_be_filled() {
        Settings all = Settings.from(Map.of("generation.optionalParameterContinueChance", "1"));
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(model(MIXED_FILLABILITY),
                20260923L, List.of(), planOf(step(Campaign.Builtin.RANDOM)), all);

        assertThat(IntStream.range(0, 50)
                .mapToObj(i -> generator.generate(MIXED_FILLABILITY).orElseThrow()))
                .allSatisfy(testCase -> {
                    assertThat(testCase.parameterValue("fillableOne", ParameterLocation.QUERY))
                            .isPresent();
                    assertThat(testCase.parameterValue("fillableTwo", ParameterLocation.QUERY))
                            .isPresent();
                    assertThat(testCase.parameterValue("unfillableOne", ParameterLocation.QUERY))
                            .isEmpty();
                    assertThat(testCase.parameterValue("unfillableTwo", ParameterLocation.QUERY))
                            .isEmpty();
                });
    }

    @Test
    @DisplayName("how many optional parameters are included follows the intended distribution, not "
            + "merely something else that happens to send none of them about as often")
    void the_full_distribution_of_how_many_matches_what_was_intended() {
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(model(FOUR_OPTIONAL_PARAMETERS),
                20260923L, List.of(), planOf(step(Campaign.Builtin.RANDOM)));

        long[] howManyIncluded = new long[FOUR_OPTIONAL_NAMES.size() + 1];
        for (int draw = 0; draw < 8000; draw++) {
            TestCase testCase = generator.generate(FOUR_OPTIONAL_PARAMETERS).orElseThrow();
            int included = (int) FOUR_OPTIONAL_NAMES.stream()
                    .filter(name -> testCase.parameterValue(name, ParameterLocation.QUERY).isPresent())
                    .count();
            howManyIncluded[included]++;
        }

        // Deciding each of the four independently, at whatever single rate happens to send none
        // of them about half the time too, would come out as roughly 2,750 / 3,350 / 1,550 / 350 /
        // 20 here instead - closer on some of these than a size drawn one at a time would suggest,
        // which is exactly why the first two counts, not just the share sending none, are what
        // tells the two apart.
        assertThat(howManyIncluded[0]).describedAs("none of the four, out of 8000 draws: %s",
                        Arrays.toString(howManyIncluded))
                .isBetween(3600L, 4400L);
        assertThat(howManyIncluded[1]).describedAs("exactly one of the four, out of 8000 draws: %s",
                        Arrays.toString(howManyIncluded))
                .isBetween(1600L, 2400L);
    }

    @Test
    @DisplayName("whether an optional body is sent follows its own setting, not the one deciding "
            + "how many optional parameters go in")
    void the_optional_body_chance_is_independent_of_the_parameter_count_chance() {
        Operation search = Operation.of(HttpMethod.POST, "/pets/search")
                .withRequestBody(RequestBodyModel.json(ObjectSchema.of(
                        Map.of("term", StringSchema.of())), false));
        Settings neverBodyAlwaysParameters = Settings.from(Map.of(
                "generation.optionalBodyChance", "0",
                "generation.optionalParameterContinueChance", "1"));
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(model(search), 20260923L,
                List.of(), planOf(step(Campaign.Builtin.RANDOM)), neverBodyAlwaysParameters);

        assertThat(IntStream.range(0, 50).mapToObj(i -> generator.generate(search).orElseThrow()))
                .describedAs("the body's own chance is at 0 and the parameter count's is at 1 - if "
                        + "body() read the wrong one, every request here would carry a body")
                .allSatisfy(testCase -> assertThat(testCase.body()).isEmpty());
    }

    @Test
    @DisplayName("every value in a test case says where it came from")
    void every_value_carries_its_origin() {
        Operation withDeclaredValues = Operation.of(HttpMethod.GET, "/pets", List.of(
                Parameter.of("status", ParameterLocation.QUERY, true, new StringSchema(
                        SchemaMetadata.none().withEnumeration(List.of(JsonValue.of("available"))),
                        Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty())),
                Parameter.of("name", ParameterLocation.QUERY, true, StringSchema.of())));

        // A plan of ordinary requests alone: which strategy the first request falls to depends on
        // every number drawn before it, and what is checked here is the label each value carries,
        // not which strategy's labels they are.
        TestCase testCase = new RandomTestCaseGenerator(model(withDeclaredValues), 20260912L,
                List.of(), planOf(step(Campaign.Builtin.ENUM), step(Campaign.Builtin.RANDOM)))
                .generate(withDeclaredValues).orElseThrow();

        assertThat(testCase.parameterValue("status", ParameterLocation.QUERY).orElseThrow()
                .origin()).isEqualTo(
                        ValueOrigin.declared(ValueOrigin.Declared.Statement.ENUMERATION));
        assertThat(testCase.parameterValue("name", ParameterLocation.QUERY).orElseThrow().origin())
                .isEqualTo(new ValueOrigin.Generated("random"));
        assertThat(testCase.parameterValues()).allSatisfy(value ->
                assertThat(value.origin()).isNotNull());
    }

    @Test
    @DisplayName("the same starting number produces the same run, which is what makes a surprise "
            + "worth investigating")
    void the_same_seed_produces_the_same_test_cases() {
        List<String> first = run(1234L);
        List<String> second = run(1234L);
        List<String> other = run(4321L);

        assertThat(first).isEqualTo(second);
        assertThat(first).isNotEqualTo(other);
    }

    @Test
    @DisplayName("a number is tied to one source of randomness, so changing that source is a "
            + "decision somebody has to take on purpose")
    void the_run_a_seed_produces_is_pinned_to_one_source_of_randomness() {
        Operation pets = Operation.of(HttpMethod.GET, "/pets");
        Operation stores = Operation.of(HttpMethod.GET, "/stores");
        Operation vets = Operation.of(HttpMethod.GET, "/vets");

        String chosen = order(generatorFor(pets, stores, vets));

        // Written out rather than computed, which is the whole point: a computed expectation would
        // agree with whatever the code does. These three operations carry no parameters, so nothing
        // but the choice of operation draws on the run's randomness - which keeps this sentence
        // about the source of randomness alone, and leaves it untouched by every later change to
        // how values are invented.
        assertThat(chosen)
                .describedAs("A number printed by a run means the run it produced, and it means "
                        + "that on somebody else's machine too. Swap the source of randomness, or "
                        + "disturb how the number reaches it, and every seed ever written down - in "
                        + "a bug report, in a paper, in a build log - quietly names a different "
                        + "run. That is a decision to take deliberately and write down, so this "
                        + "test exists to make it impossible to take by accident.")
                .isEqualTo(PINNED_ORDER);
    }

    private static String order(RandomTestCaseGenerator generator) {
        return IntStream.range(0, 20)
                .mapToObj(attempt -> generator.generate().orElseThrow().operation().toString())
                .map(operation -> operation.substring(operation.lastIndexOf('/') + 1))
                .collect(java.util.stream.Collectors.joining(" "));
    }

    @Test
    @DisplayName("an operation that needs a body is given one, in the media type it asks for")
    void an_operation_needing_a_body_is_given_one() {
        RandomTestCaseGenerator generator = generatorFor(LIST_PETS, CREATE_PET);

        assertThat(generator.untestableOperations()).isEmpty();
        TestCase testCase = generator.generate(CREATE_PET).orElseThrow();
        assertThat(testCase.body()).isPresent();
        assertThat(testCase.body().orElseThrow().mediaType()).isEqualTo("application/json");
        assertThat(testCase.body().orElseThrow().value())
                .isInstanceOf(JsonValue.JsonObject.class);
        assertThat(((JsonValue.JsonObject) testCase.body().orElseThrow().value()).members())
                .describedAs("the property the document requires is in every body sent")
                .containsKey("name");
    }

    @Test
    @DisplayName("an operation that only accepts a body is sent one some of the time")
    void an_optional_body_is_sometimes_left_out() {
        Operation search = Operation.of(HttpMethod.POST, "/pets/search")
                .withRequestBody(RequestBodyModel.json(ObjectSchema.of(
                        Map.of("term", StringSchema.of())), false));
        RandomTestCaseGenerator generator = generatorFor(search);

        List<Boolean> sent = IntStream.range(0, 40)
                .mapToObj(draw -> generator.generate(search).orElseThrow().body().isPresent())
                .distinct()
                .toList();

        assertThat(sent)
                .describedAs("an API answers differently with and without a body, and a tool that "
                        + "always sent one would only ever see one of those answers")
                .containsExactlyInAnyOrder(true, false);
    }

    @Test
    @DisplayName("a body offered only as a web form is sent as one")
    void a_form_body_is_sent_as_a_form() {
        Operation addFeature = Operation.of(HttpMethod.POST, "/features")
                .withRequestBody(RequestBodyModel.ofShapes(true, Map.of(
                        "application/x-www-form-urlencoded",
                        ObjectSchema.of(Map.of("name", StringSchema.of()), Set.of("name")))));
        RandomTestCaseGenerator generator = generatorFor(addFeature);

        TestCase testCase = generator.generate(addFeature).orElseThrow();

        assertThat(testCase.body().orElseThrow().mediaType())
                .isEqualTo("application/x-www-form-urlencoded");
    }

    @Test
    @DisplayName("a body offered only in a way that cannot be written is named, not guessed at")
    void a_body_we_cannot_write_is_reported_by_its_media_type() {
        RandomTestCaseGenerator generator = generatorFor(LIST_PETS, UPLOAD_PHOTO);

        assertThat(generator.testableOperations()).containsExactly(LIST_PETS);
        assertThat(generator.untestableOperations())
                .containsOnlyKeys(UPLOAD_PHOTO.id())
                .extractingByKey(UPLOAD_PHOTO.id(), org.assertj.core.api.InstanceOfAssertFactories
                        .STRING).contains("multipart/form-data");
    }

    @Test
    @DisplayName("an operation that merely accepts a body we cannot write is still tested without one")
    void an_optional_body_we_cannot_write_costs_nothing() {
        Operation upload = Operation.of(HttpMethod.POST, "/pets/{petId}/photo", List.of(
                Parameter.of("petId", ParameterLocation.PATH, true, StringSchema.of())))
                .withRequestBody(RequestBodyModel.ofShapes(false,
                        Map.of("multipart/form-data", ObjectSchema.of(Map.of()))));
        RandomTestCaseGenerator generator = generatorFor(upload);

        assertThat(generator.untestableOperations()).isEmpty();
        assertThat(generator.generate(upload).orElseThrow().body())
                .describedAs("the document says a body may be left out, and leaving it out is a "
                        + "request worth sending")
                .isEmpty();
    }

    @Test
    @DisplayName("a GET or a HEAD that insists on a body is named as untestable, rather than sent "
            + "for the whole run and never answered")
    void a_get_or_a_head_insisting_on_a_body_is_reported() {
        Operation search = Operation.of(HttpMethod.GET, "/pets/search")
                .withRequestBody(RequestBodyModel.json(
                        ObjectSchema.of(Map.of("name", StringSchema.of()), Set.of("name")), true));
        Operation probe = Operation.of(HttpMethod.HEAD, "/pets/search")
                .withRequestBody(RequestBodyModel.json(StringSchema.of(), true));
        RandomTestCaseGenerator generator = generatorFor(LIST_PETS, search, probe);

        assertThat(generator.testableOperations()).containsExactly(LIST_PETS);
        assertThat(generator.untestableOperations())
                .containsOnlyKeys(search.id(), probe.id())
                .containsEntry(search.id(),
                        "it requires a request body, and RESTest cannot send one with a GET request")
                .containsEntry(probe.id(),
                        "it requires a request body, and RESTest cannot send one with a HEAD request");
        assertThat(generator.generate(search))
                .describedAs("the client that sends requests refuses to build a GET with a body, "
                        + "so a test case for one would be thrown away before it left the machine")
                .isEmpty();
    }

    @Test
    @DisplayName("an operation RESTest cannot send costs the others nothing: they are tested exactly "
            + "as they would be without it")
    void an_operation_that_cannot_be_sent_draws_nothing() {
        Operation search = Operation.of(HttpMethod.GET, "/pets/search")
                .withRequestBody(RequestBodyModel.json(
                        ObjectSchema.of(Map.of("name", StringSchema.of()), Set.of("name")), true));
        RandomTestCaseGenerator alone = generatorFor(LIST_PETS);
        RandomTestCaseGenerator beside = generatorFor(search, LIST_PETS);

        List<String> fromAlone = IntStream.range(0, 20)
                .mapToObj(draw -> describe(alone.generate().orElseThrow()))
                .toList();
        List<String> fromBeside = IntStream.range(0, 20)
                .mapToObj(draw -> describe(beside.generate().orElseThrow()))
                .toList();

        assertThat(fromBeside)
                .describedAs("whether it can be sent is read off the document, so no value is "
                        + "drawn for it first, and every later decision comes from the numbers it "
                        + "would have come from anyway")
                .isEqualTo(fromAlone);
    }

    @Test
    @DisplayName("a GET or a HEAD that merely accepts a body is tested without it, even when every "
            + "body that may be left out is asked for")
    void a_body_a_get_or_a_head_merely_accepts_is_never_sent() {
        Operation search = Operation.of(HttpMethod.GET, "/pets/search")
                .withRequestBody(RequestBodyModel.json(
                        ObjectSchema.of(Map.of("name", StringSchema.of())), false));
        Operation probe = Operation.of(HttpMethod.HEAD, "/pets/search")
                .withRequestBody(RequestBodyModel.json(StringSchema.of(), false));
        Operation create = Operation.of(HttpMethod.POST, "/pets")
                .withRequestBody(RequestBodyModel.json(StringSchema.of(), false));
        Settings everyBodyThatMayBeLeftOut = Settings.from(Map.of(
                "generation.optionalBodyChance", "1"));
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(
                model(search, probe, create), 20260923L, List.of(),
                planOf(step(Campaign.Builtin.RANDOM)), everyBodyThatMayBeLeftOut);

        assertThat(generator.testableOperations())
                .describedAs("a request without that body is one the document allows")
                .containsExactly(search, probe, create);
        for (int draw = 0; draw < 50; draw++) {
            assertThat(generator.generate(search).orElseThrow().body())
                    .describedAs("the client that sends requests refuses to build a GET with a "
                            + "body, so a request carrying one would never leave the machine")
                    .isEmpty();
            assertThat(generator.generate(probe).orElseThrow().body()).isEmpty();
            assertThat(generator.generate(create).orElseThrow().body())
                    .describedAs("every other method still gets the body it merely accepts, "
                            + "when the setting asks for it")
                    .isPresent();
        }
    }

    @Test
    @DisplayName("a body that could never be sent takes no draw: a GET offering one gets exactly the "
            + "requests it would get without it")
    void a_body_that_cannot_be_sent_draws_nothing() {
        List<Parameter> parameters = List.of(
                Parameter.of("status", ParameterLocation.QUERY, true, StringSchema.of()),
                Parameter.of("limit", ParameterLocation.QUERY, false, StringSchema.of()));
        Operation plain = Operation.of(HttpMethod.GET, "/pets/search", parameters);
        Operation offering = Operation.of(HttpMethod.GET, "/pets/search", parameters)
                .withRequestBody(RequestBodyModel.json(
                        ObjectSchema.of(Map.of("name", StringSchema.of())), false));
        RandomTestCaseGenerator withoutIt = generatorFor(plain);
        RandomTestCaseGenerator withIt = generatorFor(offering);

        List<String> fromWithoutIt = IntStream.range(0, 20)
                .mapToObj(draw -> describe(withoutIt.generate().orElseThrow()))
                .toList();
        List<String> fromWithIt = IntStream.range(0, 20)
                .mapToObj(draw -> describe(withIt.generate().orElseThrow()))
                .toList();

        assertThat(fromWithIt)
                .describedAs("whether the body goes is already known, so no number is drawn to "
                        + "decide it, and every later decision comes from the numbers it would "
                        + "have come from anyway")
                .isEqualTo(fromWithoutIt);
    }

    @Test
    @DisplayName("a property the API only ever returns is never sent in a body")
    void a_read_only_property_is_never_sent() {
        Operation createPet = Operation.of(HttpMethod.POST, "/pets")
                .withRequestBody(RequestBodyModel.json(ObjectSchema.of(Map.of(
                        "id", new StringSchema(
                                SchemaMetadata.none().withAccess(SchemaMetadata.Access.READ_ONLY),
                                Optional.empty(), Optional.empty(), Optional.empty(),
                                Optional.empty()),
                        "name", StringSchema.of()), Set.of("id", "name")), true));
        // Only the requests meant to be accepted. The rest of a run pushes at the API with values
        // chosen to be refused, and a body that is not an object at all is one of them.
        RandomTestCaseGenerator generator =
                new RandomTestCaseGenerator(model(createPet), 20260912L, List.of());

        for (int draw = 0; draw < 20; draw++) {
            JsonValue body = generator.generate(createPet).orElseThrow().body().orElseThrow()
                    .value();
            assertThat(((JsonValue.JsonObject) body).members())
                    .describedAs("an identifier the API hands out is not ours to send, even where "
                            + "the shape calls it required")
                    .containsKey("name")
                    .doesNotContainKey("id");
        }
    }

    @Test
    @DisplayName("a sample body the document writes down is sent as the author wrote it")
    void a_sample_body_is_sent() {
        JsonValue sample = JsonValue.object(Map.of("name", JsonValue.of("Bobby")));
        Operation createPet = Operation.of(HttpMethod.POST, "/pets")
                .withRequestBody(new RequestBodyModel(true, Map.of("application/json",
                        new BodyContent(ObjectSchema.of(Map.of("name", StringSchema.of())),
                                List.of(sample))), Optional.empty()));
        RandomTestCaseGenerator generator = generatorFor(createPet);

        List<JsonValue> bodies = IntStream.range(0, 20)
                .mapToObj(draw -> generator.generate(createPet).orElseThrow().body().orElseThrow()
                        .value())
                .distinct()
                .toList();

        assertThat(bodies).contains(sample);
    }

    @Test
    @DisplayName("an operation whose sample identifier is nothing at all still sends requests")
    void a_sample_that_is_nothing_does_not_cost_an_operation_its_whole_budget() {
        Operation getOwner = Operation.of(HttpMethod.GET, "/owners/{ownerId}", List.of(
                Parameter.of("ownerId", ParameterLocation.PATH, true, StringSchema.of())
                        .withExamples(List.of(JsonValue.NULL))));
        RandomTestCaseGenerator generator = generatorFor(getOwner);

        assertThat(generator.untestableOperations()).isEmpty();
        for (int draw = 0; draw < 20; draw++) {
            TestCase testCase = generator.generate(getOwner).orElseThrow();
            // Assembling is what would throw: an empty piece of a path closes the gap instead of
            // filling it, and every request for the operation would be thrown away unattributed.
            assertThat(RequestBuilder.build(getOwner, testCase, "http://localhost:8080").url())
                    .startsWith("http://localhost:8080/owners/")
                    .isNotEqualTo("http://localhost:8080/owners/");
        }
    }

    @Test
    @DisplayName("an operation whose parameters cannot be written into a request is reported")
    void an_operation_that_cannot_be_assembled_is_reported() {
        Operation deepObject = Operation.of(HttpMethod.GET, "/search", List.of(
                new Parameter("filter", ParameterLocation.QUERY, false, ObjectSchema.of(Map.of()),
                        ParameterStyle.DEEP_OBJECT, true, Optional.empty(), Optional.empty(),
                        List.of())));

        assertThat(generatorFor(deepObject).untestableOperations())
                .containsOnlyKeys(deepObject.id());
    }

    @Test
    @DisplayName("an operation requiring a value nobody could invent is reported, not attempted")
    void an_operation_needing_an_unreadable_value_is_reported() {
        Operation unreadable = Operation.of(HttpMethod.GET, "/pets", List.of(
                Parameter.of("filter", ParameterLocation.QUERY, true,
                        UnsupportedSchema.of("oneOf is not folded in yet"))));

        assertThat(generatorFor(unreadable).untestableOperations())
                .extractingByKey(unreadable.id(), org.assertj.core.api.InstanceOfAssertFactories
                        .STRING).contains("could not be read");
    }

    @Test
    @DisplayName("an optional parameter nobody can invent a value for is simply left out")
    void an_optional_parameter_nobody_can_fill_is_omitted() {
        Operation operation = Operation.of(HttpMethod.GET, "/pets", List.of(
                Parameter.of("filter", ParameterLocation.QUERY, false,
                        UnsupportedSchema.of("oneOf is not folded in yet")),
                Parameter.of("status", ParameterLocation.QUERY, true, StringSchema.of())));
        RandomTestCaseGenerator generator = generatorFor(operation);

        assertThat(generator.testableOperations()).containsExactly(operation);
        TestCase testCase = generator.generate(operation).orElseThrow();
        assertThat(testCase.parameterValue("filter", ParameterLocation.QUERY)).isEmpty();
        assertThat(testCase.parameterValue("status", ParameterLocation.QUERY)).isPresent();
    }

    @Test
    @DisplayName("an operation is picked at random from the ones that can be attempted")
    void an_operation_is_chosen_among_the_testable_ones() {
        Operation pets = Operation.of(HttpMethod.GET, "/pets");
        Operation stores = Operation.of(HttpMethod.GET, "/stores");
        RandomTestCaseGenerator generator = generatorFor(pets, stores);

        List<OperationId> chosen = IntStream.range(0, 30)
                .mapToObj(i -> generator.generate().orElseThrow().operation())
                .distinct()
                .toList();

        assertThat(chosen).containsExactlyInAnyOrder(pets.id(), stores.id());
    }

    @Test
    @DisplayName("an API with nothing that can be attempted says so instead of failing")
    void an_api_with_nothing_testable_generates_nothing() {
        assertThat(generatorFor(UPLOAD_PHOTO).generate()).isEmpty();
    }

    @Test
    @DisplayName("two generators in one program do not disturb each other")
    void two_generators_are_independent() {
        RandomTestCaseGenerator one = new RandomTestCaseGenerator(model(LIST_PETS), 99L);
        RandomTestCaseGenerator two = new RandomTestCaseGenerator(model(LIST_PETS), 99L);

        one.generate(LIST_PETS);
        one.generate(LIST_PETS);
        String fromOne = statusIn(one.generate(LIST_PETS).orElseThrow());

        two.generate(LIST_PETS);
        two.generate(LIST_PETS);
        String fromTwo = statusIn(two.generate(LIST_PETS).orElseThrow());

        assertThat(fromOne).isEqualTo(fromTwo);
        assertThat(one.seed()).isEqualTo(99L);
    }

    @Test
    @DisplayName("an operation already reported as untestable is not quietly attempted anyway")
    void an_untestable_operation_is_not_attempted() {
        RandomTestCaseGenerator generator = generatorFor(UPLOAD_PHOTO);

        assertThat(generator.generate(UPLOAD_PHOTO))
                .describedAs("a request whose body could not be written is not a test, and asking "
                        + "for one anyway does not produce a half-built one")
                .isEmpty();
    }

    @Test
    @DisplayName("an operation whose required parameter nothing can fill is reported, not attempted "
            + "on every draw and silently failing")
    void an_operation_nobody_can_fill_is_reported() {
        Operation huge = Operation.of(HttpMethod.GET, "/pets", List.of(
                Parameter.of("token", ParameterLocation.QUERY, true, new io.restest.core.schema
                        .StringSchema(SchemaMetadata.none(), Optional.of(50_000), Optional.empty(),
                        Optional.empty(), Optional.empty()))));
        RandomTestCaseGenerator generator = generatorFor(huge);

        assertThat(generator.testableOperations()).isEmpty();
        assertThat(generator.untestableOperations())
                .extractingByKey(huge.id(), org.assertj.core.api.InstanceOfAssertFactories.STRING)
                .contains("no value could be found");
    }

    private List<String> run(long seed) {
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(model(LIST_PETS), seed);
        return IntStream.range(0, 10)
                .mapToObj(i -> generator.generate().orElseThrow())
                .map(RandomTestCaseGeneratorTest::describe)
                .toList();
    }

    private static String describe(TestCase testCase) {
        return testCase.operation() + " " + testCase.parameterValues().stream()
                .map(value -> value.name() + "=" + value.value())
                .toList();
    }

    private static String statusIn(TestCase testCase) {
        return testCase.parameterValue("status", ParameterLocation.QUERY)
                .map(ParameterValue::value).map(Object::toString).orElse("");
    }

    @Test
    @DisplayName("the operations that cannot be tested are listed in the order the document declares them")
    void untestable_operations_keep_document_order() {
        Operation[] refused = new Operation[6];
        for (int i = 0; i < refused.length; i++) {
            refused[i] = Operation.of(HttpMethod.GET, "/path" + i, List.of(
                    Parameter.of("filter", ParameterLocation.QUERY, true,
                            UnsupportedSchema.of("oneOf is not folded in yet"))));
        }

        // The command line quotes the first of these as its example of what is wrong with the
        // document, so the order is not cosmetic: a map whose order is decided per process would
        // make the same command explain itself differently from one run to the next.
        assertThat(generatorFor(refused).untestableOperations().keySet())
                .containsExactly(refused[0].id(), refused[1].id(), refused[2].id(),
                        refused[3].id(), refused[4].id(), refused[5].id());
    }

    @Test
    @DisplayName("an operation whose only possible value could never be sent is said to be "
            + "untestable, rather than counted and never tested")
    void a_value_that_could_never_be_sent_is_not_offered() {
        // An object with nothing declared in it has nothing to put inside, so the only value
        // anybody could invent for it is the empty object - and an empty piece of a path closes
        // the gap instead of filling it, turning a request for one pet into a request for every
        // pet. The same is true of a string allowed no characters and a list allowed no items.
        //
        // This used to be a known gap, written down here as one: a value was found, the operation
        // was offered as testable, and every request it ever produced was thrown away when it was
        // assembled - for the whole of the run. Saying "no value could be found" is the honest
        // answer, and it puts the operation in the list the run reports rather than in the list it
        // claims to be testing.
        for (io.restest.core.schema.CanonicalSchema nothingSendable : List.of(
                ObjectSchema.of(Map.of()),
                new StringSchema(SchemaMetadata.none(), Optional.empty(), Optional.of(0),
                        Optional.empty(), Optional.empty()),
                new io.restest.core.schema.ArraySchema(SchemaMetadata.none(), StringSchema.of(),
                        Optional.empty(), Optional.of(0), false))) {
            Operation operation = Operation.of(HttpMethod.GET, "/pets/{petId}", List.of(
                    Parameter.of("petId", ParameterLocation.PATH, true, nothingSendable)));

            assertThat(generatorFor(operation).untestableOperations())
                    .describedAs("%s in a path", nothingSendable.getClass().getSimpleName())
                    .containsOnlyKeys(operation.id());
        }
    }

    private static Campaign planOf(Campaign.Entry... sources) {
        return new Campaign(
                List.of(new Campaign.PlannedStrategy("nominal", 100, List.of(sources))),
                WhichOperations.everything());
    }

    private static Campaign.Entry step(Campaign.Builtin source) {
        return new Campaign.Entry.Single(new Campaign.Source.Builtin(source));
    }

    private static String sent(RandomTestCaseGenerator generator, Operation operation) {
        return sent(generator, operation, "name");
    }

    private static String sent(RandomTestCaseGenerator generator, Operation operation,
            String parameter) {
        return ((io.restest.core.json.JsonValue.JsonString) generator.generate(operation)
                .orElseThrow().parameterValue(parameter, ParameterLocation.QUERY).orElseThrow()
                .value()).value();
    }

    @Test
    @DisplayName("a body whose description allows no value at all is named, one reason each")
    void a_body_nothing_could_satisfy_is_reported() {
        Operation allowsNothing = Operation.of(HttpMethod.POST, "/a")
                .withRequestBody(RequestBodyModel.json(NothingSchema.of(), true));
        Operation unreadable = Operation.of(HttpMethod.POST, "/b")
                .withRequestBody(RequestBodyModel.json(
                        UnsupportedSchema.of("oneOf is not folded in yet"), true));
        Operation nothingCanFill = Operation.of(HttpMethod.POST, "/c")
                .withRequestBody(RequestBodyModel.json(ObjectSchema.of(Map.of("token",
                        new StringSchema(SchemaMetadata.none(), Optional.of(50_000),
                                Optional.empty(), Optional.empty(), Optional.empty())),
                        Set.of("token")), true));
        Operation notAnObject = Operation.of(HttpMethod.POST, "/d")
                .withRequestBody(RequestBodyModel.ofShapes(true,
                        Map.of("application/x-www-form-urlencoded", StringSchema.of())));

        Map<OperationId, String> refused = new RandomTestCaseGenerator(
                model(allowsNothing, unreadable, nothingCanFill, notAnObject), 20260918L)
                .untestableOperations();

        assertThat(refused.get(allowsNothing.id())).contains("allows no value at all");
        assertThat(refused.get(unreadable.id())).contains("could not be read");
        assertThat(refused.get(nothingCanFill.id())).contains("no value could be found");
        assertThat(refused.get(notAnObject.id()))
                .describedAs("a web form is named after the fields of an object, and a word has "
                        + "none")
                .contains("no fields to name");
    }

    @Test
    @DisplayName("a web form described as a choice between objects is tested, not refused on sight")
    void a_form_body_that_could_be_an_object_is_not_refused() {
        Operation createOwner = Operation.of(HttpMethod.POST, "/owners")
                .withRequestBody(RequestBodyModel.ofShapes(true,
                        Map.of("application/x-www-form-urlencoded", ChoiceSchema.of(List.of(
                                ObjectSchema.of(Map.of("firstName", StringSchema.of())),
                                ObjectSchema.of(Map.of("company", StringSchema.of())))))));
        RandomTestCaseGenerator generator =
                new RandomTestCaseGenerator(model(createOwner), 20260918L, List.of());

        assertThat(generator.untestableOperations())
                .describedAs("a shape saying the body is one object or another produces objects, "
                        + "and refusing it for not being an object itself would skip an operation "
                        + "this can test")
                .isEmpty();
        assertThat(generator.generate(createOwner).orElseThrow().body().orElseThrow().value())
                .isInstanceOf(JsonValue.JsonObject.class);
    }

    @Test
    @DisplayName("a document whose shapes point at each other does not end the run")
    void two_shapes_pointing_at_each_other_do_not_end_the_run() {
        // A document nobody would call wrong: two names for one shape, each written as a pointer
        // to the other. It parses without a single reported issue, and following it without
        // counting the hops runs out of room on the thread building the request.
        Operation addThing = Operation.of(HttpMethod.POST, "/things")
                .withId(OperationId.of("addThing"))
                .withRequestBody(RequestBodyModel.json(SchemaReference.to("A"), true))
                .withResponses(List.of(
                        io.restest.core.model.ResponseModel.json("200", SchemaReference.to("A"))));
        ApiModel roundAndRound = ApiModel.of("Test API", "1.0", List.of(addThing))
                .withSchemas(Map.of("A", SchemaReference.to("B"), "B", SchemaReference.to("A")));
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(roundAndRound, 20260922L,
                List.of(), planOf(step(Campaign.Builtin.OBSERVED), step(Campaign.Builtin.RANDOM)));
        generator.runListeners().get(0).on(
                new io.restest.core.event.RunEvent.InteractionCompleted(java.time.Instant.EPOCH,
                        io.restest.core.execution.Interaction.answered(
                                TestCase.of(OperationId.of("addThing"), List.of()),
                                io.restest.core.execution.HttpRequestRecord.of(HttpMethod.POST,
                                        "https://api.example/things"),
                                new io.restest.core.execution.HttpResponseRecord(
                                        io.restest.core.execution.StatusLine.of(200),
                                        List.of(io.restest.core.execution.Header.of("Content-Type",
                                                "application/json")),
                                        Optional.of(io.restest.core.execution.Payload.text(
                                                "{\"name\": \"a thing\"}", "application/json"))),
                                java.time.Instant.EPOCH, java.time.Duration.ofMillis(3))));

        assertThatCode(() -> {
            for (int attempt = 0; attempt < 50; attempt++) {
                generator.generate(addThing);
            }
        })
                .describedAs("a document RESTest cannot make sense of costs the operation it is "
                        + "in, never the run: this one is not even malformed")
                .doesNotThrowAnyException();
    }

    private static RandomTestCaseGenerator generatorFor(Operation... operations) {
        return new RandomTestCaseGenerator(model(operations), 20260912L);
    }

    private static ApiModel model(Operation... operations) {
        return ApiModel.of("Test API", "1.0", List.of(operations));
    }
}
