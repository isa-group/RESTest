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
import static io.restest.gen.MutationFixtures.at;
import static io.restest.gen.MutationFixtures.bodied;
import static io.restest.gen.MutationFixtures.changes;
import static io.restest.gen.MutationFixtures.changesIn;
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class MutationsTest {

    private static final List<String> OPERATORS = List.of("dropRequired", "wrongLocation",
            "wrongType", "outsideABound", "breakAnEnumeration", "breakAPattern", "breakAFormat",
            "sendNull", "sendEmpty", "oversize", "wrongRoot", "emptyBody", "notJson",
            "wrongContentType", "beyondItsWidth");

    @Nested
    @DisplayName("leaving out what is required")
    class DropRequired {

        @Test
        @DisplayName("a required query parameter, header or cookie; never the path, never a header "
                + "the client writes itself, never an optional one")
        void required_parameters_are_left_out() {
            List<TestCase> changed = changes("dropRequired", FIND_PETS, FOUND);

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
        @DisplayName("a required property of the body, at any depth; never one the API only returns")
        void required_properties_are_left_out() {
            List<TestCase> changed = changes("dropRequired", ADD_PET, ADDED);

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
    @DisplayName("sending a required parameter somewhere else")
    class WrongLocation {

        @Test
        @DisplayName("to the query string, a header or a cookie other than its own, and never "
                + "where the operation declares something of that name")
        void a_required_parameter_is_moved() {
            List<TestCase> changed = changes("wrongLocation", FIND_PETS, FOUND);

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
    @DisplayName("sending a value of another kind")
    class WrongType {

        @Test
        @DisplayName("a word that is no whole number where a parameter is one; nothing where a "
                + "parameter is a word, since any text is a word")
        void a_word_for_a_number() {
            List<TestCase> changed = changes("wrongType", FIND_PETS, FOUND);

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
        @DisplayName("words that are not what a number or a yes-or-no parameter is declared to be, "
                + "and only those")
        void the_words_refused_by_what_is_declared() {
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
        @DisplayName("inside a body, any other kind the shape does not accept, but never null")
        void another_kind_inside_a_body() {
            List<TestCase> changed = changes("wrongType", ADD_PET, ADDED);

            assertThat(changed).isNotEmpty().allSatisfy(each -> {
                String path = each.mutation().orElseThrow().path();
                JsonValue sent = at(each, path);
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
        @DisplayName("a number with a fraction where a whole number is declared, a number written "
                + "as a word, lists of empty lists, the awkward values the run holds - and none of "
                + "the declared kind")
        void many_other_kinds() {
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
                        .ifPresent(each -> sent.add(at(each, "body.n")));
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
        @DisplayName("only the list called what the pushing strategy names lends its values, which "
                + "in a run is RESTest's own; a list somebody handed over lends nothing")
        void only_the_list_to_push_with_lends_its_values() throws Exception {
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
        @DisplayName("words that arrive as written: in a header none the client would trim, and "
                + "none that cannot travel in one; in no parameter one as long as an oversized word")
        void words_that_arrive_as_written() {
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
    @DisplayName("stepping one past a limit")
    class OutsideABound {

        @Test
        @DisplayName("one below the smallest number allowed, one above the largest")
        void numbers_one_past() {
            List<TestCase> changed = changes("outsideABound", FIND_PETS, FOUND);

            assertThat(changed).extracting(each -> each.mutation().orElseThrow().path())
                    .containsOnly("limit");
            assertThat(changed).extracting(each -> each.parameterValue("limit",
                            ParameterLocation.QUERY).orElseThrow().value())
                    .containsOnly(JsonValue.of(BigDecimal.ZERO), JsonValue.of(BigDecimal.valueOf(101)))
                    .contains(JsonValue.of(BigDecimal.ZERO), JsonValue.of(BigDecimal.valueOf(101)));
        }

        @Test
        @DisplayName("one character fewer than the fewest, one more than the most, and one item "
                + "more than a list may hold")
        void lengths_and_counts_one_past() {
            List<TestCase> changed = changes("outsideABound", ADD_PET, ADDED);

            assertThat(changed).extracting(each -> each.mutation().orElseThrow().path())
                    .containsOnly("body.name", "body.age", "body.tags");
            assertThat(changed).allSatisfy(each -> {
                String path = each.mutation().orElseThrow().path();
                JsonValue sent = at(each, path);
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
            assertThat(changed).extracting(each -> at(each, "body.name"))
                    .describedAs("thirty-one characters, one more than thirty")
                    .contains(JsonValue.of("Rex" + "x".repeat(28)));
        }
    }

    @Nested
    @DisplayName("stepping off a closed list, or against a spelling rule")
    class OffTheList {

        @Test
        @DisplayName("a word of the same kind that is not on the list")
        void off_the_list() {
            List<TestCase> changed = changes("breakAnEnumeration", FIND_PETS, FOUND);

            assertThat(changed).extracting(each -> each.parameterValue("status",
                            ParameterLocation.QUERY).orElseThrow().value())
                    .containsOnly(JsonValue.of("AVAILABLE"), JsonValue.of("availableX"))
                    .contains(JsonValue.of("AVAILABLE"), JsonValue.of("availableX"));
        }

        @Test
        @DisplayName("a word its pattern refuses, close to the one that was accepted")
        void against_the_pattern() {
            List<TestCase> changed = changes("breakAPattern", FIND_PETS, FOUND);

            assertThat(changed).isNotEmpty().allSatisfy(each -> {
                String sent = ((JsonValue.JsonString) each.parameterValue("code",
                        ParameterLocation.QUERY).orElseThrow().value()).value();
                assertThat(Pattern.compile("^[a-z]+$").matcher(sent).find()).isFalse();
                assertThat(each.mutation().orElseThrow().description())
                        .contains("which its pattern ^[a-z]+$ refuses");
            });
        }

        @Test
        @DisplayName("a long word is quoted cut between two characters, never inside an emoji")
        void quoted_whole_characters() {
            // Written as JSON, the quote and thirty-eight letters come first, so the fortieth
            // character, where the quote stops, is the emoji - two halves in a Java string.
            String word = "x".repeat(38) + "😀";
            Operation find = Operation.of(HttpMethod.GET, "/moods", List.of(
                            Parameter.of("mood", ParameterLocation.QUERY, true,
                                    new StringSchema(SchemaMetadata.none().withEnumeration(
                                            List.of(JsonValue.of(word))), Optional.empty(),
                                            Optional.empty(), Optional.empty(), Optional.empty()))))
                    .withId(OperationId.of("findMoods"));

            List<TestCase> changed = changesIn(find, accepted(find,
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
    }

    @Nested
    @DisplayName("sending nothing, or an empty value")
    class NothingAndEmpty {

        @Test
        @DisplayName("null only inside a body, and only where the shape does not allow it")
        void null_where_it_is_not_allowed() {
            List<TestCase> changed = changes("sendNull", ADD_PET, ADDED);

            assertThat(changed).extracting(each -> each.mutation().orElseThrow().path())
                    .contains("body.name", "body.tag", "body.owner.email")
                    .doesNotContain("body.nickname", "body.id");
            assertThat(changes("sendNull", FIND_PETS, FOUND))
                    .describedAs("outside a body, nothing can say null")
                    .isEmpty();
        }

        @Test
        @DisplayName("an empty value where the document forbids one, never in the path")
        void empty_where_it_is_forbidden() {
            assertThat(changes("sendEmpty", FIND_PETS, FOUND))
                    .extracting(each -> each.mutation().orElseThrow().path())
                    .describedAs("an empty word is not a number, not on status's list, and not "
                            + "something code's pattern accepts")
                    .containsOnly("limit", "status", "code");
            List<TestCase> inTheBody = changes("sendEmpty", ADD_PET, ADDED);
            assertThat(inTheBody).extracting(each -> each.mutation().orElseThrow().path())
                    .containsOnly("body.name", "body.owner", "body.owner.email");
            assertThat(inTheBody).allSatisfy(each -> assertThat(each.intent())
                    .isEqualTo(Intent.REFUSAL_EXPECTED));
        }

    }

    @Nested
    @DisplayName("sending far too much")
    class FarTooMuch {

        @Test
        @DisplayName("beyond a stated most, as a violation")
        void beyond_a_stated_most() {
            List<TestCase> changed = changes("oversize", ADD_PET, ADDED);

            assertThat(changed).extracting(each -> each.mutation().orElseThrow().path())
                    .containsOnly("body.name", "body.tags");
            assertThat(changed).allSatisfy(each -> {
                assertThat(each.intent()).isEqualTo(Intent.REFUSAL_EXPECTED);
                JsonValue sent = at(each, each.mutation().orElseThrow().path());
                if (sent instanceof JsonValue.JsonString word) {
                    assertThat(word.value()).hasSize(10_000).startsWith("Rex");
                } else {
                    assertThat(((JsonValue.JsonArray) sent).elements()).hasSize(1_000);
                }
            });
        }

        @Test
        @DisplayName("an oversized value is as long as the settings say")
        void as_long_as_the_settings_say() {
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
                        assertThat(((JsonValue.JsonString) at(changed, "body.name")).value())
                                .hasSize(40);
                        assertThat(changed.mutation().orElseThrow().description())
                                .contains("40 characters");
                    });
        }
    }

    @Nested
    @DisplayName("a word that only looks like its format")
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
        @DisplayName("an impossible date, an address with nothing after its dot, an identifier too "
                + "short: one of the format's near misses, in a parameter or in a body")
        void near_misses_of_the_format() {
            List<TestCase> changed = changesIn(book, booked, "breakAFormat");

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
                        ? at(each, mutation.path())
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
        @DisplayName("switched off with its own switch, the others carrying on")
        void switched_off_on_its_own() {
            Map<String, String> allButIt = new HashMap<>();
            allButIt.put("mutation.breakAFormat", "false");
            List<TestCase> changed = draw(Settings.from(allButIt).mutation(), book, booked);

            assertThat(changed).isNotEmpty().extracting(each -> each.mutation().orElseThrow()
                    .operator()).doesNotContain("breakAFormat");
        }
    }

    @Nested
    @DisplayName("the edges of a kind of number")
    class TheEdgesOfANumber {

        @Test
        @DisplayName("past what the kind of number its format names can hold, as a violation, in "
                + "a body or a parameter")
        void beyond_its_width() {
            List<TestCase> changed = changes("beyondItsWidth", ADD_READING, READ);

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
        @DisplayName("never a header the client writes its own value into, which no change would "
                + "reach")
        void never_a_header_the_client_writes_over() {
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
                assertThat(changesIn(upload, sent, operator.written()))
                        .extracting(each -> each.mutation().orElseThrow().location())
                        .describedAs(operator.written())
                        .doesNotContain(ParameterLocation.HEADER);
            }
        }

        @Test
        @DisplayName("not past a width where the document's own bound lets that number through")
        void not_where_the_document_lets_it_through() {
            NumberSchema unsigned = new NumberSchema(SchemaMetadata.none(), NumberKind.INTEGER,
                    Optional.empty(), Optional.empty(), Optional.of(new BigDecimal("4294967295")),
                    Optional.empty(), Optional.empty(), Optional.of("int32"));
            Operation addCount = Operation.of(HttpMethod.POST, "/count")
                    .withRequestBody(RequestBodyModel.json(unsigned, true))
                    .withId(OperationId.of("addCount"));

            assertThat(changesIn(addCount, bodied(addCount, JsonValue.of(12)), "beyondItsWidth"))
                    .isNotEmpty()
                    .extracting(each -> ((JsonValue.JsonNumber) each.body().orElseThrow().value())
                            .value())
                    .describedAs("not what the bound lets through, but the other side, and far "
                            + "past the bound itself")
                    .containsOnly(new BigDecimal("-2147483649"),
                            new BigDecimal("987654321".repeat(1_112).substring(0, 10_000)));
        }

        @Test
        @DisplayName("a body that is one number is a number like any other")
        void a_body_that_is_one_number() {
            Operation addCount = Operation.of(HttpMethod.POST, "/count")
                    .withRequestBody(RequestBodyModel.json(number(NumberKind.INTEGER, "int32"),
                            true))
                    .withId(OperationId.of("addCount"));

            assertThat(changesIn(addCount, bodied(addCount, JsonValue.of(12)), "beyondItsWidth"))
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
    @DisplayName("switching changes off, and what is never touched")
    class SwitchedOff {

        @Test
        @DisplayName("left as they are, the settings make changes that each expect a refusal")
        void by_default_each_expects_a_refusal() {
            assertThat(draw(MutationSettings.defaults(), ADD_PET, ADDED))
                    .isNotEmpty()
                    .allSatisfy(each -> assertThat(each.intent())
                            .isEqualTo(Intent.REFUSAL_EXPECTED));
        }

        @Test
        @DisplayName("with every change off nothing is changed at all")
        void every_change_off_changes_nothing() {
            MutationSettings off = MutationSettings.defaults().withNothingChanged();

            assertThat(draw(off, ADD_PET, ADDED)).isEmpty();
            assertThat(draw(off, FIND_PETS, FOUND)).isEmpty();
        }

        @Test
        @DisplayName("every kind of change, all on, and every one of them is different from what "
                + "was accepted and names it")
        void everything_on() {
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
        @DisplayName("a body sent as the fields of a web form is left alone")
        void a_form_is_left_alone() {
            AcceptedRequests.Accepted byForm = new AcceptedRequests.Accepted(
                    TestCase.of(ADD_PET_BY_FORM.id(), List.of(), new BodyValue(
                            "application/x-www-form-urlencoded", REX,
                            new ValueOrigin.Generated("random"))),
                    InteractionId.generate());

            assertThat(draw(EVERY_CHANGE, ADD_PET_BY_FORM, byForm)).isEmpty();
        }
    }

    @Nested
    @DisplayName("each kind of change: its switch, whether it is judged by the shape, its order")
    class EachKind {

        @Test
        @DisplayName("each kind is switched on by the setting of its own name and by no other, and "
                + "none is with mutation.violations off")
        void each_kind_has_its_own_switch() {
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
        @DisplayName("leaving a value out, an empty body, a body that is not JSON and one under "
                + "the wrong media type are the kinds not judged against the shape")
        void the_kinds_not_judged_by_the_shape() {
            assertThat(Arrays.stream(Mutations.Operator.values())
                            .filter(each -> !each.judgesTheShape())
                            .map(Mutations.Operator::written))
                    .containsExactlyInAnyOrder("dropRequired", "emptyBody", "notJson",
                            "wrongContentType");
        }

        @Test
        @DisplayName("the kinds keep their order, which the draw of a kind follows")
        void the_kinds_keep_their_order() {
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
