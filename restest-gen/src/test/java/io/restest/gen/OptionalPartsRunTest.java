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
import io.restest.core.model.RequestBodyModel;
import io.restest.core.schema.NumberKind;
import io.restest.core.schema.NumberSchema;
import io.restest.core.schema.ObjectSchema;
import io.restest.core.schema.StringSchema;
import io.restest.core.settings.Settings;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class OptionalPartsRunTest {

    // The kept runs of pet-clinic reach few of the draws of optional parts: pet-clinic has one
    // optional parameter and requires every body. Here a search has four, a note's body may be
    // left out, and a series reads what it created with optional parameters.
    private static final Operation SEARCH = Operation.of(HttpMethod.GET, "/search", List.of(
                    Parameter.of("q", ParameterLocation.QUERY, true, StringSchema.of()),
                    Parameter.of("a", ParameterLocation.QUERY, false, StringSchema.of()),
                    Parameter.of("b", ParameterLocation.QUERY, false, StringSchema.of()),
                    Parameter.of("c", ParameterLocation.QUERY, false, StringSchema.of()),
                    Parameter.of("d", ParameterLocation.QUERY, false, StringSchema.of())))
            .withId(OperationId.of("search"));

    private static final Operation ADD_NOTE = Operation.of(HttpMethod.POST, "/notes")
            .withRequestBody(RequestBodyModel.json(
                    ObjectSchema.of(Map.of("text", StringSchema.of()), Set.of("text")), false))
            .withId(OperationId.of("addNote"));

    private static final Operation ADD_THING = Operation.of(HttpMethod.POST, "/things")
            .withRequestBody(RequestBodyModel.json(
                    ObjectSchema.of(Map.of("name", StringSchema.of()), Set.of("name")), true))
            .withId(OperationId.of("addThing"));

    private static final Operation GET_THING = Operation.of(HttpMethod.GET, "/things/{thingId}",
                    List.of(Parameter.of("thingId", ParameterLocation.PATH, true,
                                    NumberSchema.of(NumberKind.INTEGER)),
                            Parameter.of("fields", ParameterLocation.QUERY, false,
                                    StringSchema.of()),
                            Parameter.of("lang", ParameterLocation.QUERY, false,
                                    StringSchema.of()),
                            Parameter.of("verbose", ParameterLocation.QUERY, false,
                                    StringSchema.of())))
            .withId(OperationId.of("getThing"));

    private static final ApiModel API = ApiModel.of("Optional parts", "1.0",
            List.of(SEARCH, ADD_NOTE, ADD_THING, GET_THING));

    private static final List<Campaign.Entry> INVENTED = List.of(
            new Campaign.Entry.Single(new Campaign.Source.Builtin(Campaign.Builtin.RANDOM)));

    // Half the turns go to the strategy that sends series, so that a short run has several.
    private static final Campaign PLAN = new Campaign(List.of(
            new Campaign.PlannedStrategy("nominal", 50, INVENTED),
            new Campaign.PlannedStrategy("sequences", 50, INVENTED, false, true)),
            WhichOperations.everything());

    // The fewest full rounds that give each run every request its assertions look for.
    private static final int FULL_ROUNDS = 8;

    @Test
    @DisplayName("a run that draws how many optional parameters to send, then which, sends what "
            + "it always sent")
    void how_many_then_which() throws IOException {
        assertSameAsKept("optional-parts-by-size.txt", true);
    }

    @Test
    @DisplayName("a run that draws each optional parameter on a coin of its own sends what it "
            + "always sent")
    void each_on_its_own() throws IOException {
        assertSameAsKept("optional-parts-one-by-one.txt", false);
    }

    private static void assertSameAsKept(String file, boolean bySize) throws IOException {
        // With createTwice off, safeGet is the only series addThing can start; its third step
        // draws its own optional parameters.
        Settings settings = Settings.from(Map.of(
                "generation.optionalParametersBySize", String.valueOf(bySize),
                "sequences.createTwice", "false"));
        SeededRunsTest.Run run = SeededRunsTest.Run.following(API, PLAN, settings, FULL_ROUNDS);

        PinnedRuns.assertSameAsKept(file, run.lines);
        assertThat(SeededRunsTest.Run.following(API, PLAN, settings, FULL_ROUNDS).lines)
                .describedAs("a second run from the same number, in the same JVM")
                .isEqualTo(run.lines);
        List<TestCase> ordinary = ordinary(run);
        assertThat(ordinary)
                .describedAs("searches built the ordinary way with some but not all of their "
                        + "optional parameters")
                .anyMatch(request -> request.operation().equals(SEARCH.id())
                        && someButNotAllOptional(request, SEARCH));
        assertThat(ordinary)
                .describedAs("notes built the ordinary way and sent without their body")
                .anyMatch(request -> request.operation().equals(ADD_NOTE.id())
                        && request.body().isEmpty());
        assertThat(run.sent)
                .describedAs("third steps of a series with some but not all of the optional "
                        + "parameters of the read")
                .anyMatch(request -> request.sequence().filter(step -> step.step() == 3).isPresent()
                        && someButNotAllOptional(request, GET_THING));
    }

    // Built the ordinary way: after the first round, which sends each operation its likeliest
    // request, and in no series.
    private static List<TestCase> ordinary(SeededRunsTest.Run run) {
        return run.sent.subList(API.operations().size(), run.sent.size()).stream()
                .filter(request -> request.sequence().isEmpty())
                .toList();
    }

    private static boolean someButNotAllOptional(TestCase request, Operation operation) {
        List<String> optional = operation.parameters().stream()
                .filter(declared -> !declared.required())
                .map(Parameter::name)
                .toList();
        long sent = request.parameterValues().stream()
                .filter(value -> optional.contains(value.name()))
                .count();
        return sent > 0 && sent < optional.size();
    }
}
