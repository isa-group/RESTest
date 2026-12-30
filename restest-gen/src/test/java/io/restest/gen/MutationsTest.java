package io.restest.gen;

import static io.restest.gen.MutationFixtures.ADDED;
import static io.restest.gen.MutationFixtures.ADD_PET;
import static io.restest.gen.MutationFixtures.ADD_PET_BY_FORM;
import static io.restest.gen.MutationFixtures.ADD_READING;
import static io.restest.gen.MutationFixtures.API;
import static io.restest.gen.MutationFixtures.AWKWARD;
import static io.restest.gen.MutationFixtures.DRAWS;
import static io.restest.gen.MutationFixtures.EVERY_CHANGE;
import static io.restest.gen.MutationFixtures.FIND_PETS;
import static io.restest.gen.MutationFixtures.FOUND;
import static io.restest.gen.MutationFixtures.PET;
import static io.restest.gen.MutationFixtures.READ;
import static io.restest.gen.MutationFixtures.READING;
import static io.restest.gen.MutationFixtures.REX;
import static io.restest.gen.MutationFixtures.accepted;
import static io.restest.gen.MutationFixtures.atChangedFromAdded;
import static io.restest.gen.MutationFixtures.bodied;
import static io.restest.gen.MutationFixtures.changesInThePetsModel;
import static io.restest.gen.MutationFixtures.changesInItsOwnModel;
import static io.restest.gen.MutationFixtures.draw;
import static io.restest.gen.MutationFixtures.members;
import static io.restest.gen.MutationFixtures.number;
import static io.restest.gen.MutationFixtures.onlyTheSwitch;
import static io.restest.gen.MutationFixtures.properties;
import static io.restest.gen.MutationFixtures.value;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import io.restest.core.execution.BodyValue;
import io.restest.core.execution.Intent;
import io.restest.core.execution.InteractionId;
import io.restest.core.execution.Mutation;
import io.restest.core.execution.ParameterValue;
import io.restest.core.execution.TestCase;
import io.restest.core.execution.ValueOrigin;
import io.restest.core.json.JsonValue;
import io.restest.core.model.ApiModel;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.Parameter;
import io.restest.core.model.ParameterLocation;
import io.restest.core.model.RequestBodyModel;
import io.restest.core.schema.ArraySchema;
import io.restest.core.schema.BooleanSchema;
import io.restest.core.schema.CanonicalSchema;
import io.restest.core.schema.NumberKind;
import io.restest.core.schema.NumberSchema;
import io.restest.core.schema.ObjectSchema;
import io.restest.core.schema.SchemaMetadata;
import io.restest.core.schema.StringSchema;
import io.restest.core.settings.GenerationSettings;
import io.restest.core.settings.MutationSettings;
import io.restest.core.settings.Settings;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class MutationsTest {

    private static final List<String> OPERATORS = List.of("dropRequired", "wrongLocation",
            "wrongType", "outsideABound", "breakAnEnumeration", "breakAPattern", "breakAFormat",
            "sendNull", "sendEmpty", "oversize", "wrongRoot", "emptyBody", "notJson",
            "wrongContentType", "beyondItsWidth");

    @Nested
    class DropRequired {

        @Test
        void drop_required_leaves_out_a_required_query_header_or_cookie_parameter_only() {
            List<TestCase> changed = changesInThePetsModel("dropRequired", FIND_PETS, FOUND);

            assertThat(changed).allSatisfy(each -> {
                Mutation mutation = each.mutation().orElseThrow();
                assertThat(each.intent()).isEqualTo(Intent.REFUSAL_EXPECTED);
                assertThat(mutation.operator()).isEqualTo("dropRequired");
                assertThat(mutation.of()).isEqualTo(FOUND.from());
                assertThat(each.parameterValue(mutation.path(), mutation.location())).isEmpty();
                assertThat(each.parameterValues()).hasSize(FOUND.testCase().parameterValues()
                        .size() - 1);
                assertThat(mutation.description()).startsWith("left out the required");
            });
            assertThat(changed).extracting(each -> each.mutation().orElseThrow().path())
                    .containsOnly("limit", "status", "q", "page size", "X-Trace", "session")
                    .contains("limit", "X-Trace", "session");
        }

        @Test
        void drop_required_leaves_out_a_required_property_at_any_depth_but_a_read_only_one() {
            List<TestCase> changed = changesInThePetsModel("dropRequired", ADD_PET, ADDED);

            assertThat(changed).extracting(each -> each.mutation().orElseThrow().path())
                    .containsOnly("body.name", "body.owner", "body.owner.email")
                    .contains("body.name", "body.owner.email");
            assertThat(changed).allSatisfy(each -> {
                JsonValue.JsonObject body = (JsonValue.JsonObject) each.body().orElseThrow()
                        .value();
                String path = each.mutation().orElseThrow().path();
                if (path.equals("body.owner.email")) {
                    assertThat(((JsonValue.JsonObject) body.members().get("owner")).members())
                            .isEmpty();
                } else {
                    assertThat(body.members()).doesNotContainKey(path.substring(5));
                }
                assertThat(each.body().orElseThrow().origin())
                        .describedAs("the body as a whole came from where it came from; the one "
                                + "thing changed is what the change records")
                        .isEqualTo(new ValueOrigin.Generated("random"));
            });
        }
    }

    @Nested
    class WrongLocation {

        @Test
        void wrong_location_moves_a_required_parameter_where_nothing_of_its_name_is_declared() {
            List<TestCase> changed = changesInThePetsModel("wrongLocation", FIND_PETS, FOUND);

            assertThat(changed).isNotEmpty().allSatisfy(each -> {
                Mutation mutation = each.mutation().orElseThrow();
                assertThat(each.intent()).isEqualTo(Intent.REFUSAL_EXPECTED);
                ParameterValue was = FOUND.testCase()
                        .parameterValue(mutation.path(), mutation.location()).orElseThrow();
                assertThat(each.parameterValue(mutation.path(), mutation.location())).isEmpty();
                ParameterValue moved = each.parameterValues().stream()
                        .filter(value -> value.name().equals(mutation.path())
                                && value.location() != mutation.location())
                        .findFirst().orElseThrow();
                assertThat(moved.value()).isEqualTo(was.value());
                assertThat(moved.origin()).isEqualTo(was.origin());
                if (mutation.path().equals("limit")) {
                    assertThat(moved.location())
                            .describedAs("a cookie called limit is already declared")
                            .isEqualTo(ParameterLocation.HEADER);
                }
            });
            assertThat(changed).extracting(each -> each.mutation().orElseThrow().path())
                    .describedAs("never the path; never Accept, which the client writes itself; "
                            + "never 'page size', whose name no header or cookie can carry")
                    .containsOnly("limit", "status", "q", "X-Trace", "session");
        }
    }

    @Nested
    class WrongType {

        @Test
        void wrong_type_sends_a_word_for_a_whole_number_and_nothing_for_a_string() {
            List<TestCase> changed = changesInThePetsModel("wrongType", FIND_PETS, FOUND);

            assertThat(changed).extracting(each -> each.mutation().orElseThrow().path())
                    .containsOnly("ownerId", "limit");
            assertThat(changed).allSatisfy(each -> {
                Mutation mutation = each.mutation().orElseThrow();
                ParameterValue sent = each.parameterValue(mutation.path(), mutation.location())
                        .orElseThrow();
                String word = ((JsonValue.JsonString) sent.value()).value();
                assertThat(word).describedAs("a word, and no whole number written as one")
                        .isNotEmpty().doesNotMatch("-?(0|[1-9][0-9]*)");
                assertThat(sent.origin()).isEqualTo(new ValueOrigin.Generated("wrongType"));
                assertThat(mutation.description()).contains("declared as a whole number");
            });
            assertThat(changed).extracting(each -> {
                Mutation mutation = each.mutation().orElseThrow();
                return each.parameterValue(mutation.path(), mutation.location()).orElseThrow()
                        .value();
            }).describedAs("not one word over and over, but many, a number with a fraction among "
                    + "them").contains(JsonValue.of("1.5"))
                    .satisfies(sent -> assertThat(new java.util.HashSet<>(sent))
                            .hasSizeGreaterThan(10));
        }

        @Test
        void wrong_type_sends_only_words_a_number_or_boolean_parameter_refuses() {
            Operation find = Operation.of(HttpMethod.GET, "/find",
                            List.of(Parameter.of("ratio", ParameterLocation.QUERY, true,
                                            NumberSchema.of(NumberKind.NUMBER)),
                                    Parameter.of("all", ParameterLocation.QUERY, true,
                                            BooleanSchema.of())))
                    .withId(OperationId.of("find"));
            AcceptedRequests.Accepted found = new AcceptedRequests.Accepted(TestCase.of(find.id(),
                    List.of(value("ratio", ParameterLocation.QUERY, JsonValue.of(2)),
                            value("all", ParameterLocation.QUERY, JsonValue.TRUE))),
                    InteractionId.generate());

            ApiModel api = ApiModel.of("One", "1.0", List.of(find));
            List<TestCase> changed = new ArrayList<>();
            for (long seed = 0; seed < 600; seed++) {
                new Mutations(api, Settings.from(onlyTheSwitch("wrongType")).mutation(),
                        GenerationSettings.defaults(), new SplittableRandom(seed),
                                AWKWARD).changeOneThingIn(find, found).ifPresent(changed::add);
            }
            Map<String, List<String>> sent = new HashMap<>();
            for (TestCase each : changed) {
                Mutation mutation = each.mutation().orElseThrow();
                sent.computeIfAbsent(mutation.path(), path -> new ArrayList<>()).add(
                        ((JsonValue.JsonString) each.parameterValue(mutation.path(),
                                mutation.location()).orElseThrow().value()).value());
            }

            assertThat(sent.get("ratio")).describedAs("what reads as a number is never sent")
                    .isNotEmpty().doesNotContain("1.5", "1e3", "1", "-1", "0")
                    .contains("abc", "true");
            assertThat(sent.get("all")).describedAs("nor what reads as a yes-or-no")
                    .isNotEmpty().doesNotContain("true", "false")
                    .contains("1", "yes");
        }

        @Test
        void wrong_type_inside_a_body_sends_any_kind_the_shape_refuses_but_null() {
            List<TestCase> changed = changesInThePetsModel("wrongType", ADD_PET, ADDED);

            assertThat(changed).isNotEmpty().allSatisfy(each -> {
                String path = each.mutation().orElseThrow().path();
                JsonValue sent = atChangedFromAdded(each, path);
                assertThat(isOfTheKind(sent, declaredInAPet(path)))
                        .describedAs("%s at %s", sent, path).isFalse();
                assertThat(sent).isNotInstanceOf(JsonValue.JsonNull.class);
            });
            assertThat(changed).extracting(each -> each.mutation().orElseThrow().path())
                    .contains("body.name", "body.age", "body.tags", "body.owner",
                            "body.owner.email", "body.tags[]")
                    .doesNotContain("body.id");
        }

        @Test
        void wrong_type_sends_fractions_numbers_as_words_nested_empty_arrays_and_awkward_values() {
            NumberSchema whole = NumberSchema.of(NumberKind.INTEGER);
            Operation addCount = Operation.of(HttpMethod.POST, "/count")
                    .withRequestBody(RequestBodyModel.json(ObjectSchema.of(Map.of("n", whole),
                            Set.of("n")), true))
                    .withId(OperationId.of("addCount"));

            ApiModel api = ApiModel.of("One", "1.0", List.of(addCount));
            AcceptedRequests.Accepted accepted = bodied(addCount,
                    JsonValue.object(Map.of("n", JsonValue.of(3))));
            List<JsonValue> sent = new ArrayList<>();
            for (long seed = 0; seed < 600; seed++) {
                new Mutations(api, Settings.from(onlyTheSwitch("wrongType")).mutation(),
                        GenerationSettings.defaults(), new SplittableRandom(seed),
                                AWKWARD).changeOneThingIn(addCount, accepted)
                        .ifPresent(each -> sent.add(atChangedFromAdded(each, "body.n")));
            }

            assertThat(sent).isNotEmpty().allSatisfy(each -> assertThat(
                    each instanceof JsonValue.JsonNumber number
                            && number.value().stripTrailingZeros().scale() <= 0)
                    .describedAs("a whole number was sent as one of the wrong kind: %s", each)
                    .isFalse());
            assertThat(sent).contains(JsonValue.of(new BigDecimal("1.5")), JsonValue.of("1"),
                    JsonValue.array(JsonValue.array(List.of())), JsonValue.of("🙂🙂🙂"));
            assertThat(new java.util.HashSet<>(sent)).hasSizeGreaterThan(20);
        }

        @Test
        void only_the_fuzzing_dictionary_lends_its_awkward_values() throws Exception {
            Dictionary toPushWith = DictionaryDocument.readOwn("""
                    version: 1
                    name: fuzzing
                    keyedBy: type
                    values:
                      string: ["only-in-the-list-to-push-with"]
                    """, "a list to push with");
            Dictionary ofAnotherName = DictionaryDocument.readOwn("""
                    version: 1
                    name: good-values
                    keyedBy: type
                    values:
                      string: ["never-a-wrong-kind"]
                    """, "a list of another name");
            // Written where the question about every kind is asked - an operation called 'any',
            // a place called 'value' - so that only its name keeps it out.
            Dictionary handedOver = DictionaryDocument.read("""
                    version: 1
                    name: mine
                    keyedBy: operationAndParameter
                    values:
                      any:
                        value: ["from-a-file-of-somebodys"]
                    """, "mine.yaml");

            assertThat(handedOver.valuesFor(io.restest.core.gen.ValueRequest.of(
                    OperationId.of("any"), "value", ParameterLocation.BODY, StringSchema.of())))
                    .describedAs("the file's list does answer the question the changes ask, so "
                            + "what keeps it out below is its name alone")
                    .containsExactly(JsonValue.of("from-a-file-of-somebodys"));
            assertThat(Mutations.awkwardValuesIn(List.of(toPushWith, ofAnotherName, handedOver)))
                    .contains(JsonValue.of("only-in-the-list-to-push-with"))
                    .doesNotContain(JsonValue.of("never-a-wrong-kind"),
                            JsonValue.of("from-a-file-of-somebodys"));
            assertThat(Mutations.awkwardValuesIn(List.of(Dictionaries.shipped())))
                    .describedAs("the list RESTest carries, every kind of value in it")
                    .contains(JsonValue.of("🙂🙂🙂"), JsonValue.of(new BigDecimal("1.5")),
                            JsonValue.array(List.of()), JsonValue.object(Map.of()))
                    .doesNotContain(JsonValue.NULL);
        }

        private boolean isOfTheKind(JsonValue value, CanonicalSchema shape) {
            return switch (shape) {
                case StringSchema text -> value instanceof JsonValue.JsonString
                        || value instanceof JsonValue.JsonNull && text.metadata().nullable();
                case NumberSchema number when number.kind() == NumberKind.INTEGER ->
                        value instanceof JsonValue.JsonNumber written
                                && written.value().stripTrailingZeros().scale() <= 0;
                case NumberSchema ignored -> value instanceof JsonValue.JsonNumber;
                case ArraySchema ignored -> value instanceof JsonValue.JsonArray;
                case ObjectSchema ignored -> value instanceof JsonValue.JsonObject;
                default -> throw new IllegalArgumentException("no such kind in a pet: " + shape);
            };
        }

        @Test
        void wrong_type_sends_words_that_arrive_as_written() {
            Operation get = Operation.of(HttpMethod.GET, "/items/{id}", List.of(
                            Parameter.of("id", ParameterLocation.PATH, true,
                                    NumberSchema.of(NumberKind.INTEGER)),
                            Parameter.of("X-Count", ParameterLocation.HEADER, true,
                                    NumberSchema.of(NumberKind.INTEGER)),
                            Parameter.of("page", ParameterLocation.QUERY, true,
                                    NumberSchema.of(NumberKind.INTEGER))))
                    .withId(OperationId.of("getItem"));
            AcceptedRequests.Accepted got = new AcceptedRequests.Accepted(TestCase.of(get.id(),
                    List.of(value("id", ParameterLocation.PATH, JsonValue.of(7)),
                            value("X-Count", ParameterLocation.HEADER, JsonValue.of(3)),
                            value("page", ParameterLocation.QUERY, JsonValue.of(1)))),
                    InteractionId.generate());
            ApiModel api = ApiModel.of("One", "1.0", List.of(get));

            Map<String, List<String>> sent = new HashMap<>();
            for (long seed = 0; seed < 600; seed++) {
                new Mutations(api, Settings.from(onlyTheSwitch("wrongType")).mutation(),
                        GenerationSettings.defaults(), new SplittableRandom(seed), AWKWARD)
                        .changeOneThingIn(get, got).ifPresent(each -> {
                            Mutation mutation = each.mutation().orElseThrow();
                            sent.computeIfAbsent(mutation.path(), path -> new ArrayList<>()).add(
                                    ((JsonValue.JsonString) each.parameterValue(mutation.path(),
                                            mutation.location()).orElseThrow().value()).value());
                        });
            }

            assertThat(sent).containsOnlyKeys("id", "X-Count", "page");
            assertThat(sent.get("X-Count")).isNotEmpty().allSatisfy(word -> {
                assertThat(word).describedAs("trimmed on the way, it would arrive as another word")
                        .isEqualTo(word.strip()).isNotEmpty();
                assertThat(RequestBuilder.canBeSentFrom(JsonValue.of(word),
                        ParameterLocation.HEADER)).describedAs(word).isTrue();
            }).doesNotContain(" 1", "1 ").contains("abc", "1.5");
            assertThat(sent.get("id")).describedAs("a space is written into an address, not lost")
                    .contains(" 1");
            for (String parameter : List.of("id", "X-Count", "page")) {
                assertThat(sent.get(parameter)).describedAs(parameter).allSatisfy(word ->
                        assertThat(word.length()).isLessThan(10_000));
            }
            assertThat(sent.get("page")).describedAs("1e3 is a whole number, however it is written")
                    .doesNotContain("1e3").contains("1.5");
        }

        private CanonicalSchema declaredInAPet(String path) {
            return switch (path) {
                case "body.tags[]" -> StringSchema.of();
                case "body.owner.email" -> StringSchema.of();
                default -> PET.properties().get(path.substring("body.".length()));
            };
        }

    }

    @Nested
    class OutsideABound {

        @Test
        void outside_a_bound_sends_one_below_the_minimum_and_one_above_the_maximum() {
            List<TestCase> changed = changesInThePetsModel("outsideABound", FIND_PETS, FOUND);

            assertThat(changed).extracting(each -> each.mutation().orElseThrow().path())
                    .containsOnly("limit");
            assertThat(changed).extracting(each -> each.parameterValue("limit",
                            ParameterLocation.QUERY).orElseThrow().value())
                    .containsOnly(JsonValue.of(BigDecimal.ZERO), JsonValue.of(BigDecimal.valueOf(101)))
                    .contains(JsonValue.of(BigDecimal.ZERO), JsonValue.of(BigDecimal.valueOf(101)));
        }

        @Test
        void outside_a_bound_sends_one_character_or_item_past_a_length_or_count() {
            List<TestCase> changed = changesInThePetsModel("outsideABound", ADD_PET, ADDED);

            assertThat(changed).extracting(each -> each.mutation().orElseThrow().path())
                    .containsOnly("body.name", "body.age", "body.tags");
            assertThat(changed).allSatisfy(each -> {
                String path = each.mutation().orElseThrow().path();
                JsonValue sent = atChangedFromAdded(each, path);
                switch (path) {
                    case "body.name" -> assertThat(((JsonValue.JsonString) sent).value())
                            .isIn("", "Rexxxxxxxxxxxxxxxxxxxxxxxxxxxxx");
                    case "body.age" -> assertThat(sent).isEqualTo(JsonValue.of(-1));
                    default -> assertThat(((JsonValue.JsonArray) sent).elements())
                            .containsExactly(JsonValue.of("a"), JsonValue.of("b"),
                                    JsonValue.of("a"), JsonValue.of("b"), JsonValue.of("a"),
                                    JsonValue.of("b"));
                }
            });
            assertThat(changed).extracting(each -> atChangedFromAdded(each, "body.name"))
                    .describedAs("thirty-one characters, one more than thirty")
                    .contains(JsonValue.of("Rex" + "x".repeat(28)));
        }

        @Test
        void an_exclusive_bound_is_sent_as_the_bound_itself() {
            Operation page = Operation.of(HttpMethod.GET, "/page", List.of(Parameter.of("n",
                    ParameterLocation.QUERY, true, new NumberSchema(SchemaMetadata.none(),
                            NumberKind.NUMBER, Optional.empty(), Optional.of(BigDecimal.ZERO),
                            Optional.empty(), Optional.of(BigDecimal.TEN), Optional.empty(),
                            Optional.empty())))).withId(OperationId.of("page"));

            assertThat(changesInItsOwnModel(page, accepted(page, value("n", ParameterLocation.QUERY,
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

            assertThat(changesInItsOwnModel(note, accepted(note, value("text", ParameterLocation.QUERY,
                    JsonValue.of("hi"))), "outsideABound")).isEmpty();
        }

        @Test
        void a_string_is_lengthened_by_whole_characters_even_those_written_as_two() {
            Operation note = Operation.of(HttpMethod.GET, "/note", List.of(Parameter.of("text",
                    ParameterLocation.QUERY, true, new StringSchema(SchemaMetadata.none(),
                            Optional.empty(), Optional.of(3), Optional.empty(),
                            Optional.empty())))).withId(OperationId.of("note"));

            assertThat(changesInItsOwnModel(note, accepted(note, value("text", ParameterLocation.QUERY,
                    JsonValue.of("a\uD83D\uDE42"))), "outsideABound"))
                    .extracting(each -> ((JsonValue.JsonString) each.parameterValue("text",
                            ParameterLocation.QUERY).orElseThrow().value()).value())
                    .containsOnly("a\uD83D\uDE42\uD83D\uDE42\uD83D\uDE42");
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

            assertThat(changesInItsOwnModel(byIds, accepted(byIds, value("ids", ParameterLocation.QUERY,
                    JsonValue.array(JsonValue.of("1"), JsonValue.of("2")))), "outsideABound"))
                    .isEmpty();
            assertThat(changesInItsOwnModel(byPairs, accepted(byPairs, value("ids", ParameterLocation.QUERY,
                    JsonValue.array(JsonValue.of("1"), JsonValue.of("2")))), "outsideABound"))
                    .extracting(each -> each.parameterValue("ids", ParameterLocation.QUERY)
                            .orElseThrow().value())
                    .containsOnly(JsonValue.array(JsonValue.of("1")));
        }
    }

    @Nested
    class OffTheList {

        @Test
        void break_an_enumeration_sends_a_value_of_the_same_kind_not_in_the_enum() {
            List<TestCase> changed = changesInThePetsModel("breakAnEnumeration", FIND_PETS, FOUND);

            assertThat(changed).extracting(each -> each.parameterValue("status",
                            ParameterLocation.QUERY).orElseThrow().value())
                    .containsOnly(JsonValue.of("AVAILABLE"), JsonValue.of("availableX"))
                    .contains(JsonValue.of("AVAILABLE"), JsonValue.of("availableX"));
        }

        @Test
        void break_a_pattern_sends_a_value_the_pattern_refuses_close_to_the_accepted_one() {
            List<TestCase> changed = changesInThePetsModel("breakAPattern", FIND_PETS, FOUND);

            assertThat(changed).isNotEmpty().allSatisfy(each -> {
                String sent = ((JsonValue.JsonString) each.parameterValue("code",
                        ParameterLocation.QUERY).orElseThrow().value()).value();
                assertThat(Pattern.compile("^[a-z]+$").matcher(sent).find()).isFalse();
                assertThat(each.mutation().orElseThrow().description())
                        .contains("which its pattern ^[a-z]+$ refuses");
            });
        }

        @Test
        void a_long_value_is_quoted_cut_between_characters_never_inside_an_emoji() {
            // Written as JSON, the quote and thirty-eight letters come first, so the fortieth
            // character, where the quote stops, is the emoji - two halves in a Java string.
            String word = "x".repeat(38) + "😀";
            Operation find = Operation.of(HttpMethod.GET, "/moods", List.of(
                            Parameter.of("mood", ParameterLocation.QUERY, true,
                                    new StringSchema(SchemaMetadata.none().withEnumeration(
                                            List.of(JsonValue.of(word))), Optional.empty(),
                                            Optional.empty(), Optional.empty(), Optional.empty()))))
                    .withId(OperationId.of("findMoods"));

            List<TestCase> changed = changesInItsOwnModel(find, accepted(find,
                    value("mood", ParameterLocation.QUERY, JsonValue.of(word))),
                    "breakAnEnumeration");

            assertThat(changed).extracting(each -> each.mutation().orElseThrow().description())
                    .isNotEmpty()
                    .allSatisfy(description -> assertThat(description.codePoints())
                            .describedAs("half a character, which no file can hold")
                            .noneMatch(point -> Character.getType(point) == Character.SURROGATE))
                    .anySatisfy(description -> assertThat(description)
                            .contains("\"" + "X".repeat(38) + "😀..."));
        }

        @Test
        void a_pattern_the_platform_cannot_read_breaks_nothing_and_forbids_nothing() {
            Operation search = Operation.of(HttpMethod.GET, "/search", List.of(Parameter.of("q",
                    ParameterLocation.QUERY, true, new StringSchema(SchemaMetadata.none(),
                            Optional.empty(), Optional.empty(), Optional.of("(unclosed"),
                            Optional.empty())))).withId(OperationId.of("search"));
            AcceptedRequests.Accepted accepted = accepted(search,
                    value("q", ParameterLocation.QUERY, JsonValue.of("rex")));

            assertThat(changesInItsOwnModel(search, accepted, "breakAPattern")).isEmpty();
            assertThat(changesInItsOwnModel(search, accepted, "sendEmpty"))
                    .describedAs("a rule nobody can read is not a rule against the empty word")
                    .isEmpty();
        }
    }

    @Nested
    class NothingAndEmpty {

        @Test
        void send_null_only_inside_a_body_where_the_shape_refuses_null() {
            List<TestCase> changed = changesInThePetsModel("sendNull", ADD_PET, ADDED);

            assertThat(changed).extracting(each -> each.mutation().orElseThrow().path())
                    .contains("body.name", "body.tag", "body.owner.email")
                    .doesNotContain("body.nickname", "body.id");
            assertThat(changesInThePetsModel("sendNull", FIND_PETS, FOUND))
                    .describedAs("outside a body, nothing can say null")
                    .isEmpty();
        }

        @Test
        void send_empty_where_the_document_forbids_empty_never_in_the_path() {
            assertThat(changesInThePetsModel("sendEmpty", FIND_PETS, FOUND))
                    .extracting(each -> each.mutation().orElseThrow().path())
                    .describedAs("an empty word is not a number, not on status's list, and not "
                            + "something code's pattern accepts")
                    .containsOnly("limit", "status", "code");
            List<TestCase> inTheBody = changesInThePetsModel("sendEmpty", ADD_PET, ADDED);
            assertThat(inTheBody).extracting(each -> each.mutation().orElseThrow().path())
                    .containsOnly("body.name", "body.owner", "body.owner.email");
            assertThat(inTheBody).allSatisfy(each -> assertThat(each.intent())
                    .isEqualTo(Intent.REFUSAL_EXPECTED));
        }

    }

    @Nested
    class FarTooMuch {

        @Test
        void oversize_beyond_a_stated_maximum_expects_a_refusal() {
            List<TestCase> changed = changesInThePetsModel("oversize", ADD_PET, ADDED);

            assertThat(changed).extracting(each -> each.mutation().orElseThrow().path())
                    .containsOnly("body.name", "body.tags");
            assertThat(changed).allSatisfy(each -> {
                assertThat(each.intent()).isEqualTo(Intent.REFUSAL_EXPECTED);
                JsonValue sent = atChangedFromAdded(each, each.mutation().orElseThrow().path());
                if (sent instanceof JsonValue.JsonString word) {
                    assertThat(word.value()).hasSize(10_000).startsWith("Rex");
                } else {
                    assertThat(((JsonValue.JsonArray) sent).elements()).hasSize(1_000);
                }
            });
        }

        @Test
        void an_oversized_value_is_as_long_as_the_settings_say() {
            Map<String, String> given = onlyTheSwitch("oversize");
            given.put("mutation.oversizedLength", "40");
            List<TestCase> names = new ArrayList<>();
            for (long seed = 0; seed < DRAWS; seed++) {
                new Mutations(API, Settings.from(given).mutation(), GenerationSettings.defaults(),
                        new SplittableRandom(seed), AWKWARD)
                        .changeOneThingIn(ADD_PET, ADDED)
                        .filter(changed -> changed.mutation().orElseThrow().path()
                                .equals("body.name"))
                        .ifPresent(names::add);
            }

            assertThat(names).describedAs("the name, whose most is thirty").isNotEmpty()
                    .allSatisfy(changed -> {
                        assertThat(((JsonValue.JsonString) atChangedFromAdded(changed, "body.name")).value())
                                .hasSize(40);
                        assertThat(changed.mutation().orElseThrow().description())
                                .contains("40 characters");
                    });
        }
    }

    @Nested
    class NotQuiteTheFormat {

        private final Operation book = Operation.of(HttpMethod.POST, "/bookings/{code}",
                        List.of(Parameter.of("code", ParameterLocation.PATH, true,
                                        StringSchema.ofFormat("uuid")),
                                Parameter.of("on", ParameterLocation.QUERY, true,
                                        StringSchema.ofFormat("date"))))
                .withRequestBody(RequestBodyModel.json(ObjectSchema.of(properties(
                        "email", StringSchema.ofFormat("email"),
                        "at", StringSchema.ofFormat("date-time"),
                        "site", StringSchema.ofFormat("url"),
                        "colour", StringSchema.ofFormat("colour"),
                        "kind", new StringSchema(SchemaMetadata.none().withEnumeration(List.of(
                                JsonValue.of("2021-01-05"))), Optional.empty(), Optional.empty(),
                                Optional.empty(), Optional.of("date"))), Set.of()), true))
                .withId(OperationId.of("book"));

        private final AcceptedRequests.Accepted booked = new AcceptedRequests.Accepted(
                TestCase.of(book.id(), List.of(
                                value("code", ParameterLocation.PATH,
                                        JsonValue.of("123e4567-e89b-12d3-a456-426614174000")),
                                value("on", ParameterLocation.QUERY, JsonValue.of("2021-01-05"))),
                        new BodyValue("application/json", JsonValue.object(members(
                                "email", JsonValue.of("ann@example.org"),
                                "at", JsonValue.of("2021-01-05T10:00:00Z"),
                                "site", JsonValue.of("https://example.org"),
                                "colour", JsonValue.of("red"),
                                "kind", JsonValue.of("2021-01-05"))),
                                new ValueOrigin.Generated("random"))),
                InteractionId.generate());

        @Test
        void break_a_format_sends_a_near_miss_of_the_format_in_a_parameter_or_a_body() {
            List<TestCase> changed = changesInItsOwnModel(book, booked, "breakAFormat");

            assertThat(changed).isNotEmpty().allSatisfy(each -> {
                Mutation mutation = each.mutation().orElseThrow();
                assertThat(each.intent()).isEqualTo(Intent.REFUSAL_EXPECTED);
                assertThat(mutation.operator()).isEqualTo("breakAFormat");
                assertThat(mutation.description()).contains(", which is not a valid ");
            });
            Map<String, List<String>> sent = new HashMap<>();
            for (TestCase each : changed) {
                Mutation mutation = each.mutation().orElseThrow();
                JsonValue value = mutation.location() == ParameterLocation.BODY
                        ? atChangedFromAdded(each, mutation.path())
                        : each.parameterValue(mutation.path(), mutation.location()).orElseThrow()
                                .value();
                sent.computeIfAbsent(mutation.path(), path -> new ArrayList<>())
                        .add(((JsonValue.JsonString) value).value());
            }
            assertThat(sent).describedAs("a format with no fixed rules is not judged, and a closed "
                    + "list is broken by a change of its own")
                    .containsOnlyKeys("code", "on", "body.email", "body.at", "body.site");
            assertThat(sent.get("on")).isSubsetOf("2021-02-30", "2021-13-01", "2021-00-10",
                    "2021-1-5", "2021/01/05");
            assertThat(sent.get("body.email")).isSubsetOf("a@b.", "@example.com", "user@",
                    "a@@example.com", "user.example.com", "user@exa mple.com");
            assertThat(sent.get("body.site")).describedAs("a url is a uri by another name")
                    .isSubsetOf("http//example.com", "://example.com", "http://exa mple.com");
            assertThat(sent.get("code")).isSubsetOf("123e4567-e89b-12d3-a456",
                    "123e4567-e89b-12d3-a456-42661417400g", "123e4567e89b12d3a456426614174000x");
            assertThat(sent.get("body.at")).isNotEmpty();
            assertThat(sent.get("on")).describedAs("not one a strict reader of dates reads")
                    .isNotEmpty().allSatisfy(word -> assertThatExceptionOfType(
                            java.time.format.DateTimeParseException.class)
                            .isThrownBy(() -> java.time.LocalDate.parse(word)));
            assertThat(sent.get("body.at")).describedAs("nor of a moment in time")
                    .allSatisfy(word -> assertThatExceptionOfType(
                            java.time.format.DateTimeParseException.class)
                            .isThrownBy(() -> java.time.OffsetDateTime.parse(word)));
            assertThat(sent.get("code")).describedAs("nor of an identifier")
                    .isNotEmpty().allSatisfy(word -> assertThatExceptionOfType(
                            IllegalArgumentException.class)
                            .isThrownBy(() -> java.util.UUID.fromString(word)));
            assertThat(sent.get("body.site")).describedAs("nor a whole web address")
                    .allSatisfy(word -> assertThat(isAnAbsoluteAddress(word)).isFalse());
        }

        private boolean isAnAbsoluteAddress(String word) {
            try {
                return new java.net.URI(word).isAbsolute();
            } catch (java.net.URISyntaxException notOne) {
                return false;
            }
        }

        @Test
        void break_a_format_switched_off_alone_leaves_the_others_on() {
            Map<String, String> allButIt = new HashMap<>();
            allButIt.put("mutation.breakAFormat", "false");
            List<TestCase> changed = draw(Settings.from(allButIt).mutation(), book, booked);

            assertThat(changed).isNotEmpty().extracting(each -> each.mutation().orElseThrow()
                    .operator()).doesNotContain("breakAFormat");
        }
    }

    @Nested
    class TheEdgesOfANumber {

        @Test
        void beyond_its_width_sends_past_what_the_format_of_a_number_holds() {
            List<TestCase> changed = changesInThePetsModel("beyondItsWidth", ADD_READING, READ);

            assertThat(changed).allSatisfy(each -> assertThat(each.intent())
                    .isEqualTo(Intent.REFUSAL_EXPECTED));
            BigDecimal farPast = new BigDecimal("987654321".repeat(1_112).substring(0, 10_000));
            assertThat(sentAt(changed, "body.count")).containsOnly(
                    new BigDecimal("2147483648"), new BigDecimal("-2147483649"), farPast);
            assertThat(sentAt(changed, "body.level"))
                    .describedAs("a stated most does not stop it: past the width is past that too")
                    .contains(new BigDecimal("2147483648"));
            assertThat(sentAt(changed, "body.ratio")).containsOnly(
                    new BigDecimal("1.7976931348623157E309"),
                    new BigDecimal("-1.7976931348623157E309"), farPast);
            assertThat(sentAt(changed, "body.weight")).containsOnly(
                    new BigDecimal("3.4028235E39"), new BigDecimal("-3.4028235E39"), farPast);
            assertThat(sentAt(changed, "since"))
                    .describedAs("in a web address, a number that long is an address too long")
                    .containsOnly(new BigDecimal("9223372036854775808"),
                            new BigDecimal("-9223372036854775809"));
            assertThat(changed).extracting(each -> each.mutation().orElseThrow().path())
                    .describedAs("no format, or one whose edges are not known, names no width")
                    .doesNotContain("body.total", "body.byte");
            assertThat(changed).extracting(each -> each.mutation().orElseThrow().description())
                    .contains("sent 2147483648 for body.count, one past the largest an int32 "
                            + "can hold", "sent a number 10000 digits long for body.count, far "
                            + "past what an int32 can hold");
        }

        @Test
        void beyond_its_width_never_changes_a_header_the_client_writes() {
            StringSchema json = new StringSchema(SchemaMetadata.none().withEnumeration(List.of(
                    JsonValue.of("application/json"))), Optional.empty(), Optional.empty(),
                    Optional.empty(), Optional.empty());
            Operation upload = Operation.of(HttpMethod.PUT, "/blobs",
                            List.of(Parameter.of("Content-Length", ParameterLocation.HEADER, true,
                                            number(NumberKind.INTEGER, "int64")),
                                    Parameter.of("Content-Type", ParameterLocation.HEADER, true,
                                            json)))
                    .withRequestBody(RequestBodyModel.json(READING, true))
                    .withId(OperationId.of("upload"));
            AcceptedRequests.Accepted sent = new AcceptedRequests.Accepted(TestCase.of(
                    upload.id(), List.of(
                            value("Content-Length", ParameterLocation.HEADER, JsonValue.of(80)),
                            value("Content-Type", ParameterLocation.HEADER,
                                    JsonValue.of("application/json"))),
                    READ.testCase().body().orElseThrow()), InteractionId.generate());

            for (Mutations.Operator operator : Mutations.Operator.values()) {
                assertThat(changesInItsOwnModel(upload, sent, operator.written()))
                        .extracting(each -> each.mutation().orElseThrow().location())
                        .describedAs(operator.written())
                        .doesNotContain(ParameterLocation.HEADER);
            }
        }

        @Test
        void beyond_its_width_skips_a_width_the_bound_of_the_document_lets_through() {
            NumberSchema unsigned = new NumberSchema(SchemaMetadata.none(), NumberKind.INTEGER,
                    Optional.empty(), Optional.empty(), Optional.of(new BigDecimal("4294967295")),
                    Optional.empty(), Optional.empty(), Optional.of("int32"));
            Operation addCount = Operation.of(HttpMethod.POST, "/count")
                    .withRequestBody(RequestBodyModel.json(unsigned, true))
                    .withId(OperationId.of("addCount"));

            assertThat(changesInItsOwnModel(addCount, bodied(addCount, JsonValue.of(12)), "beyondItsWidth"))
                    .isNotEmpty()
                    .extracting(each -> ((JsonValue.JsonNumber) each.body().orElseThrow().value())
                            .value())
                    .describedAs("not what the bound lets through, but the other side, and far "
                            + "past the bound itself")
                    .containsOnly(new BigDecimal("-2147483649"),
                            new BigDecimal("987654321".repeat(1_112).substring(0, 10_000)));
        }

        @Test
        void a_body_that_is_one_number_is_changed_like_any_number() {
            Operation addCount = Operation.of(HttpMethod.POST, "/count")
                    .withRequestBody(RequestBodyModel.json(number(NumberKind.INTEGER, "int32"),
                            true))
                    .withId(OperationId.of("addCount"));

            assertThat(changesInItsOwnModel(addCount, bodied(addCount, JsonValue.of(12)), "beyondItsWidth"))
                    .isNotEmpty()
                    .allSatisfy(each -> {
                        assertThat(each.mutation().orElseThrow().path()).isEqualTo("body");
                        assertThat(each.mutation().orElseThrow().description())
                                .containsAnyOf(" for the body, one past the ",
                                        " for the body, far past what an int32 can hold");
                    });
        }

        private List<BigDecimal> sentAt(List<TestCase> changed, String path) {
            List<BigDecimal> sent = new ArrayList<>();
            for (TestCase each : changed) {
                Mutation mutation = each.mutation().orElseThrow();
                if (!mutation.path().equals(path)) {
                    continue;
                }
                JsonValue value = mutation.location() == ParameterLocation.BODY
                        ? ((JsonValue.JsonObject) each.body().orElseThrow().value()).members()
                                .get(path.substring("body.".length()))
                        : each.parameterValue(path, mutation.location()).orElseThrow().value();
                sent.add(((JsonValue.JsonNumber) value).value());
            }
            return sent;
        }
    }

    @Nested
    class SwitchedOff {

        @Test
        void by_default_each_mutation_expects_a_refusal() {
            assertThat(draw(MutationSettings.defaults(), ADD_PET, ADDED))
                    .isNotEmpty()
                    .allSatisfy(each -> assertThat(each.intent())
                            .isEqualTo(Intent.REFUSAL_EXPECTED));
        }

        @Test
        void with_every_mutation_off_nothing_is_changed() {
            MutationSettings off = MutationSettings.defaults().withNothingChanged();

            assertThat(draw(off, ADD_PET, ADDED)).isEmpty();
            assertThat(draw(off, FIND_PETS, FOUND)).isEmpty();
        }

        @Test
        void with_every_kind_on_each_change_differs_from_the_accepted_request_and_names_it() {
            List<TestCase> changed = new ArrayList<>(draw(EVERY_CHANGE, ADD_PET, ADDED));
            changed.addAll(draw(EVERY_CHANGE, FIND_PETS, FOUND));
            changed.addAll(draw(EVERY_CHANGE, ADD_READING, READ));

            assertThat(changed).extracting(each -> each.mutation().orElseThrow().operator())
                    .containsAll(java.util.Arrays.stream(Mutations.Operator.values())
                            .map(Mutations.Operator::written).toList());
            assertThat(changed).allSatisfy(each -> {
                TestCase base = each.operation().equals(ADD_PET.id()) ? ADDED.testCase()
                        : each.operation().equals(ADD_READING.id()) ? READ.testCase()
                        : FOUND.testCase();
                assertThat(each.parameterValues().equals(base.parameterValues())
                        && each.body().equals(base.body()))
                        .describedAs("a change that changes nothing is not a change")
                        .isFalse();
                assertThat(each.id()).isNotEqualTo(base.id());
            });
        }

        @Test
        void a_form_body_is_left_alone() {
            AcceptedRequests.Accepted byForm = new AcceptedRequests.Accepted(
                    TestCase.of(ADD_PET_BY_FORM.id(), List.of(), new BodyValue(
                            "application/x-www-form-urlencoded", REX,
                            new ValueOrigin.Generated("random"))),
                    InteractionId.generate());

            assertThat(draw(EVERY_CHANGE, ADD_PET_BY_FORM, byForm)).isEmpty();
        }
    }

    @Nested
    class EachKind {

        @Test
        void each_kind_is_switched_on_by_its_own_setting_alone_and_none_with_violations_off() {
            for (String name : OPERATORS) {
                Map<String, String> given = onlyTheSwitch(name);
                assertThat(switchedOn(Settings.from(given).mutation()))
                        .describedAs("switched on with only mutation.%s", name)
                        .containsExactly(name);

                given.put("mutation.violations", "false");
                assertThat(switchedOn(Settings.from(given).mutation()))
                        .describedAs("switched on with only mutation.%s, and violations off", name)
                        .isEmpty();
            }
        }

        @Test
        void drop_required_empty_body_not_json_and_wrong_content_type_are_not_judged_against_the_shape() {
            assertThat(Arrays.stream(Mutations.Operator.values())
                            .filter(each -> !each.judgesTheShape())
                            .map(Mutations.Operator::written))
                    .containsExactlyInAnyOrder("dropRequired", "emptyBody", "notJson",
                            "wrongContentType");
        }

        @Test
        void the_kinds_keep_the_order_the_draw_follows() {
            assertThat(Arrays.stream(Mutations.Operator.values()).map(Mutations.Operator::written))
                    .containsExactlyElementsOf(OPERATORS);
        }
    }

    private static List<String> switchedOn(MutationSettings settings) {
        return Arrays.stream(Mutations.Operator.values())
                .filter(each -> each.isOn(settings))
                .map(Mutations.Operator::written)
                .toList();
    }
}
