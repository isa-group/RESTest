package io.restest.spec;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.json.JsonValue;
import io.restest.core.model.ApiModel;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.Parameter;
import io.restest.core.model.ParameterLocation;
import io.restest.core.model.RequestBodyModel;
import io.restest.core.model.SpecificationIssue;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.examples.Example;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.Parameter.StyleEnum;
import io.swagger.v3.oas.models.parameters.RequestBody;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import java.util.List;
import org.junit.jupiter.api.Test;

class OperationConverterTest {

    @Test
    void an_operations_parameter_overrides_a_path_level_one_of_the_same_name_and_location() {
        Schema<Object> pathLevelSchema = new Schema<>();
        pathLevelSchema.setType("string");
        io.swagger.v3.oas.models.parameters.Parameter pathLevel =
                new io.swagger.v3.oas.models.parameters.Parameter()
                        .name("id").in("query").schema(pathLevelSchema);

        Schema<Object> operationLevelSchema = new Schema<>();
        operationLevelSchema.setType("integer");
        io.swagger.v3.oas.models.parameters.Parameter operationLevel =
                new io.swagger.v3.oas.models.parameters.Parameter()
                        .name("id").in("query").schema(operationLevelSchema);

        PathItem pathItem = new PathItem().parameters(List.of(pathLevel));
        pathItem.setGet(new io.swagger.v3.oas.models.Operation()
                .operationId("getWidget").parameters(List.of(operationLevel)));

        OpenAPI api = apiWithPath("/widgets", pathItem);

        Operation operation = onlyOperation(api);

        assertThat(operation.parameters()).hasSize(1);
        Parameter parameter = operation.parameter("id", ParameterLocation.QUERY).orElseThrow();
        assertThat(parameter.schema()).isEqualTo(io.restest.core.schema.NumberSchema.of(
                io.restest.core.schema.NumberKind.INTEGER));
    }

    @Test
    void a_duplicate_parameter_skips_only_its_operation() {
        io.swagger.v3.oas.models.parameters.Parameter first =
                new io.swagger.v3.oas.models.parameters.Parameter()
                        .name("id").in("query").schema(new Schema<>().type("string"));
        io.swagger.v3.oas.models.parameters.Parameter second =
                new io.swagger.v3.oas.models.parameters.Parameter()
                        .name("id").in("query").schema(new Schema<>().type("string"));

        PathItem pathItem = new PathItem();
        pathItem.setGet(new io.swagger.v3.oas.models.Operation()
                .operationId("getWidget").parameters(List.of(first, second)));

        OpenAPI api = apiWithPath("/widgets", pathItem);
        OperationConverter.Result result = OperationConverter.convert(api, java.util.Map.of());

        assertThat(result.operations()).isEmpty();
        assertThat(result.issues()).hasSize(1);
        SpecificationIssue issue = result.issues().get(0);
        assertThat(issue.skipsAnOperation()).isTrue();
        assertThat(issue.operation()).contains(OperationId.of("getWidget"));
    }

    @Test
    void an_unfillable_template_skips_the_operation() {
        PathItem pathItem = new PathItem();
        pathItem.setGet(new io.swagger.v3.oas.models.Operation().operationId("getWidget"));

        OpenAPI api = apiWithPath("/widgets/{widgetId}", pathItem);
        OperationConverter.Result result = OperationConverter.convert(api, java.util.Map.of());

        assertThat(result.operations()).isEmpty();
        assertThat(result.issues()).hasSize(1);
        assertThat(result.issues().get(0).skipsAnOperation()).isTrue();
    }

    @Test
    void a_required_body_with_no_media_type_skips_the_operation() {
        PathItem pathItem = new PathItem();
        pathItem.setPost(new io.swagger.v3.oas.models.Operation().operationId("createWidget")
                .requestBody(new RequestBody().required(true)));

        OpenAPI api = apiWithPath("/widgets", pathItem);
        OperationConverter.Result result = OperationConverter.convert(api, java.util.Map.of());

        assertThat(result.operations()).isEmpty();
        assertThat(result.issues()).hasSize(1);
        assertThat(result.issues().get(0).skipsAnOperation()).isTrue();
    }

    @Test
    void a_repeated_operation_id_keeps_both_operations_and_renames_the_second() {
        PathItem widgets = new PathItem();
        widgets.setGet(new io.swagger.v3.oas.models.Operation().operationId("list"));
        PathItem gadgets = new PathItem();
        gadgets.setGet(new io.swagger.v3.oas.models.Operation().operationId("list"));

        OperationConverter.Result result = OperationConverter.convert(
                apiWithPaths("/widgets", widgets, "/gadgets", gadgets), java.util.Map.of());

        assertThat(result.operations()).extracting(Operation::id)
                .containsExactly(OperationId.of("list"), OperationId.of("GET /gadgets"));
        assertThat(result.issues()).singleElement().satisfies(issue -> {
            assertThat(issue.effect()).isEqualTo(SpecificationIssue.Effect.RENAMED);
            assertThat(issue.operation()).contains(OperationId.of("GET /gadgets"));
            assertThat(issue.location()).isEqualTo("paths./gadgets.get");
            assertThat(issue.message()).isEqualTo(
                    "another operation is already called 'list'; renamed 'GET /gadgets' to stay "
                            + "unique");
        });
        assertThat(modelOf(result).readInPart(OperationId.of("GET /gadgets")))
                .describedAs("nothing about the renamed operation was set aside")
                .isFalse();
    }

    @Test
    void what_could_not_be_read_is_said_of_the_renamed_operation() {
        PathItem widgets = new PathItem();
        widgets.setGet(new io.swagger.v3.oas.models.Operation().operationId("list"));
        PathItem gadgets = new PathItem();
        gadgets.setGet(new io.swagger.v3.oas.models.Operation().operationId("list")
                .responses(new ApiResponses().addApiResponse("404",
                        new ApiResponse().$ref("#/components/responses/NoSuchThing"))));

        OperationConverter.Result result = OperationConverter.convert(
                apiWithPaths("/widgets", widgets, "/gadgets", gadgets), java.util.Map.of());

        assertThat(result.issues())
                .filteredOn(issue -> issue.effect() == SpecificationIssue.Effect.DEGRADED)
                .singleElement()
                .satisfies(issue -> assertThat(issue.operation())
                        .contains(OperationId.of("GET /gadgets")));
        ApiModel model = modelOf(result);
        assertThat(model.readInPart(OperationId.of("GET /gadgets"))).isTrue();
        assertThat(model.readInPart(OperationId.of("list"))).isFalse();
    }

    @Test
    void an_unreadable_repeat_is_skipped_under_a_name_of_its_own() {
        PathItem widgets = new PathItem();
        widgets.setGet(new io.swagger.v3.oas.models.Operation().operationId("get"));
        PathItem gadget = new PathItem();
        gadget.setGet(new io.swagger.v3.oas.models.Operation().operationId("get"));

        OperationConverter.Result result = OperationConverter.convert(
                apiWithPaths("/widgets", widgets, "/gadgets/{gadgetId}", gadget),
                java.util.Map.of());

        assertThat(result.operations()).extracting(Operation::id)
                .containsExactly(OperationId.of("get"));
        assertThat(modelOf(result).unreadableOperations()).singleElement()
                .satisfies(issue -> assertThat(issue.operation())
                        .contains(OperationId.of("GET /gadgets/{gadgetId}")));
    }

    @Test
    void the_first_operation_keeps_a_shared_operation_id_even_when_it_cannot_be_read() {
        PathItem widget = new PathItem();
        widget.setGet(new io.swagger.v3.oas.models.Operation().operationId("list")
                .responses(new ApiResponses().addApiResponse("404",
                        new ApiResponse().$ref("#/components/responses/NoSuchThing"))));
        PathItem gadgets = new PathItem();
        gadgets.setGet(new io.swagger.v3.oas.models.Operation().operationId("list"));

        OperationConverter.Result result = OperationConverter.convert(
                apiWithPaths("/widgets/{widgetId}", widget, "/gadgets", gadgets),
                java.util.Map.of());

        assertThat(result.operations()).extracting(Operation::id)
                .containsExactly(OperationId.of("GET /gadgets"));
        assertThat(result.issues())
                .filteredOn(issue -> issue.effect() == SpecificationIssue.Effect.DEGRADED)
                .singleElement()
                .satisfies(issue -> assertThat(issue.operation()).contains(OperationId.of("list")));
        ApiModel model = modelOf(result);
        assertThat(model.unreadableOperations()).singleElement()
                .satisfies(issue -> assertThat(issue.operation()).contains(OperationId.of("list")));
        assertThat(model.readInPart(OperationId.of("GET /gadgets"))).isFalse();
    }

    @Test
    void a_method_and_path_taken_as_an_operation_id_is_numbered() {
        PathItem widgets = new PathItem();
        widgets.setGet(new io.swagger.v3.oas.models.Operation().operationId("GET /gadgets"));
        PathItem gadgets = new PathItem();
        gadgets.setGet(new io.swagger.v3.oas.models.Operation());

        OperationConverter.Result result = OperationConverter.convert(
                apiWithPaths("/widgets", widgets, "/gadgets", gadgets), java.util.Map.of());

        assertThat(result.operations()).extracting(Operation::id)
                .containsExactly(OperationId.of("GET /gadgets"),
                        OperationId.of("GET /gadgets (2)"));
        assertThat(result.issues()).singleElement().satisfies(issue -> {
            assertThat(issue.effect()).isEqualTo(SpecificationIssue.Effect.RENAMED);
            assertThat(issue.message()).isEqualTo("another operation is already called "
                    + "'GET /gadgets'; renamed 'GET /gadgets (2)' to stay unique");
        });
    }

    private static ApiModel modelOf(OperationConverter.Result result) {
        return ApiModel.of("Things", "1.0", result.operations()).withIssues(result.issues());
    }

    @Test
    void a_content_serialised_parameter_carries_its_media_type() {
        Schema<Object> filterSchema = new Schema<>();
        filterSchema.setType("object");
        MediaType mediaType = new MediaType().schema(filterSchema);
        Content content = new Content();
        content.addMediaType("application/json", mediaType);
        io.swagger.v3.oas.models.parameters.Parameter parameter =
                new io.swagger.v3.oas.models.parameters.Parameter()
                        .name("filter").in("query").content(content);

        PathItem pathItem = new PathItem();
        pathItem.setGet(new io.swagger.v3.oas.models.Operation()
                .operationId("search").parameters(List.of(parameter)));

        Operation operation = onlyOperation(apiWithPath("/widgets", pathItem));

        Parameter converted = operation.parameter("filter", ParameterLocation.QUERY).orElseThrow();
        assertThat(converted.isContentSerialised()).isTrue();
        assertThat(converted.mediaType()).contains("application/json");
    }

    @Test
    void a_declared_style_is_translated_to_its_parameter_style() {
        io.swagger.v3.oas.models.parameters.Parameter parameter =
                new io.swagger.v3.oas.models.parameters.Parameter()
                        .name("tags").in("query").schema(new Schema<>().type("string"))
                        .style(StyleEnum.PIPEDELIMITED);

        PathItem pathItem = new PathItem();
        pathItem.setGet(new io.swagger.v3.oas.models.Operation()
                .operationId("list").parameters(List.of(parameter)));

        Operation operation = onlyOperation(apiWithPath("/widgets", pathItem));

        assertThat(operation.parameter("tags", ParameterLocation.QUERY).orElseThrow().style())
                .isEqualTo(io.restest.core.model.ParameterStyle.PIPE_DELIMITED);
    }

    @Test
    void every_style_is_spelled_back_the_way_the_document_wrote_it() {
        for (StyleEnum declared : StyleEnum.values()) {
            io.swagger.v3.oas.models.parameters.Parameter parameter =
                    new io.swagger.v3.oas.models.parameters.Parameter()
                            .name("tags").in("query").style(declared)
                            .schema(new Schema<>().type("string"));
            PathItem pathItem = new PathItem();
            pathItem.setGet(new io.swagger.v3.oas.models.Operation()
                    .operationId("list").parameters(List.of(parameter)));

            Operation operation = onlyOperation(apiWithPath("/widgets", pathItem));

            assertThat(operation.parameter("tags", ParameterLocation.QUERY).orElseThrow().style()
                    .written())
                    .describedAs("the style a document writes as '%s'", declared)
                    .isEqualTo(declared.toString());
        }
    }

    @Test
    void every_location_is_spelled_back_the_way_the_document_wrote_it() {
        for (String in : List.of("path", "query", "header", "cookie")) {
            io.swagger.v3.oas.models.parameters.Parameter parameter =
                    new io.swagger.v3.oas.models.parameters.Parameter()
                            .name("tag").in(in).required(true)
                            .schema(new Schema<>().type("string"));
            PathItem pathItem = new PathItem();
            pathItem.setGet(new io.swagger.v3.oas.models.Operation()
                    .operationId("list").parameters(List.of(parameter)));

            // A gap in the path is only filled from the path, so it is there only for that one.
            Operation operation = onlyOperation(
                    apiWithPath(in.equals("path") ? "/widgets/{tag}" : "/widgets", pathItem));

            assertThat(operation.parameters())
                    .describedAs("the parameter a document puts in '%s'", in)
                    .filteredOn(declared -> declared.name().equals("tag"))
                    .singleElement()
                    .satisfies(declared -> assertThat(declared.location().written()).isEqualTo(in));
        }
    }

    @Test
    void no_declared_style_falls_back_to_the_locations_default() {
        io.swagger.v3.oas.models.parameters.Parameter parameter =
                new io.swagger.v3.oas.models.parameters.Parameter()
                        .name("tags").in("query").schema(new Schema<>().type("string"));

        PathItem pathItem = new PathItem();
        pathItem.setGet(new io.swagger.v3.oas.models.Operation()
                .operationId("list").parameters(List.of(parameter)));

        Operation operation = onlyOperation(apiWithPath("/widgets", pathItem));

        assertThat(operation.parameter("tags", ParameterLocation.QUERY).orElseThrow().style())
                .isEqualTo(io.restest.core.model.ParameterStyle.defaultFor(ParameterLocation.QUERY));
    }

    @Test
    void an_unforeseen_failure_skips_one_operation_and_blames_the_tool() {
        Paths paths = new Paths();
        paths.addPathItem("/fine", new PathItem().get(new io.swagger.v3.oas.models.Operation()
                .operationId("fine")));
        paths.addPathItem("/broken", new PathItem().get(new io.swagger.v3.oas.models.Operation()
                .operationId("broken")
                .addParametersItem(new io.swagger.v3.oas.models.parameters.Parameter()
                        .name("q").in("query").schema(new ExplodesWhenRead()))));
        paths.addPathItem("/alsoFine", new PathItem().get(new io.swagger.v3.oas.models.Operation()
                .operationId("alsoFine")));

        OperationConverter.Result result = OperationConverter.convert(
                new OpenAPI().paths(paths), java.util.Map.of());

        // One operation failing in a way nobody foresaw once cost every other operation of the
        // document.
        assertThat(result.operations()).extracting(operation -> operation.id().value())
                .containsExactly("fine", "alsoFine");
        assertThat(result.issues()).anySatisfy(issue -> {
            assertThat(issue.effect()).isEqualTo(SpecificationIssue.Effect.OPERATION_SKIPPED);
            assertThat(issue.operation()).isPresent();
            assertThat(issue.message()).contains("fault of the tool");
        });
    }

    @Test
    void a_parameters_examples_are_read_in_both_spellings() {
        io.swagger.v3.oas.models.parameters.Parameter single =
                new io.swagger.v3.oas.models.parameters.Parameter()
                        .name("cluster_id").in("path").required(true).example("cluster-1")
                        .schema(new Schema<>().type("string"));
        io.swagger.v3.oas.models.parameters.Parameter named =
                new io.swagger.v3.oas.models.parameters.Parameter()
                        .name("status").in("query")
                        .schema(new Schema<>().type("string"))
                        .examples(new java.util.LinkedHashMap<>(java.util.Map.of()));
        named.getExamples().put("first", new Example().value("sold"));
        named.getExamples().put("second", new Example().value("pending"));

        Operation operation = onlyOperation(apiWithPath("/clusters/{cluster_id}",
                new PathItem().get(new io.swagger.v3.oas.models.Operation()
                        .operationId("getCluster")
                        .parameters(List.of(single, named)))));

        assertThat(operation.parameter("cluster_id", ParameterLocation.PATH).orElseThrow()
                .examples()).containsExactly(JsonValue.of("cluster-1"));
        assertThat(operation.parameter("status", ParameterLocation.QUERY).orElseThrow()
                .examples())
                .describedAs("named samples are offered in the order the document wrote them")
                .containsExactly(JsonValue.of("sold"), JsonValue.of("pending"));
    }

    @Test
    void a_named_example_among_the_components_is_followed() {
        io.swagger.v3.oas.models.parameters.Parameter parameter =
                new io.swagger.v3.oas.models.parameters.Parameter()
                        .name("status").in("query").schema(new Schema<>().type("string"))
                        .examples(new java.util.LinkedHashMap<>());
        parameter.getExamples().put("theUsualOne",
                new Example().$ref("#/components/examples/Sold"));
        OpenAPI api = apiWithPath("/pets", new PathItem().get(
                new io.swagger.v3.oas.models.Operation().operationId("listPets")
                        .parameters(List.of(parameter))));
        api.setComponents(new io.swagger.v3.oas.models.Components()
                .addExamples("Sold", new Example().value("sold")));

        OperationConverter.Result result = OperationConverter.convert(api, java.util.Map.of());

        assertThat(result.operations().get(0).parameter("status", ParameterLocation.QUERY)
                .orElseThrow().examples()).containsExactly(JsonValue.of("sold"));
    }

    @Test
    void a_named_example_pointing_nowhere_or_at_itself_costs_the_parameter_nothing() {
        io.swagger.v3.oas.models.parameters.Parameter parameter =
                new io.swagger.v3.oas.models.parameters.Parameter()
                        .name("status").in("query").schema(new Schema<>().type("string"))
                        .examples(new java.util.LinkedHashMap<>());
        parameter.getExamples().put("missing",
                new Example().$ref("#/components/examples/NeverDeclared"));
        parameter.getExamples().put("itself", new Example().$ref("#/components/examples/Loop"));
        parameter.getExamples().put("here", new Example().value("sold"));
        OpenAPI api = apiWithPath("/pets", new PathItem().get(
                new io.swagger.v3.oas.models.Operation().operationId("listPets")
                        .parameters(List.of(parameter))));
        api.setComponents(new io.swagger.v3.oas.models.Components()
                .addExamples("Loop", new Example().$ref("#/components/examples/Loop")));

        OperationConverter.Result result = OperationConverter.convert(api, java.util.Map.of());

        assertThat(result.operations().get(0).parameter("status", ParameterLocation.QUERY)
                .orElseThrow().examples())
                .describedAs("a document that points at nothing costs a suggestion, not the run")
                .containsExactly(JsonValue.of("sold"));
    }

    @Test
    void an_example_only_at_a_web_address_is_left_out_of_the_parameter() {
        io.swagger.v3.oas.models.parameters.Parameter parameter =
                new io.swagger.v3.oas.models.parameters.Parameter()
                        .name("status").in("query").schema(new Schema<>().type("string"))
                        .examples(new java.util.LinkedHashMap<>());
        parameter.getExamples().put("elsewhere",
                new Example().externalValue("https://example.com/sold.json"));
        parameter.getExamples().put("here", new Example().value("sold"));

        Operation operation = onlyOperation(apiWithPath("/pets", new PathItem().get(
                new io.swagger.v3.oas.models.Operation().operationId("listPets")
                        .parameters(List.of(parameter)))));

        assertThat(operation.parameter("status", ParameterLocation.QUERY).orElseThrow().examples())
                .describedAs("reading a document must not depend on the network being there")
                .containsExactly(JsonValue.of("sold"));
    }

    @Test
    void a_parameter_without_an_example_offers_none() {
        Operation operation = onlyOperation(apiWithPath("/pets/{id}", new PathItem().get(
                new io.swagger.v3.oas.models.Operation().operationId("getPet")
                        .parameters(List.of(new io.swagger.v3.oas.models.parameters.Parameter()
                                .name("id").in("path").required(true)
                                .schema(new Schema<>().type("string")))))));

        assertThat(operation.parameter("id", ParameterLocation.PATH).orElseThrow().examples())
                .isEmpty();
    }

    private static final class ExplodesWhenRead extends Schema<Object> {

        @Override
        public String getType() {
            throw new IllegalStateException("nobody saw this coming");
        }
    }

    @Test
    void a_bodys_examples_are_read_in_both_spellings() {
        MediaType json = new MediaType()
                .schema(new Schema<>().type("object"))
                .example(java.util.Map.of("name", "Bobby"));
        MediaType form = new MediaType().schema(new Schema<>().type("object"))
                .examples(new java.util.LinkedHashMap<>());
        form.getExamples().put("first", new Example().value(java.util.Map.of("name", "Alba")));
        form.getExamples().put("second", new Example().value(java.util.Map.of("name", "Nube")));
        Content content = new Content();
        content.addMediaType("application/json", json);
        content.addMediaType("application/x-www-form-urlencoded", form);

        Operation operation = onlyOperation(apiWithPath("/pets",
                new PathItem().post(new io.swagger.v3.oas.models.Operation()
                        .operationId("addPet")
                        .requestBody(new RequestBody().required(true).content(content)))));

        RequestBodyModel body = operation.requestBody().orElseThrow();
        assertThat(body.contentFor("application/json").orElseThrow().examples())
                .containsExactly(JsonValue.object(java.util.Map.of("name", JsonValue.of("Bobby"))));
        assertThat(body.contentFor("application/x-www-form-urlencoded").orElseThrow().examples())
                .describedAs("named samples in the order the document wrote them")
                .containsExactly(JsonValue.object(java.util.Map.of("name", JsonValue.of("Alba"))),
                        JsonValue.object(java.util.Map.of("name", JsonValue.of("Nube"))));
    }

    @Test
    void a_named_body_example_among_the_components_is_followed() {
        MediaType json = new MediaType().schema(new Schema<>().type("object"))
                .examples(new java.util.LinkedHashMap<>());
        json.getExamples().put("theUsualOne", new Example().$ref("#/components/examples/NewPet"));
        Content content = new Content();
        content.addMediaType("application/json", json);
        OpenAPI api = apiWithPath("/pets", new PathItem().post(
                new io.swagger.v3.oas.models.Operation().operationId("addPet")
                        .requestBody(new RequestBody().required(true).content(content))));
        api.setComponents(new io.swagger.v3.oas.models.Components()
                .addExamples("NewPet", new Example().value(java.util.Map.of("name", "Bobby"))));

        OperationConverter.Result result = OperationConverter.convert(api, java.util.Map.of());

        assertThat(result.operations().get(0).requestBody().orElseThrow()
                .contentFor("application/json").orElseThrow().examples())
                .containsExactly(JsonValue.object(java.util.Map.of("name", JsonValue.of("Bobby"))));
    }

    @Test
    void a_body_example_only_at_a_web_address_is_left_out() {
        MediaType json = new MediaType().schema(new Schema<>().type("object"))
                .examples(new java.util.LinkedHashMap<>());
        json.getExamples().put("elsewhere",
                new Example().externalValue("https://example.com/pet.json"));
        Content content = new Content();
        content.addMediaType("application/json", json);

        Operation operation = onlyOperation(apiWithPath("/pets",
                new PathItem().post(new io.swagger.v3.oas.models.Operation()
                        .operationId("addPet")
                        .requestBody(new RequestBody().required(true).content(content)))));

        assertThat(operation.requestBody().orElseThrow().contentFor("application/json")
                .orElseThrow().examples()).isEmpty();
    }

    private static OpenAPI apiWithPath(String path, PathItem pathItem) {
        Paths paths = new Paths();
        paths.addPathItem(path, pathItem);
        return new OpenAPI().paths(paths);
    }

    private static OpenAPI apiWithPaths(String firstPath, PathItem first, String secondPath,
            PathItem second) {
        Paths paths = new Paths();
        paths.addPathItem(firstPath, first);
        paths.addPathItem(secondPath, second);
        return new OpenAPI().paths(paths);
    }

    private static Operation onlyOperation(OpenAPI api) {
        OperationConverter.Result result = OperationConverter.convert(api, java.util.Map.of());
        assertThat(result.operations()).hasSize(1);
        assertThat(result.issues()).isEmpty();
        return result.operations().get(0);
    }
}
