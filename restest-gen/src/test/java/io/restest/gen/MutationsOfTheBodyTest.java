package io.restest.gen;

import static io.restest.gen.MutationFixtures.ADDED;
import static io.restest.gen.MutationFixtures.ADD_PET;
import static io.restest.gen.MutationFixtures.ADD_READING;
import static io.restest.gen.MutationFixtures.API;
import static io.restest.gen.MutationFixtures.AWKWARD;
import static io.restest.gen.MutationFixtures.DRAWS;
import static io.restest.gen.MutationFixtures.EVERY_CHANGE;
import static io.restest.gen.MutationFixtures.PET;
import static io.restest.gen.MutationFixtures.READ;
import static io.restest.gen.MutationFixtures.REX;
import static io.restest.gen.MutationFixtures.accepted;
import static io.restest.gen.MutationFixtures.bodied;
import static io.restest.gen.MutationFixtures.changes;
import static io.restest.gen.MutationFixtures.changesIn;
import static io.restest.gen.MutationFixtures.members;
import static io.restest.gen.MutationFixtures.onlyTheSwitch;
import static io.restest.gen.MutationFixtures.properties;
import static io.restest.gen.MutationFixtures.value;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import io.restest.core.execution.BodyValue;
import io.restest.core.execution.Intent;
import io.restest.core.execution.InteractionId;
import io.restest.core.execution.Mutation;
import io.restest.core.execution.TestCase;
import io.restest.core.execution.ValueOrigin;
import io.restest.core.json.JsonException;
import io.restest.core.json.JsonText;
import io.restest.core.json.JsonValue;
import io.restest.core.model.ApiModel;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.Parameter;
import io.restest.core.model.ParameterLocation;
import io.restest.core.model.RequestBodyModel;
import io.restest.core.schema.ArraySchema;
import io.restest.core.schema.ChoiceSchema;
import io.restest.core.schema.NumberKind;
import io.restest.core.schema.NumberSchema;
import io.restest.core.schema.ObjectSchema;
import io.restest.core.schema.SchemaMetadata;
import io.restest.core.schema.SchemaReference;
import io.restest.core.schema.StringSchema;
import io.restest.core.settings.GenerationSettings;
import io.restest.core.settings.Settings;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class MutationsOfTheBodyTest {

    @Nested
    class TheWholeBody {

        @Test
        void wrong_root_sends_a_body_of_a_kind_its_shape_never_accepts() {
            List<TestCase> changed = changes("wrongRoot", ADD_PET, ADDED);

            assertThat(changed).isNotEmpty().allSatisfy(each -> {
                assertBodyAsAWhole(each, Intent.REFUSAL_EXPECTED);
                JsonValue sent = each.body().orElseThrow().value();
                assertThat(sent).isNotInstanceOf(JsonValue.JsonObject.class);
                assertThat(Shapes.couldSatisfy(API, sent, PET, 8)).isFalse();
                assertThat(each.body().orElseThrow().sentAs()).isEmpty();
                assertThat(each.mutation().orElseThrow().description()).endsWith("the body, "
                        + "declared as an object");
            });
            assertThat(changed).extracting(each -> each.body().orElseThrow().value())
                    .describedAs("one thing where several are expected, and the other way round")
                    .contains(JsonValue.array(List.of(REX)), JsonValue.of("abc"), JsonValue.TRUE);
            ArraySchema pets = new ArraySchema(SchemaMetadata.none(), PET, Optional.empty(),
                    Optional.empty(), false);
            Operation addPets = Operation.of(HttpMethod.POST, "/pets/many")
                    .withRequestBody(RequestBodyModel.json(pets, true))
                    .withId(OperationId.of("addPets"));
            assertThat(changesIn(addPets, bodied(addPets, JsonValue.array(List.of(REX))),
                    "wrongRoot"))
                    .extracting(each -> each.body().orElseThrow().value())
                    .contains(REX)
                    .doesNotContain(JsonValue.array(List.of(REX)));
        }

        @Test
        void empty_body_sends_no_bytes_only_where_a_body_is_required() {
            List<TestCase> changed = changes("emptyBody", ADD_PET, ADDED);

            assertThat(changed).isNotEmpty().allSatisfy(each -> {
                assertBodyAsAWhole(each, Intent.REFUSAL_EXPECTED);
                BodyValue body = each.body().orElseThrow();
                assertThat(body.sentAs()).contains("");
                assertThat(body.mediaType()).isEqualTo("application/json");
                assertThat(body.value()).describedAs("what the empty body was made from")
                        .isEqualTo(REX);
            });
            assertThat(changes("emptyBody", ADD_READING, READ)).isEmpty();
        }

        @Test
        void not_json_sends_the_accepted_body_broken_in_each_way_text_stops_being_json() {
            List<TestCase> changed = changes("notJson", ADD_PET, ADDED);
            String accepted = JsonText.write(REX);
            String rawBreak = accepted.substring(0, 1) + "\"\n" + accepted.substring(2);
            String noColon = accepted.replaceFirst("\"name\":", "\"name\" ");
            String extraComma = accepted.substring(0, accepted.length() - 1) + ",}";

            assertThat(changed).isNotEmpty().allSatisfy(each -> {
                assertBodyAsAWhole(each, Intent.REFUSAL_EXPECTED);
                String sent = each.body().orElseThrow().sentAs().orElseThrow();
                assertThatExceptionOfType(JsonException.class)
                        .isThrownBy(() -> JsonText.checkOneValue(sent));
                assertThat(sent).describedAs(sent).isIn("this is not JSON",
                        accepted.substring(0, accepted.length() / 2), accepted + "bla", rawBreak,
                        noColon, extraComma);
            });
            assertThat(changed).extracting(each -> each.body().orElseThrow().sentAs()
                            .orElseThrow())
                    .contains("this is not JSON", accepted.substring(0, accepted.length() / 2),
                            accepted + "bla", rawBreak, noColon, extraComma);
            assertThat(changed).extracting(each -> each.mutation().orElseThrow().description())
                    .contains("sent the body cut off after " + accepted.length() / 2
                            + " characters of its " + accepted.length() + ", which is not JSON",
                            "sent the body followed by the word 'bla', which is not JSON",
                            "sent the body with a line break written raw inside its first piece "
                                    + "of text, which is not JSON",
                            "sent the body with the colon after its first property's name left "
                                    + "out, which is not JSON",
                            "sent the body with a comma after its last item, which is not JSON");
            Operation addEmpty = Operation.of(HttpMethod.POST, "/empty")
                    .withRequestBody(RequestBodyModel.json(ObjectSchema.of(Map.of(), Set.of()),
                            true))
                    .withId(OperationId.of("addEmpty"));
            assertThat(changesIn(addEmpty, bodied(addEmpty, JsonValue.object(Map.of())),
                    "notJson"))
                    .extracting(each -> each.body().orElseThrow().sentAs().orElseThrow())
                    .describedAs("two characters are enough to cut in half")
                    .contains("{");
            Operation addCount = Operation.of(HttpMethod.POST, "/count")
                    .withRequestBody(RequestBodyModel.json(NumberSchema.of(NumberKind.INTEGER),
                            true))
                    .withId(OperationId.of("addCount"));
            assertThat(changesIn(addCount, bodied(addCount, JsonValue.of(12)), "notJson"))
                    .extracting(each -> each.body().orElseThrow().sentAs().orElseThrow())
                    .describedAs("half of 12 is 1, which is JSON, so it is not sent as though "
                            + "it were not; and a number has no text, no colon and no last item")
                    .containsOnly("this is not JSON", "12bla");
        }

        @Test
        void wrong_content_type_sends_the_accepted_body_unchanged_under_a_media_type_not_taken() {
            List<TestCase> changed = changes("wrongContentType", ADD_PET, ADDED);

            assertThat(changed).isNotEmpty().allSatisfy(each -> {
                assertBodyAsAWhole(each, Intent.REFUSAL_EXPECTED);
                assertThat(each.body().orElseThrow().sentAs()).contains(JsonText.write(REX));
            });
            assertThat(changed).extracting(each -> each.body().orElseThrow().mediaType())
                    .containsOnly("text/plain", "application/xml",
                            "application/x-www-form-urlencoded");

            Operation ranges = Operation.of(HttpMethod.POST, "/pets/ranges")
                    .withRequestBody(RequestBodyModel.ofShapes(true, Map.of(
                            "application/json", PET, "text/*", PET,
                            "application/x-www-form-urlencoded; charset=utf-8", PET)))
                    .withId(OperationId.of("addPetInRanges"));
            assertThat(changesIn(ranges, bodied(ranges, REX), "wrongContentType"))
                    .extracting(each -> each.body().orElseThrow().mediaType())
                    .describedAs("never one the operation offers, nor one a range it offers "
                            + "covers")
                    .containsOnly("application/xml");
            Operation anything = Operation.of(HttpMethod.POST, "/pets/anything")
                    .withRequestBody(RequestBodyModel.ofShapes(true, Map.of(
                            "application/json", PET, "*/*", PET)))
                    .withId(OperationId.of("addPetAsAnything"));
            assertThat(changesIn(anything, bodied(anything, REX), "wrongContentType")).isEmpty();
            Operation ownHeader = Operation.of(HttpMethod.POST, "/pets/own",
                            List.of(Parameter.of("content-type", ParameterLocation.HEADER, false,
                                    StringSchema.of())))
                    .withRequestBody(RequestBodyModel.json(PET, true))
                    .withId(OperationId.of("addPetWithItsOwnHeader"));
            assertThat(changesIn(ownHeader, bodied(ownHeader, REX), "wrongContentType"))
                    .describedAs("a Content-Type the document declares itself would be sent in "
                            + "place of the one changed")
                    .isEmpty();
            Operation otherHeader = Operation.of(HttpMethod.POST, "/pets/traced",
                            List.of(Parameter.of("X-Trace", ParameterLocation.HEADER, false,
                                    StringSchema.of())))
                    .withRequestBody(RequestBodyModel.json(PET, true))
                    .withId(OperationId.of("addTracedPet"));
            assertThat(changesIn(otherHeader, bodied(otherHeader, REX), "wrongContentType"))
                    .describedAs("any other header leaves the media type to the tool")
                    .isNotEmpty();
        }

        @Test
        void no_change_to_one_value_is_made_to_the_body_as_a_whole() {
            StringSchema shortWord = new StringSchema(SchemaMetadata.none(), Optional.of(1),
                    Optional.of(3), Optional.empty(), Optional.empty());
            Operation addWord = Operation.of(HttpMethod.POST, "/word")
                    .withRequestBody(RequestBodyModel.json(shortWord, true))
                    .withId(OperationId.of("addWord"));
            for (Mutations.Operator operator : Mutations.Operator.values()) {
                List<TestCase> changed = new ArrayList<>(changesIn(addWord,
                        bodied(addWord, JsonValue.of("ab")), operator.written()));
                changed.addAll(changesIn(ADD_PET, ADDED, operator.written()));
                boolean asAWhole = changed.stream().anyMatch(each -> each.mutation()
                        .orElseThrow().path().equals("body"));
                assertThat(asAWhole).describedAs(operator.written())
                        .isEqualTo(List.of("wrongRoot", "emptyBody", "notJson",
                                "wrongContentType").contains(operator.written()));
            }
        }

        @Test
        void wrong_root_under_a_choice_sends_a_kind_none_of_its_shapes_accepts() {
            ArraySchema pets = new ArraySchema(SchemaMetadata.none(), PET, Optional.empty(),
                    Optional.empty(), false);
            Operation addOneOrMany = Operation.of(HttpMethod.POST, "/pets/one-or-many")
                    .withRequestBody(RequestBodyModel.json(ChoiceSchema.of(List.of(PET, pets)),
                            true))
                    .withId(OperationId.of("addOneOrMany"));

            List<TestCase> changed = changesIn(addOneOrMany, bodied(addOneOrMany, REX),
                    "wrongRoot");

            assertThat(changed).isNotEmpty()
                    .extracting(each -> each.body().orElseThrow().value())
                    .doesNotContain(JsonValue.array(List.of(REX)));
            assertThat(changed).allSatisfy(each -> assertThat(each.mutation().orElseThrow()
                    .description()).endsWith("declared as one of several shapes"));
        }

        @Test
        void a_body_whose_shape_points_nowhere_or_in_a_circle_still_gets_the_changes_needing_no_shape() {
            Operation addLost = Operation.of(HttpMethod.POST, "/lost")
                    .withRequestBody(RequestBodyModel.json(SchemaReference.to("Missing"), true))
                    .withId(OperationId.of("addLost"));
            Operation addRound = Operation.of(HttpMethod.POST, "/round")
                    .withRequestBody(RequestBodyModel.json(SchemaReference.to("A"), true))
                    .withId(OperationId.of("addRound"));
            ApiModel odd = ApiModel.of("Odd", "1.0", List.of(addLost, addRound))
                    .withSchemas(Map.of("A", SchemaReference.to("B"),
                            "B", SchemaReference.to("A")));

            for (Operation operation : List.of(addLost, addRound)) {
                AcceptedRequests.Accepted accepted = bodied(operation, REX);
                List<String> made = new ArrayList<>();
                for (long seed = 0; seed < 60; seed++) {
                    new Mutations(odd, EVERY_CHANGE, GenerationSettings.defaults(),
                            new SplittableRandom(seed),
                                    AWKWARD).changeOneThingIn(operation, accepted)
                            .ifPresent(each -> made.add(each.mutation().orElseThrow().operator()));
                }
                assertThat(made).describedAs(operation.path())
                        .containsOnly("emptyBody", "notJson", "wrongContentType")
                        .contains("emptyBody", "notJson", "wrongContentType");
            }
        }

        @Test
        void text_is_cut_between_characters_never_through_one() {
            Operation addWord = Operation.of(HttpMethod.POST, "/word")
                    .withRequestBody(RequestBodyModel.json(StringSchema.of(), true))
                    .withId(OperationId.of("addWord"));
            String faces = "\uD83D\uDE00\uD83D\uDE01\uD83D\uDE02\uD83D\uDE03";

            List<String> cut = changesIn(addWord, bodied(addWord, JsonValue.of(faces)), "notJson")
                    .stream().filter(each -> each.mutation().orElseThrow().description()
                            .startsWith("sent the body cut off"))
                    .map(each -> each.body().orElseThrow().sentAs().orElseThrow())
                    .toList();

            assertThat(cut).isNotEmpty().allSatisfy(text -> {
                assertThat(Character.isHighSurrogate(text.charAt(text.length() - 1)))
                        .describedAs("half a character is not text").isFalse();
                assertThat(text.codePointCount(0, text.length())).isEqualTo(3);
            });
        }

        private void assertBodyAsAWhole(TestCase changed, Intent intent) {
            Mutation mutation = changed.mutation().orElseThrow();
            assertThat(changed.intent()).isEqualTo(intent);
            assertThat(mutation.location()).isEqualTo(ParameterLocation.BODY);
            assertThat(mutation.path()).isEqualTo("body");
            assertThat(mutation.of()).isNotNull();
        }
    }

    @Nested
    class OddDocuments {

        private final ObjectSchema cyclic = ObjectSchema.of(properties(
                "loop", SchemaReference.to("A"),
                "label", StringSchema.of()), Set.of("loop"));

        private final ApiModel round = ApiModel.of("Round", "1.0", List.of(Operation.of(
                HttpMethod.POST, "/things").withRequestBody(RequestBodyModel.json(cyclic, true))
                .withId(OperationId.of("addThing"))))
                .withSchemas(Map.of("A", SchemaReference.to("B"), "B", SchemaReference.to("A")));

        @Test
        void a_property_whose_shape_points_in_a_circle_is_only_left_out_and_nothing_hangs() {
            Operation addThing = round.operations().get(0);
            AcceptedRequests.Accepted accepted = new AcceptedRequests.Accepted(
                    TestCase.of(addThing.id(), List.of(), new BodyValue("application/json",
                            JsonValue.object(members("loop", JsonValue.of("x"), "label",
                                    JsonValue.of("l"))), new ValueOrigin.Generated("random"))),
                    InteractionId.generate());
            List<TestCase> changed = new ArrayList<>();
            for (long seed = 0; seed < DRAWS; seed++) {
                new Mutations(round, EVERY_CHANGE, GenerationSettings.defaults(),
                        new SplittableRandom(seed), AWKWARD)
                        .changeOneThingIn(addThing, accepted)
                        .ifPresent(changed::add);
            }

            assertThat(changed).filteredOn(each -> each.mutation().orElseThrow().path()
                            .equals("body.loop"))
                    .isNotEmpty()
                    .allSatisfy(each -> assertThat(each.mutation().orElseThrow().operator())
                            .isEqualTo("dropRequired"));
        }

        @Test
        void a_pattern_the_platform_cannot_read_breaks_nothing_and_forbids_nothing() {
            Operation search = Operation.of(HttpMethod.GET, "/search", List.of(Parameter.of("q",
                    ParameterLocation.QUERY, true, new StringSchema(SchemaMetadata.none(),
                            Optional.empty(), Optional.empty(), Optional.of("(unclosed"),
                            Optional.empty())))).withId(OperationId.of("search"));
            AcceptedRequests.Accepted accepted = accepted(search,
                    value("q", ParameterLocation.QUERY, JsonValue.of("rex")));

            assertThat(changesIn(search, accepted, "breakAPattern")).isEmpty();
            assertThat(changesIn(search, accepted, "sendEmpty"))
                    .describedAs("a rule nobody can read is not a rule against the empty word")
                    .isEmpty();
        }

        @Test
        void an_exclusive_bound_is_sent_as_the_bound_itself() {
            Operation page = Operation.of(HttpMethod.GET, "/page", List.of(Parameter.of("n",
                    ParameterLocation.QUERY, true, new NumberSchema(SchemaMetadata.none(),
                            NumberKind.NUMBER, Optional.empty(), Optional.of(BigDecimal.ZERO),
                            Optional.empty(), Optional.of(BigDecimal.TEN), Optional.empty(),
                            Optional.empty())))).withId(OperationId.of("page"));

            assertThat(changesIn(page, accepted(page, value("n", ParameterLocation.QUERY,
                    JsonValue.of(5))), "outsideABound"))
                    .extracting(each -> each.parameterValue("n", ParameterLocation.QUERY)
                            .orElseThrow().value())
                    .containsOnly(JsonValue.of(BigDecimal.ZERO), JsonValue.of(BigDecimal.TEN))
                    .contains(JsonValue.of(BigDecimal.ZERO), JsonValue.of(BigDecimal.TEN));
        }

        @Test
        void a_maximum_length_beyond_what_is_ever_built_is_not_stepped_past() {
            Operation note = Operation.of(HttpMethod.GET, "/note", List.of(Parameter.of("text",
                    ParameterLocation.QUERY, true, new StringSchema(SchemaMetadata.none(),
                            Optional.empty(), Optional.of(Integer.MAX_VALUE), Optional.empty(),
                            Optional.empty())))).withId(OperationId.of("note"));

            assertThat(changesIn(note, accepted(note, value("text", ParameterLocation.QUERY,
                    JsonValue.of("hi"))), "outsideABound")).isEmpty();
        }

        @Test
        void a_string_is_lengthened_by_whole_characters_even_those_written_as_two() {
            Operation note = Operation.of(HttpMethod.GET, "/note", List.of(Parameter.of("text",
                    ParameterLocation.QUERY, true, new StringSchema(SchemaMetadata.none(),
                            Optional.empty(), Optional.of(3), Optional.empty(),
                            Optional.empty())))).withId(OperationId.of("note"));

            assertThat(changesIn(note, accepted(note, value("text", ParameterLocation.QUERY,
                    JsonValue.of("a\uD83D\uDE42"))), "outsideABound"))
                    .extracting(each -> ((JsonValue.JsonString) each.parameterValue("text",
                            ParameterLocation.QUERY).orElseThrow().value()).value())
                    .containsOnly("a\uD83D\uDE42\uD83D\uDE42\uD83D\uDE42");
        }

        @Test
        void an_enum_of_numbers_is_stepped_off_above_its_largest_and_a_mixed_one_is_left_alone() {
            assertThat(offTheList(List.of(JsonValue.of(3), JsonValue.of(7))))
                    .containsOnly(JsonValue.of(BigDecimal.valueOf(8)));
            assertThat(offTheList(List.of(JsonValue.TRUE))).containsOnly(JsonValue.FALSE);
            assertThat(offTheList(List.of(JsonValue.TRUE, JsonValue.FALSE))).isEmpty();
            assertThat(offTheList(List.of(JsonValue.of("a"), JsonValue.of(1)))).isEmpty();
            assertThat(offTheList(List.of(JsonValue.of("a"), JsonValue.NULL))).isEmpty();
        }

        @Test
        void null_is_not_sent_where_a_reference_or_a_choice_allows_it() {
            ObjectSchema holder = ObjectSchema.of(properties(
                    "byName", SchemaReference.to("MaybeWord"),
                    "choice", new io.restest.core.schema.ChoiceSchema(SchemaMetadata.none(),
                            List.of(NumberSchema.of(NumberKind.INTEGER), new StringSchema(
                                    SchemaMetadata.none().withNullable(true), Optional.empty(),
                                    Optional.empty(), Optional.empty(), Optional.empty()))),
                    "plain", StringSchema.of()), Set.of());
            Operation add = Operation.of(HttpMethod.POST, "/holders")
                    .withRequestBody(RequestBodyModel.json(holder, true))
                    .withId(OperationId.of("addHolder"));
            ApiModel api = ApiModel.of("Holders", "1.0", List.of(add)).withSchemas(Map.of(
                    "MaybeWord", new StringSchema(SchemaMetadata.none().withNullable(true),
                            Optional.empty(), Optional.empty(), Optional.empty(),
                            Optional.empty())));
            AcceptedRequests.Accepted accepted = new AcceptedRequests.Accepted(TestCase.of(
                    add.id(), List.of(), new BodyValue("application/json", JsonValue.object(
                            members("byName", JsonValue.of("w"), "choice", JsonValue.of(1),
                                    "plain", JsonValue.of("p"))),
                            new ValueOrigin.Generated("random"))), InteractionId.generate());
            List<TestCase> changed = new ArrayList<>();
            for (long seed = 0; seed < DRAWS; seed++) {
                new Mutations(api, Settings.from(onlyTheSwitch("sendNull")).mutation(),
                        GenerationSettings.defaults(), new SplittableRandom(seed),
                                AWKWARD).changeOneThingIn(add, accepted).ifPresent(changed::add);
            }

            assertThat(changed).extracting(each -> each.mutation().orElseThrow().path())
                    .containsOnly("body.plain");
        }

        @Test
        void an_array_outside_the_body_is_never_shortened_to_nothing() {
            Operation byIds = Operation.of(HttpMethod.GET, "/pets", List.of(Parameter.of("ids",
                    ParameterLocation.QUERY, true, new ArraySchema(SchemaMetadata.none(),
                            StringSchema.of(), Optional.of(1), Optional.empty(), false))))
                    .withId(OperationId.of("byIds"));
            Operation byPairs = Operation.of(HttpMethod.GET, "/pairs", List.of(Parameter.of("ids",
                    ParameterLocation.QUERY, true, new ArraySchema(SchemaMetadata.none(),
                            StringSchema.of(), Optional.of(2), Optional.empty(), false))))
                    .withId(OperationId.of("byPairs"));

            assertThat(changesIn(byIds, accepted(byIds, value("ids", ParameterLocation.QUERY,
                    JsonValue.array(JsonValue.of("1"), JsonValue.of("2")))), "outsideABound"))
                    .isEmpty();
            assertThat(changesIn(byPairs, accepted(byPairs, value("ids", ParameterLocation.QUERY,
                    JsonValue.array(JsonValue.of("1"), JsonValue.of("2")))), "outsideABound"))
                    .extracting(each -> each.parameterValue("ids", ParameterLocation.QUERY)
                            .orElseThrow().value())
                    .containsOnly(JsonValue.array(JsonValue.of("1")));
        }

        @Test
        void unique_items_are_not_repeated_to_lengthen_an_array() {
            ObjectSchema tagged = ObjectSchema.of(properties("tags", new ArraySchema(
                    SchemaMetadata.none(), StringSchema.of(), Optional.empty(), Optional.of(2),
                    true)), Set.of());
            Operation tag = Operation.of(HttpMethod.POST, "/tags")
                    .withRequestBody(RequestBodyModel.json(tagged, true))
                    .withId(OperationId.of("tag"));
            ApiModel api = ApiModel.of("Tags", "1.0", List.of(tag));
            AcceptedRequests.Accepted accepted = new AcceptedRequests.Accepted(TestCase.of(
                    tag.id(), List.of(), new BodyValue("application/json", JsonValue.object(
                            members("tags", JsonValue.array(JsonValue.of("a"), JsonValue.of("b")))),
                            new ValueOrigin.Generated("random"))), InteractionId.generate());

            for (String operator : List.of("outsideABound", "oversize")) {
                List<TestCase> changed = new ArrayList<>();
                for (long seed = 0; seed < 20; seed++) {
                    new Mutations(api, Settings.from(onlyTheSwitch(operator)).mutation(),
                            GenerationSettings.defaults(), new SplittableRandom(seed),
                                    AWKWARD).changeOneThingIn(tag, accepted).ifPresent(changed::add);
                }
                assertThat(changed).extracting(each -> each.mutation().orElseThrow().path())
                        .describedAs(operator)
                        .doesNotContain("body.tags");
            }
        }

        @Test
        void nothing_deeper_than_the_generator_builds_is_a_site() {
            Map<String, String> shallow = onlyTheSwitch("wrongType");
            Settings settings = Settings.from(shallow);
            GenerationSettings oneDeep = Settings.from(Map.of("generation.optionalNestingDepth",
                    "1", "generation.hardNestingDepth", "1")).generation();
            List<TestCase> changed = new ArrayList<>();
            for (long seed = 0; seed < DRAWS; seed++) {
                new Mutations(API, settings.mutation(), oneDeep, new SplittableRandom(seed),
                                AWKWARD).changeOneThingIn(ADD_PET, ADDED).ifPresent(changed::add);
            }

            assertThat(changed).isNotEmpty()
                    .extracting(each -> each.mutation().orElseThrow().path())
                    .noneMatch(path -> path.chars().filter(c -> c == '.').count() > 1
                            || path.contains("[]"));
        }

        private List<JsonValue> offTheList(List<JsonValue> accepted) {
            StringSchema listed = new StringSchema(SchemaMetadata.none().withEnumeration(accepted),
                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
            ObjectSchema holder = ObjectSchema.of(properties("v", listed), Set.of());
            Operation add = Operation.of(HttpMethod.POST, "/v")
                    .withRequestBody(RequestBodyModel.json(holder, true))
                    .withId(OperationId.of("addV"));
            AcceptedRequests.Accepted base = new AcceptedRequests.Accepted(TestCase.of(add.id(),
                    List.of(), new BodyValue("application/json", JsonValue.object(members("v",
                            accepted.get(0))), new ValueOrigin.Generated("random"))),
                    InteractionId.generate());
            List<JsonValue> sent = new ArrayList<>();
            for (long seed = 0; seed < 20; seed++) {
                new Mutations(ApiModel.of("V", "1.0", List.of(add)),
                        Settings.from(onlyTheSwitch("breakAnEnumeration")).mutation(),
                        GenerationSettings.defaults(), new SplittableRandom(seed),
                                AWKWARD).changeOneThingIn(add, base).ifPresent(changed -> sent.add(
                                ((JsonValue.JsonObject) changed.body().orElseThrow().value())
                                        .members().get("v")));
            }
            return sent;
        }
    }
}
