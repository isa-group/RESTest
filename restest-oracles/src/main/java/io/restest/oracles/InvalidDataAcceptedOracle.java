/*
 * Copyright 2026 ISA Research Group, Universidad de Sevilla.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.restest.oracles;

import io.restest.core.execution.HttpResponseRecord;
import io.restest.core.execution.Intent;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.Mutation;
import io.restest.core.execution.StatusCodes;
import io.restest.core.execution.TestCase;
import io.restest.core.model.ApiModel;
import io.restest.core.oracle.Finding;
import io.restest.core.oracle.Oracle;
import io.restest.core.oracle.WfcFault;
import java.util.List;
import java.util.Optional;

/**
 * Reports a success, 2xx, to a request that carries a {@link Mutation} and expects a refusal
 * ({@link Intent#REFUSAL_EXPECTED}), as {@link WfcFault#SCHEMA_VALIDATION_BYPASS} naming the
 * change. A request that expects a refusal without a mutation, such as a step of a series, is
 * left alone.
 */
public final class InvalidDataAcceptedOracle implements Oracle {

    public InvalidDataAcceptedOracle() {
    }

    @Override
    public String name() {
        return "invalid-data-accepted";
    }

    @Override
    public String description() {
        return "reports an API that accepted a request broken on purpose, which it should have "
                + "turned away";
    }

    @Override
    public List<Finding> judge(Interaction interaction, ApiModel api) {
        return refusalMutation(interaction.testCase())
                .flatMap(change -> interaction.response()
                        .map(HttpResponseRecord::statusCode)
                        .filter(StatusCodes::isSuccess)
                        .map(code -> List.of(Finding.of(WfcFault.SCHEMA_VALIDATION_BYPASS,
                                interaction, "the API accepted a request it should have refused: "
                                        + change.description()))))
                .orElseGet(List::of);
    }

    private static Optional<Mutation> refusalMutation(TestCase testCase) {
        return testCase.mutation().filter(change -> testCase.intent() == Intent.REFUSAL_EXPECTED);
    }
}
