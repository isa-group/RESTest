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

final class Operations {

    static final Operation LIST_PETS = Operation.of(HttpMethod.GET, "/pets", List.of(
            Parameter.of("status", ParameterLocation.QUERY, true, StringSchema.of()),
            Parameter.of("limit", ParameterLocation.QUERY, false, StringSchema.of())));

    static final Operation CREATE_PET = Operation.of(HttpMethod.POST, "/pets")
            .withRequestBody(RequestBodyModel.json(
                    ObjectSchema.of(Map.of("name", StringSchema.of()), Set.of("name")), true));

    private Operations() {
    }

    static Operation searchWithFourOptionalParameters() {
        return Operation.of(HttpMethod.GET, "/search", List.of(
                Parameter.of("q", ParameterLocation.QUERY, true, StringSchema.of()),
                Parameter.of("a", ParameterLocation.QUERY, false, StringSchema.of()),
                Parameter.of("b", ParameterLocation.QUERY, false, StringSchema.of()),
                Parameter.of("c", ParameterLocation.QUERY, false, StringSchema.of()),
                Parameter.of("d", ParameterLocation.QUERY, false, StringSchema.of())));
    }
}
