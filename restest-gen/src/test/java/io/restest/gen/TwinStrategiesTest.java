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
package io.restest.gen;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.execution.TestCase;
import io.restest.core.model.ApiModel;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.Parameter;
import io.restest.core.model.ParameterLocation;
import io.restest.core.schema.SchemaMetadata;
import io.restest.core.schema.StringSchema;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TwinStrategiesTest {

    private static final long SEED = 20261221L;

    private static final List<Campaign.Entry> INVENTION = List.of(
            new Campaign.Entry.Single(new Campaign.Source.Builtin(Campaign.Builtin.RANDOM)));

    // Two spelling rules and no sample: every value is invented, and a provider reads each rule
    // the first time it fills that parameter.
    private static final ApiModel API = ApiModel.of("Spellings", "1.0", List.of(
            searchWith("searchByCode", "/codes", "^[A-Z]{2}-[0-9]{3,5}$"),
            searchWith("searchByWord", "/words", "^[a-z]{4,9}$")));

    @Test
    @DisplayName("two strategies naming the same sources send the same values whichever of them "
            + "builds a request")
    void which_twin_builds_a_request_changes_none_of_its_values() {
        List<Object> firstMostly = valuesSent(twins(70, 30));
        List<Object> secondMostly = valuesSent(twins(30, 70));

        assertThat(firstMostly).hasSize(200).doesNotContainNull().isEqualTo(secondMostly);
    }

    private static Campaign twins(int firstShare, int secondShare) {
        return new Campaign(List.of(
                new Campaign.PlannedStrategy("first", firstShare, INVENTION),
                new Campaign.PlannedStrategy("second", secondShare, INVENTION)),
                WhichOperations.everything());
    }

    private static List<Object> valuesSent(Campaign plan) {
        RandomTestCaseGenerator generator = new RandomTestCaseGenerator(API, SEED, List.of(), plan);
        List<Operation> operations = generator.testableOperations();
        List<Object> values = new ArrayList<>();
        for (int turn = 0; turn < 200; turn++) {
            Optional<TestCase> request = generator.generate(operations.get(turn % 2));
            values.add(request.map(TestCase::parameterValues).orElse(null));
        }
        return values;
    }

    private static Operation searchWith(String id, String path, String pattern) {
        StringSchema spelled = new StringSchema(SchemaMetadata.none(), Optional.empty(),
                Optional.empty(), Optional.of(pattern), Optional.empty());
        return Operation.of(HttpMethod.GET, path,
                        List.of(Parameter.of("q", ParameterLocation.QUERY, true, spelled)))
                .withId(OperationId.of(id));
    }
}
