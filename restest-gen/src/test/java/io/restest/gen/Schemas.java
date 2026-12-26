package io.restest.gen;

import io.restest.core.gen.ValueRequest;
import io.restest.core.model.OperationId;
import io.restest.core.model.ParameterLocation;
import io.restest.core.schema.CanonicalSchema;
import java.util.SplittableRandom;
import java.util.random.RandomGenerator;

final class Schemas {

    private Schemas() {
    }

    static ValueRequest asking(CanonicalSchema schema) {
        return ValueRequest.of(OperationId.of("GET /widgets"), "widgetId",
                ParameterLocation.QUERY, schema);
    }

    static RandomGenerator fixedRandom() {
        return new SplittableRandom(20260912L);
    }
}
