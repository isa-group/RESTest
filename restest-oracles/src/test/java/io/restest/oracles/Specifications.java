package io.restest.oracles;

import io.restest.core.model.ApiModel;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import io.restest.core.model.Parameter;
import io.restest.core.model.ParameterLocation;
import io.restest.core.model.ResponseModel;
import io.restest.core.schema.AnySchema;
import io.restest.core.schema.NumberKind;
import io.restest.core.schema.NumberSchema;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;

final class Specifications {

    private Specifications() {
    }

    static ApiModel pets() {
        Operation listPets = Operation.of(HttpMethod.GET, "/pets")
                .withResponses(List.of(ResponseModel.json("200", AnySchema.of())));
        Operation onePet = Operation.of(HttpMethod.GET, "/pets/{petId}",
                        List.of(Parameter.of("petId", ParameterLocation.PATH, true,
                                NumberSchema.of(NumberKind.INTEGER))))
                .withResponses(List.of(
                        ResponseModel.json("200", AnySchema.of()),
                        new ResponseModel("default", Map.of("Application/JSON", AnySchema.of()),
                                Map.of(), Optional.empty())));
        Operation kinds = Operation.of(HttpMethod.GET, "/kinds")
                .withResponses(List.of(ResponseModel.json("2xx", AnySchema.of())));
        Operation raw = Operation.of(HttpMethod.GET, "/raw")
                .withResponses(List.of(new ResponseModel("200",
                        Map.of("text/plain", AnySchema.of()), Map.of(), Optional.empty())));
        Operation unsaid = Operation.of(HttpMethod.GET, "/unsaid")
                .withResponses(List.of(ResponseModel.json("200", AnySchema.of())));
        Operation noReply = Operation.of(HttpMethod.GET, "/noreply")
                .withResponses(List.of(ResponseModel.empty("200")));
        Operation onlyXml = Operation.of(HttpMethod.GET, "/onlyxml")
                .withResponses(List.of(new ResponseModel("200",
                        Map.of("application/xml", AnySchema.of()), Map.of(), Optional.empty())));
        Operation dangling = Operation.of(HttpMethod.GET, "/dangling")
                .withResponses(List.of(ResponseModel.json("200", AnySchema.of())));
        Operation charsetKey = Operation.of(HttpMethod.GET, "/charsetkey")
                .withResponses(List.of(ResponseModel.json("200", AnySchema.of())));
        Operation byReference = Operation.of(HttpMethod.GET, "/byreference")
                .withResponses(List.of(ResponseModel.json("200", AnySchema.of())));
        Operation byChain = Operation.of(HttpMethod.GET, "/bychain")
                .withResponses(List.of(ResponseModel.json("200", AnySchema.of())));
        Operation elsewhere = Operation.of(HttpMethod.GET, "/elsewhere")
                .withResponses(List.of(ResponseModel.json("200", AnySchema.of())));
        Operation seen = Operation.of(HttpMethod.GET, "/seen")
                .withResponses(List.of(ResponseModel.json("200", AnySchema.of())));
        Operation label = Operation.of(HttpMethod.GET, "/label")
                .withResponses(List.of(ResponseModel.json("200", AnySchema.of())));
        Operation strayEscape = Operation.of(HttpMethod.GET, "/strayescape")
                .withResponses(List.of(ResponseModel.json("200", AnySchema.of())));
        Operation encodedReference = Operation.of(HttpMethod.GET, "/encodedref")
                .withResponses(List.of(ResponseModel.json("200", AnySchema.of())));
        Operation cycle = Operation.of(HttpMethod.GET, "/cycle")
                .withResponses(List.of(ResponseModel.json("200", AnySchema.of())));
        Operation nowhere = Operation.of(HttpMethod.GET, "/nowhere")
                .withResponses(List.of(ResponseModel.json("200", AnySchema.of())));
        Operation unsaidText = Operation.of(HttpMethod.GET, "/unsaidtext")
                .withResponses(List.of(new ResponseModel("200",
                        Map.of("text/plain", AnySchema.of()), Map.of(), Optional.empty())));
        Operation badPattern = Operation.of(HttpMethod.GET, "/badpattern")
                .withResponses(List.of(ResponseModel.json("200", AnySchema.of())));
        Operation problem = Operation.of(HttpMethod.GET, "/problem")
                .withResponses(List.of(new ResponseModel("200",
                        Map.of("application/problem+json; charset=utf-8", AnySchema.of()),
                        Map.of(), Optional.empty())));

        return ApiModel.of("Pets", "1.0.0", List.of(listPets, onePet, kinds, raw, unsaid, noReply,
                        onlyXml, dangling, charsetKey, byReference, byChain, elsewhere, seen,
                        label, strayEscape, encodedReference, cycle, nowhere, unsaidText,
                        badPattern, problem))
                .withDocument(read("/pets-3.0.json"));
    }

    static ApiModel settings31() {
        Operation settings = Operation.of(HttpMethod.GET, "/settings")
                .withResponses(List.of(ResponseModel.json("200", AnySchema.of())));
        return ApiModel.of("Settings", "1.0.0", List.of(settings))
                .withDocument(read("/settings-3.1.json"));
    }

    static ApiModel kinds30() {
        Operation kinds = Operation.of(HttpMethod.GET, "/kinds")
                .withResponses(List.of(ResponseModel.json("200", AnySchema.of())));
        return ApiModel.of("Kinds", "1.0.0", List.of(kinds))
                .withDocument(read("/kinds-3.0.json"));
    }

    static ApiModel kinds31() {
        Operation kinds = Operation.of(HttpMethod.GET, "/kinds")
                .withResponses(List.of(ResponseModel.json("200", AnySchema.of())));
        return ApiModel.of("Kinds", "1.0.0", List.of(kinds))
                .withDocument(read("/kinds-3.1.json"));
    }

    static ApiModel choices31() {
        List<Operation> operations = new java.util.ArrayList<>();
        for (String path : List.of("/pet", "/either", "/plan", "/me", "/usage", "/registry",
                "/tuple")) {
            operations.add(Operation.of(HttpMethod.GET, path)
                    .withResponses(List.of(ResponseModel.json("200", AnySchema.of()))));
        }
        return ApiModel.of("Choices", "1.0.0", operations)
                .withDocument(read("/choices-3.1.json"));
    }

    static ApiModel users(String version) {
        Operation oneUser = Operation.of(HttpMethod.GET, "/users/me")
                .withResponses(List.of(ResponseModel.json("200", AnySchema.of())));
        return ApiModel.of("Users", "1.0.0", List.of(oneUser))
                .withDocument(read("/users-" + version + ".json"));
    }

    static ApiModel petsWithoutItsDocument() {
        ApiModel withDocument = pets();
        return ApiModel.of(withDocument.title(), withDocument.version(), withDocument.operations());
    }

    static String read(String resource) {
        try (InputStream file = Specifications.class.getResourceAsStream(resource)) {
            if (file == null) {
                throw new IllegalStateException("the fixture " + resource + " is missing");
            }
            return new String(file.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
