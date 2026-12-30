package io.restest.gen;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.execution.BodyValue;
import io.restest.core.execution.InteractionId;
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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SplittableRandom;

final class MutationFixtures {

    private MutationFixtures() {
    }

    static final int DRAWS = 200;

    static final MutationSettings EVERY_CHANGE = MutationSettings.defaults();

    static final List<JsonValue> AWKWARD = carried();

    static final NumberSchema LIMIT = new NumberSchema(SchemaMetadata.none(),
            NumberKind.INTEGER, Optional.of(BigDecimal.ONE), Optional.empty(),
            Optional.of(BigDecimal.valueOf(100)), Optional.empty(), Optional.empty(),
            Optional.empty());

    static final StringSchema STATUS = new StringSchema(SchemaMetadata.none()
            .withEnumeration(List.of(JsonValue.of("available"), JsonValue.of("sold"))),
            Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());

    static final StringSchema CODE = new StringSchema(SchemaMetadata.none(),
            Optional.empty(), Optional.empty(), Optional.of("^[a-z]+$"), Optional.empty());

    static final Operation FIND_PETS = Operation.of(HttpMethod.GET, "/owners/{ownerId}/pets",
                    List.of(Parameter.of("ownerId", ParameterLocation.PATH, true,
                                    NumberSchema.of(NumberKind.INTEGER)),
                            Parameter.of("limit", ParameterLocation.QUERY, true, LIMIT),
                            Parameter.of("status", ParameterLocation.QUERY, true, STATUS),
                            Parameter.of("code", ParameterLocation.QUERY, false, CODE),
                            Parameter.of("q", ParameterLocation.QUERY, true, StringSchema.of()),
                            Parameter.of("page size", ParameterLocation.QUERY, true,
                                    StringSchema.of()),
                            Parameter.of("X-Trace", ParameterLocation.HEADER, true,
                                    StringSchema.of()),
                            Parameter.of("Accept", ParameterLocation.HEADER, true,
                                    StringSchema.of()),
                            Parameter.of("session", ParameterLocation.COOKIE, true,
                                    StringSchema.of()),
                            Parameter.of("limit", ParameterLocation.COOKIE, false,
                                    StringSchema.of())))
            .withId(OperationId.of("findPets"));

    static final ObjectSchema PET = new ObjectSchema(SchemaMetadata.none(), properties(
            "name", new StringSchema(SchemaMetadata.none(), Optional.of(1), Optional.of(30),
                    Optional.empty(), Optional.empty()),
            "tag", StringSchema.of(),
            "age", new NumberSchema(SchemaMetadata.none(), NumberKind.INTEGER,
                    Optional.of(BigDecimal.ZERO), Optional.empty(), Optional.empty(),
                    Optional.empty(), Optional.empty(), Optional.empty()),
            "tags", new ArraySchema(SchemaMetadata.none(), StringSchema.of(), Optional.empty(),
                    Optional.of(5), false),
            "owner", ObjectSchema.of(Map.of("email", new StringSchema(SchemaMetadata.none(),
                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.of("email"))),
                    Set.of("email")),
            "nickname", new StringSchema(SchemaMetadata.none().withNullable(true),
                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty()),
            "id", new NumberSchema(SchemaMetadata.none().withAccess(SchemaMetadata.Access.READ_ONLY),
                    NumberKind.INTEGER, Optional.empty(), Optional.empty(), Optional.empty(),
                    Optional.empty(), Optional.empty(), Optional.empty())),
            Set.of("name", "owner", "id"), Optional.empty(), Optional.empty(), Optional.empty());

    static final Operation ADD_PET = Operation.of(HttpMethod.POST, "/pets")
            .withRequestBody(RequestBodyModel.json(PET, true))
            .withId(OperationId.of("addPet"));

    static final Operation ADD_PET_BY_FORM = Operation.of(HttpMethod.POST, "/pets/form")
            .withRequestBody(RequestBodyModel.ofShapes(true,
                    Map.of("application/x-www-form-urlencoded", PET)))
            .withId(OperationId.of("addPetByForm"));

    static final ObjectSchema READING = ObjectSchema.of(properties(
            "count", number(NumberKind.INTEGER, "int32"),
            "total", number(NumberKind.INTEGER, null),
            "ratio", number(NumberKind.NUMBER, "double"),
            "weight", number(NumberKind.NUMBER, "float"),
            "level", new NumberSchema(SchemaMetadata.none(), NumberKind.INTEGER, Optional.empty(),
                    Optional.empty(), Optional.of(BigDecimal.TEN), Optional.empty(),
                    Optional.empty(), Optional.of("int32")),
            "grade", new NumberSchema(SchemaMetadata.none().withEnumeration(List.of(
                    JsonValue.of(1), JsonValue.of(2))), NumberKind.INTEGER, Optional.empty(),
                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                    Optional.empty()),
            "step", new NumberSchema(SchemaMetadata.none(), NumberKind.INTEGER, Optional.empty(),
                    Optional.empty(), Optional.empty(), Optional.empty(),
                    Optional.of(BigDecimal.valueOf(5)), Optional.empty()),
            "byte", number(NumberKind.INTEGER, "uint8")), Set.of("count"));

    static final Operation ADD_READING = Operation.of(HttpMethod.POST, "/readings",
                    List.of(Parameter.of("since", ParameterLocation.QUERY, true,
                            number(NumberKind.INTEGER, "int64"))))
            .withRequestBody(RequestBodyModel.json(READING, false))
            .withId(OperationId.of("addReading"));

    static final ApiModel API = ApiModel.of("Pets", "1.0",
            List.of(FIND_PETS, ADD_PET, ADD_PET_BY_FORM, ADD_READING));

    static final AcceptedRequests.Accepted FOUND = new AcceptedRequests.Accepted(
            TestCase.of(FIND_PETS.id(), List.of(
                    value("ownerId", ParameterLocation.PATH, JsonValue.of(7)),
                    value("limit", ParameterLocation.QUERY, JsonValue.of(10)),
                    value("status", ParameterLocation.QUERY, JsonValue.of("available")),
                    value("code", ParameterLocation.QUERY, JsonValue.of("abc")),
                    value("q", ParameterLocation.QUERY, JsonValue.of("rex")),
                    value("page size", ParameterLocation.QUERY, JsonValue.of("20")),
                    value("X-Trace", ParameterLocation.HEADER, JsonValue.of("t-1")),
                    value("Accept", ParameterLocation.HEADER, JsonValue.of("application/json")),
                    value("session", ParameterLocation.COOKIE, JsonValue.of("s-1")))),
            InteractionId.generate());

    static final JsonValue REX = JsonValue.object(members(
            "name", JsonValue.of("Rex"),
            "tag", JsonValue.of("dog"),
            "age", JsonValue.of(3),
            "tags", JsonValue.array(JsonValue.of("a"), JsonValue.of("b")),
            "owner", JsonValue.object(Map.of("email", JsonValue.of("ann@example.org"))),
            "nickname", JsonValue.of("R"),
            "id", JsonValue.of(9)));

    static final AcceptedRequests.Accepted ADDED = new AcceptedRequests.Accepted(
            TestCase.of(ADD_PET.id(), List.of(), new BodyValue("application/json", REX,
                    new ValueOrigin.Generated("random"))),
            InteractionId.generate());

    static final AcceptedRequests.Accepted READ = new AcceptedRequests.Accepted(
            TestCase.of(ADD_READING.id(), List.of(value("since", ParameterLocation.QUERY,
                            JsonValue.of(100))),
                    new BodyValue("application/json", JsonValue.object(members(
                            "count", JsonValue.of(3), "total", JsonValue.of(40),
                            "ratio", JsonValue.of(new BigDecimal("0.5")),
                            "weight", JsonValue.of(new BigDecimal("1.5")),
                            "level", JsonValue.of(4), "grade", JsonValue.of(2),
                            "step", JsonValue.of(10), "byte", JsonValue.of(7))),
                            new ValueOrigin.Generated("random"))),
            InteractionId.generate());


    static AcceptedRequests.Accepted bodied(Operation operation, JsonValue body) {
        return new AcceptedRequests.Accepted(TestCase.of(operation.id(), List.of(),
                new BodyValue("application/json", body, new ValueOrigin.Generated("random"))),
                InteractionId.generate());
    }

    static NumberSchema number(NumberKind kind, String format) {
        return new NumberSchema(SchemaMetadata.none(), kind, Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.ofNullable(format));
    }

    static AcceptedRequests.Accepted accepted(Operation operation,
            ParameterValue... values) {
        return new AcceptedRequests.Accepted(TestCase.of(operation.id(), List.of(values)),
                InteractionId.generate());
    }

    static List<TestCase> changesIn(Operation operation,
            AcceptedRequests.Accepted accepted, String operator) {
        ApiModel api = ApiModel.of("One", "1.0", List.of(operation));
        List<TestCase> changed = new ArrayList<>();
        for (long seed = 0; seed < 40; seed++) {
            new Mutations(api, Settings.from(onlyTheSwitch(operator)).mutation(),
                    GenerationSettings.defaults(), new SplittableRandom(seed),
                            AWKWARD).changeOneThingIn(operation, accepted).ifPresent(changed::add);
        }
        return changed;
    }

    static List<TestCase> changes(String operator, Operation operation,
            AcceptedRequests.Accepted accepted) {
        List<TestCase> changed = draw(Settings.from(onlyTheSwitch(operator)).mutation(), operation,
                accepted);
        assertThat(changed).allSatisfy(each -> assertThat(each.mutation().orElseThrow()
                .operator()).isEqualTo(operator));
        return changed;
    }

    static List<TestCase> draw(MutationSettings settings, Operation operation,
            AcceptedRequests.Accepted accepted) {
        List<TestCase> changed = new ArrayList<>();
        for (long seed = 0; seed < DRAWS; seed++) {
            new Mutations(API, settings, GenerationSettings.defaults(), new SplittableRandom(seed),
                            AWKWARD).changeOneThingIn(operation, accepted).ifPresent(changed::add);
        }
        return changed;
    }

    static Map<String, String> onlyTheSwitch(String operator) {
        Map<String, String> given = new HashMap<>(Map.of("mutation.violations", "true"));
        for (Mutations.Operator each : Mutations.Operator.values()) {
            given.put("mutation." + each.written(), String.valueOf(each.written().equals(operator)));
        }
        return given;
    }

    static JsonValue at(TestCase testCase, String path) {
        JsonValue here = testCase.body().orElseThrow().value();
        for (String segment : path.substring("body.".length()).split("\\.")) {
            boolean element = segment.endsWith("[]");
            String name = element ? segment.substring(0, segment.length() - 2) : segment;
            here = ((JsonValue.JsonObject) here).members().get(name);
            if (element) {
                // Whichever element was changed is the one that differs from what was accepted,
                // or any of them if the list itself was replaced.
                JsonValue.JsonArray list = (JsonValue.JsonArray) here;
                JsonValue.JsonArray was = (JsonValue.JsonArray) ((JsonValue.JsonObject)
                        ADDED.testCase().body().orElseThrow().value()).members().get(name);
                JsonValue differing = list.elements().get(0);
                for (int at = 0; at < list.elements().size(); at++) {
                    if (!list.elements().get(at).equals(was.elements().get(at))) {
                        differing = list.elements().get(at);
                    }
                }
                here = differing;
            }
        }
        return here;
    }

    static List<JsonValue> carried() {
        try {
            return Mutations.awkwardValuesIn(List.of(Dictionaries.shipped()));
        } catch (java.io.IOException cannotRead) {
            throw new java.io.UncheckedIOException(cannotRead);
        }
    }

    static ParameterValue value(String name, ParameterLocation location, JsonValue value) {
        return ParameterValue.of(name, location, value, new ValueOrigin.Generated("random"));
    }

    static Map<String, CanonicalSchema> properties(Object... pairs) {
        Map<String, CanonicalSchema> built = new LinkedHashMap<>();
        for (int at = 0; at < pairs.length; at += 2) {
            built.put((String) pairs[at], (CanonicalSchema) pairs[at + 1]);
        }
        return built;
    }

    static Map<String, JsonValue> members(Object... pairs) {
        Map<String, JsonValue> built = new LinkedHashMap<>();
        for (int at = 0; at < pairs.length; at += 2) {
            built.put((String) pairs[at], (JsonValue) pairs[at + 1]);
        }
        return built;
    }
}
