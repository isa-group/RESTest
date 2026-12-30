package io.restest.gen;

import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import io.restest.core.model.Parameter;
import io.restest.core.model.ParameterLocation;
import io.restest.core.model.RequestBodyModel;
import io.restest.core.schema.ObjectSchema;
import io.restest.core.schema.StringSchema;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class GeneratorOperations {

    static final Operation LIST_PETS_BY_STATUS = Operation.of(HttpMethod.GET, "/pets", List.of(
            Parameter.of("status", ParameterLocation.QUERY, true, StringSchema.of()),
            Parameter.of("limit", ParameterLocation.QUERY, false, StringSchema.of())));

    static final Operation CREATE_PET_NAMED = Operation.of(HttpMethod.POST, "/pets")
            .withRequestBody(RequestBodyModel.json(
                    ObjectSchema.of(Map.of("name", StringSchema.of()), Set.of("name")), true));

    static final Operation SEARCH_WITH_ONE_REQUIRED_AND_FOUR_OPTIONAL = Operation.of(HttpMethod.GET,
            "/search", List.of(
                    Parameter.of("q", ParameterLocation.QUERY, true, StringSchema.of()),
                    Parameter.of("a", ParameterLocation.QUERY, false, StringSchema.of()),
                    Parameter.of("b", ParameterLocation.QUERY, false, StringSchema.of()),
                    Parameter.of("c", ParameterLocation.QUERY, false, StringSchema.of()),
                    Parameter.of("d", ParameterLocation.QUERY, false, StringSchema.of())));

    private GeneratorOperations() {
    }
}
