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
package io.restest.report;

import io.restest.core.event.RunEvent;
import io.restest.core.model.OperationId;
import io.restest.core.oracle.CouldNotJudge;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * How many replies each check could not judge, for each reason and on each operation. The console
 * and {@code report.json} both use it, so their numbers agree.
 */
final class NotChecked {

    // Ties broken by code and reason, so that the same counts are always listed in the same order.
    private static final Comparator<Line> ORDER = Comparator.comparingLong(Line::replies).reversed()
            .thenComparingInt(line -> line.check().kind().code())
            .thenComparing(line -> line.check().why());

    // Counted in place in a long[1]: a check can give a reason for nearly every reply of a run.
    private final Map<CouldNotJudge, Map<OperationId, long[]>> byCheck = new HashMap<>();

    /**
     * One check and reason, with how many replies it could not judge on each operation, most first
     * and then by name.
     */
    record Line(CouldNotJudge check, Map<OperationId, Long> operations) {

        /** How many replies, over every operation. */
        long replies() {
            return operations.values().stream().mapToLong(Long::longValue).sum();
        }
    }

    void note(RunEvent.ReplyNotJudged notJudged) {
        OperationId operation = notJudged.interaction().testCase().operation();
        notJudged.checks().forEach(check -> byCheck
                .computeIfAbsent(check, ignored -> new HashMap<>())
                .computeIfAbsent(operation, ignored -> new long[1])[0]++);
    }

    /** Whether no check left a reply unjudged. */
    boolean none() {
        return byCheck.isEmpty();
    }

    /** Every check and reason, most replies first. */
    List<Line> lines() {
        return byCheck.entrySet().stream()
                .map(entry -> new Line(entry.getKey(), mostFirst(entry.getValue())))
                .sorted(ORDER)
                .toList();
    }

    private static Map<OperationId, Long> mostFirst(Map<OperationId, long[]> counts) {
        Map<OperationId, Long> ordered = new LinkedHashMap<>();
        counts.entrySet().stream()
                .sorted(Comparator.comparingLong((Map.Entry<OperationId, long[]> entry) ->
                                entry.getValue()[0]).reversed()
                        .thenComparing(entry -> entry.getKey().value()))
                .forEach(entry -> ordered.put(entry.getKey(), entry.getValue()[0]));
        return ordered;
    }
}
