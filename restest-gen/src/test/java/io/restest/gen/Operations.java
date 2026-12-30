package io.restest.gen;

import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import io.restest.core.model.Parameter;
import io.restest.core.model.ParameterLocation;
import io.restest.core.schema.StringSchema;
import java.util.List;

final class Operations {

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
