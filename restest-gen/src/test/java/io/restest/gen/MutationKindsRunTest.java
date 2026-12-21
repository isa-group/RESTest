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

import io.restest.core.execution.Mutation;
import io.restest.core.execution.TestCase;
import io.restest.core.json.JsonValue;
import io.restest.core.model.ApiModel;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.Parameter;
import io.restest.core.model.ParameterLocation;
import io.restest.core.model.RequestBodyModel;
import io.restest.core.schema.ArraySchema;
import io.restest.core.schema.CanonicalSchema;
import io.restest.core.schema.NumberKind;
import io.restest.core.schema.NumberSchema;
import io.restest.core.schema.ObjectSchema;
import io.restest.core.schema.SchemaMetadata;
import io.restest.core.schema.StringSchema;
import io.restest.core.settings.Settings;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class MutationKindsRunTest {

    // The run of pet-clinic in SeededRunsTest never moves a parameter, breaks a closed list, a
    // pattern or a format, sends a body of the wrong kind, or steps past the width of a number in
    // a body. This API offers a place for each, so that a kept run shows them.
    private static final Operation SEARCH = Operation.of(HttpMethod.GET, "/search", List.of(
                    Parameter.of("q", ParameterLocation.QUERY, true, StringSchema.of()),
                    Parameter.of("status", ParameterLocation.QUERY, true, new StringSchema(
                            SchemaMetadata.none().withEnumeration(List.of(
                                    JsonValue.of("open"), JsonValue.of("closed"))),
                            Optional.empty(), Optional.empty(), Optional.empty(),
                            Optional.empty())),
                    Parameter.of("code", ParameterLocation.QUERY, true, new StringSchema(
                            SchemaMetadata.none(), Optional.empty(), Optional.empty(),
                            Optional.of("^[a-z]+$"), Optional.empty())),
                    Parameter.of("since", ParameterLocation.QUERY, true,
                            StringSchema.ofFormat("date")),
                    Parameter.of("contact", ParameterLocation.QUERY, true,
                            StringSchema.ofFormat("email")),
                    Parameter.of("limit", ParameterLocation.QUERY, true, ofWidth("int32")),
                    Parameter.of("offset", ParameterLocation.QUERY, true, ofWidth("int64"))))
            .withId(OperationId.of("search"));

    // An address with no gap, so that SimulatedApi accepts any body it is sent.
    private static final Operation SAVE_SETTINGS = Operation.of(HttpMethod.PUT, "/settings")
            .withRequestBody(RequestBodyModel.json(ObjectSchema.of(settingsProperties(),
                    Set.of("name")), true))
            .withId(OperationId.of("saveSettings"));

    private static final Operation SAVE_TAGS = Operation.of(HttpMethod.PUT, "/tags")
            .withRequestBody(RequestBodyModel.json(ArraySchema.of(StringSchema.of()), true))
            .withId(OperationId.of("saveTags"));

    private static final ApiModel API = ApiModel.of("Mutation kinds", "1.0",
            List.of(SEARCH, SAVE_SETTINGS, SAVE_TAGS));

    private static final List<Campaign.Entry> INVENTED = List.of(
            new Campaign.Entry.Single(new Campaign.Source.Builtin(Campaign.Builtin.ENUM)),
            new Campaign.Entry.Single(new Campaign.Source.Builtin(Campaign.Builtin.RANDOM)));

    private static final Campaign PLAN = new Campaign(List.of(
            new Campaign.PlannedStrategy("nominal", 40, INVENTED),
            new Campaign.PlannedStrategy("mutation", 60, INVENTED, true)),
            WhichOperations.everything());

    // Inside a body, beyondItsWidth also sends a number as many digits long as an oversized word:
    // 60 keeps those lines of the kept file short.
    private static final Settings SETTINGS = Settings.from(Map.of(
            "mutation.oversizedLength", "60"));

    // Enough rounds for a date to be broken as well as an email.
    private static final int FULL_ROUNDS = 50;

    @Test
    @DisplayName("a run with a change of each kind that the other kept runs leave out or show "
            + "seldom sends what it always sent")
    void the_kinds_no_other_kept_run_shows() throws IOException {
        SeededRunsTest.Run run = SeededRunsTest.Run.following(API, PLAN, SETTINGS, FULL_ROUNDS);
        List<String> lines = described(run);

        PinnedRuns.assertSameAsKept("mutation-kinds.txt", lines);
        assertThat(described(SeededRunsTest.Run.following(API, PLAN, SETTINGS, FULL_ROUNDS)))
                .describedAs("a second run from the same number, in the same JVM")
                .isEqualTo(lines);
        assertThat(counted(run)).describedAs("the changes of each kind, by where they went")
                .containsAllEntriesOf(Map.ofEntries(
                        Map.entry("wrongLocation QUERY", 8L),
                        Map.entry("wrongType QUERY", 4L),
                        Map.entry("wrongType BODY", 6L),
                        Map.entry("breakAnEnumeration QUERY", 5L),
                        Map.entry("breakAPattern QUERY", 5L),
                        Map.entry("breakAFormat QUERY", 4L),
                        Map.entry("wrongRoot BODY", 6L),
                        Map.entry("notJson BODY", 11L),
                        Map.entry("wrongContentType BODY", 9L),
                        Map.entry("beyondItsWidth QUERY", 4L),
                        Map.entry("beyondItsWidth BODY", 3L)));
        assertThat(run.sent.stream().flatMap(request -> request.mutation().stream())
                        .filter(change -> change.operator().equals("breakAFormat")
                                && change.path().equals("since")))
                .describedAs("dates broken")
                .hasSize(1);
    }

    // In this order every time: the order of Map.of changes from one JVM to the next.
    private static Map<String, CanonicalSchema> settingsProperties() {
        Map<String, CanonicalSchema> properties = new LinkedHashMap<>();
        properties.put("name", StringSchema.of());
        properties.put("count", ofWidth("int32"));
        properties.put("total", ofWidth("int64"));
        return properties;
    }

    private static NumberSchema ofWidth(String format) {
        return new NumberSchema(SchemaMetadata.none(), NumberKind.INTEGER, Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.of(format));
    }

    // Each line of a request made by a change, followed by the change in words, which the lines
    // SeededRunsTest writes leave out.
    private static List<String> described(SeededRunsTest.Run run) {
        List<String> lines = new ArrayList<>();
        Iterator<TestCase> sent = run.sent.iterator();
        for (String line : run.lines) {
            // A line for a request that could not be built has no entry in sent.
            if (line.equals(RunOrderTest.written(Optional.empty()))) {
                lines.add(line);
                continue;
            }
            Optional<Mutation> change = sent.next().mutation();
            lines.add(change.map(made -> line + " | said " + made.description()).orElse(line));
        }
        return lines;
    }

    private static Map<String, Long> counted(SeededRunsTest.Run run) {
        Map<String, Long> counts = new TreeMap<>();
        for (TestCase request : run.sent) {
            request.mutation().ifPresent(change -> counts.merge(
                    change.operator() + " " + change.location(), 1L, Long::sum));
        }
        return counts;
    }
}
