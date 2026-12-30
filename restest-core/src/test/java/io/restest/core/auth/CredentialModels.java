package io.restest.core.auth;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.json.JsonValue;
import io.restest.core.model.ApiModel;
import io.restest.core.model.BodyContent;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.Parameter;
import io.restest.core.model.ParameterLocation;
import io.restest.core.model.RequestBodyModel;
import io.restest.core.model.SecurityRequirement;
import io.restest.core.model.SecurityScheme;
import io.restest.core.schema.CanonicalSchema;
import io.restest.core.schema.ObjectSchema;
import io.restest.core.schema.SchemaMetadata;
import io.restest.core.schema.StringSchema;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

final class CredentialModels {

    static final String KEY = "Zk9-leakprobe-4f+q/Rw==";

    static final String PLAIN_PART_OF_KEY = "leakprobe";

    static final SecurityScheme.ApiKey IN_THE_HEADER =
            new SecurityScheme.ApiKey(ParameterLocation.HEADER, "api_key");

    private CredentialModels() {
    }

    static ApiModel petstore() {
        Parameter petId = Parameter.of("petId", ParameterLocation.PATH, true, StringSchema.of());
        return model(new LinkedHashMap<>(Map.of("api_key", IN_THE_HEADER)),
                Optional.empty(),
                get("getPetById", "/pet/{petId}", petId).withSecurity(requiring("api_key")),
                get("getInventory", "/store/inventory").withSecurity(requiring("api_key")),
                post("addPet", "/pet", StringSchema.of()).withSecurity(requiring("petstore_auth")),
                Operation.of(HttpMethod.DELETE, "/pet/{petId}", List.of(petId,
                                Parameter.of("api_key", ParameterLocation.HEADER, false,
                                        StringSchema.of())))
                        .withId(OperationId.of("deletePet"))
                        .withSecurity(requiring("petstore_auth")),
                get("listUsers", "/users"),
                get("health", "/health").withSecurity(SecurityRequirement.none()))
                .withSecurity(twoSchemesInOrder("api_key", IN_THE_HEADER,
                        "petstore_auth", new SecurityScheme.Other("oauth2")), Optional.empty());
    }

    static ApiModel twoSchemes() {
        return model(twoSchemesInOrder("key", IN_THE_HEADER,
                        "other", new SecurityScheme.ApiKey(ParameterLocation.QUERY, "token")),
                Optional.of(new SecurityRequirement(List.of(Set.of("other")))),
                get("listPets", "/pets"));
    }

    static ApiModel otherKinds() {
        return model(Map.of(
                        "bearer", new SecurityScheme.Http("bearer", Optional.empty()),
                        "basic", new SecurityScheme.Http("Basic", Optional.empty()),
                        "digest", new SecurityScheme.Http("digest", Optional.empty()),
                        "oauth", new SecurityScheme.Other("oauth2"),
                        "broken", new SecurityScheme.Unreadable("it names no header"),
                        "badName", new SecurityScheme.ApiKey(ParameterLocation.HEADER, "X Key"),
                        "owned", new SecurityScheme.ApiKey(ParameterLocation.HEADER,
                                "Content-Type")),
                Optional.empty(), get("listPets", "/pets"));
    }

    static ApiModel languageTool() {
        SchemaMetadata samples = SchemaMetadata.none()
                .withExamples(List.of(JsonValue.object(orderedMembers("word", "a", "apiKey", "x"))))
                .withDefault(JsonValue.object(orderedMembers("word", "b", "apiKey", "y")))
                .withEnumeration(List.of(JsonValue.of("unchanged")));
        ObjectSchema words = new ObjectSchema(samples, fields("word", "apiKey"),
                Set.of("word", "apiKey"), Optional.empty(), Optional.of(1), Optional.of(2));
        ObjectSchema check = ObjectSchema.of(fields("language", "apiKey"), Set.of("language"));
        Operation addWord = Operation.of(HttpMethod.POST, "/words/add")
                .withId(OperationId.of("addWord"))
                .withRequestBody(new RequestBodyModel(true, Map.of(ModelToFillIn.FORM,
                        new BodyContent(words, List.of(JsonValue.object(
                                orderedMembers("word", "c", "apiKey", "z"))))), Optional.empty()));
        Operation checkText = Operation.of(HttpMethod.POST, "/check")
                .withId(OperationId.of("check"))
                .withRequestBody(new RequestBodyModel(true,
                        Map.of(ModelToFillIn.FORM, BodyContent.of(check)), Optional.empty()));
        Operation wordsList = get("words", "/words",
                Parameter.of("username", ParameterLocation.QUERY, true, StringSchema.of()),
                Parameter.of("apiKey", ParameterLocation.QUERY, true, StringSchema.of()));
        return model(Map.of(), Optional.empty(), checkText, wordsList, addWord);
    }

    static CredentialPlan.Found gather(ApiModel model, AuthGiven... given) {
        return CredentialPlan.gather(List.of(given), model, false);
    }

    static List<Credential> credentialsOfAnAcceptedKey(CredentialPlan.Found found, String operation) {
        assertThat(found.refusals()).isEmpty();
        return found.plan().forOperation(OperationId.of(operation));
    }

    static ApiModel model(Map<String, SecurityScheme> schemes,
            Optional<SecurityRequirement> security, Operation... operations) {
        return ApiModel.of("t", "1", List.of(operations)).withSecurity(schemes, security);
    }

    static Operation get(String id, String path, Parameter... parameters) {
        return Operation.of(HttpMethod.GET, path, List.of(parameters)).withId(OperationId.of(id));
    }

    static Operation post(String id, String path, CanonicalSchema form) {
        return Operation.of(HttpMethod.POST, path).withId(OperationId.of(id))
                .withRequestBody(new RequestBodyModel(true,
                        Map.of(ModelToFillIn.FORM, BodyContent.of(form)), Optional.empty()));
    }

    static SecurityRequirement requiring(String scheme) {
        return new SecurityRequirement(List.of(Set.of(scheme)));
    }

    static Map<String, SecurityScheme> twoSchemesInOrder(String first, SecurityScheme one,
            String second, SecurityScheme other) {
        Map<String, SecurityScheme> schemes = new LinkedHashMap<>();
        schemes.put(first, one);
        schemes.put(second, other);
        return schemes;
    }

    static Map<String, CanonicalSchema> fields(String... names) {
        Map<String, CanonicalSchema> fields = new LinkedHashMap<>();
        for (String name : names) {
            fields.put(name, StringSchema.of());
        }
        return fields;
    }

    private static Map<String, JsonValue> orderedMembers(String first, String one, String second,
            String other) {
        Map<String, JsonValue> members = new LinkedHashMap<>();
        members.put(first, JsonValue.of(one));
        members.put(second, JsonValue.of(other));
        return members;
    }
}
