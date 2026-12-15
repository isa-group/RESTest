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

import io.restest.core.model.OperationId;
import io.restest.core.oracle.FaultCategory;
import io.restest.core.oracle.FaultReading;
import io.restest.core.oracle.Finding;
import io.restest.core.oracle.Severity;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * How many faults a run found: of each kind, in the order the kinds were first found, of each
 * severity, and on how many operations.
 *
 * <p>The console and {@code report.json} both use it, so their numbers agree: the console's decide
 * the exit code, and those of {@code report.json} its verdict. Kinds are told apart by their code,
 * and the first fault of a code describes its kind.
 */
final class FaultTally {

    private final Map<Integer, KindFound> kinds = new LinkedHashMap<>();
    private final Map<Severity, Set<OperationId>> operations = new EnumMap<>(Severity.class);

    // Counted as each fault is noted, so that reading them walks no collection: the command reads
    // them from its own thread, while faults may still be arriving.
    private final Map<Severity, Integer> bySeverity = new EnumMap<>(Severity.class);
    private int total;

    /** One kind of fault: its first description, how RESTest reads it, and how many were found. */
    static final class KindFound {

        private final FaultCategory category;
        private final FaultReading reading;
        private int count;

        private KindFound(FaultCategory category) {
            this.category = category;
            this.reading = FaultReading.of(category);
        }

        FaultCategory category() {
            return category;
        }

        FaultReading reading() {
            return reading;
        }

        int count() {
            return count;
        }
    }

    /** Takes note of one fault and returns its kind, the same object for every fault of a code. */
    KindFound note(Finding finding) {
        KindFound kind = kinds.computeIfAbsent(finding.category().code(),
                ignored -> new KindFound(finding.category()));
        kind.count++;
        total++;
        Severity severity = kind.reading().severity();
        bySeverity.merge(severity, 1, Integer::sum);
        operations.computeIfAbsent(severity, ignored -> new HashSet<>()).add(finding.operation());
        return kind;
    }

    boolean isEmpty() {
        return kinds.isEmpty();
    }

    /**
     * The kind of this code.
     *
     * @throws IllegalArgumentException when no fault of this code was noted
     */
    KindFound kind(int code) {
        KindFound kind = kinds.get(code);
        if (kind == null) {
            throw new IllegalArgumentException("no fault numbered " + code + " was noted");
        }
        return kind;
    }

    /** Every kind found, in the order each was first found. */
    List<KindFound> kinds() {
        return List.copyOf(kinds.values());
    }

    int total() {
        return total;
    }

    int count(Severity severity) {
        return bySeverity.getOrDefault(severity, 0);
    }

    /** On how many operations at least one fault of this severity was found. */
    int operationsWith(Severity severity) {
        return operations.getOrDefault(severity, Set.of()).size();
    }
}
