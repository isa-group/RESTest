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
 * <p>Kept here, once, for the screen and {@code report.json}, as {@link ServerErrors} is: the exit
 * code is decided from the errors and warnings the screen counts, and the verdict in the file from
 * the ones the file counts, so the two must be counted the same way.
 *
 * <p>Kinds are told apart by their number. Two descriptions with the same number, from a rule that
 * makes a new one for each fault, are one kind, described by the first.
 */
final class FaultTally {

    private final Map<Integer, KindFound> kinds = new LinkedHashMap<>();
    private final Map<Severity, Set<OperationId>> operations = new EnumMap<>(Severity.class);

    // Counted as each fault is noted, so that reading them never walks the kinds: the command reads
    // the errors and warnings from its own thread, and a fault may still be arriving then.
    private final Map<Severity, Integer> bySeverity = new EnumMap<>(Severity.class);
    private int total;

    /**
     * One kind of fault a run found: the first description of it heard, how RESTest reads it,
     * worked out once for the kind, and how many faults of it there were.
     */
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

    /**
     * Takes note of one fault.
     *
     * @return the kind it belongs to, the same object for every fault of the same number
     */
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

    /** Whether no fault was found. */
    boolean isEmpty() {
        return kinds.isEmpty();
    }

    /**
     * The kind with this number, described by the first fault that carried it.
     *
     * @throws IllegalArgumentException when no fault of this number was noted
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

    /** How many faults were found, of every kind. */
    int total() {
        return total;
    }

    /** How many faults were of kinds of this severity. */
    int count(Severity severity) {
        return bySeverity.getOrDefault(severity, 0);
    }

    /** On how many operations at least one fault of this severity was found. */
    int operationsWith(Severity severity) {
        return operations.getOrDefault(severity, Set.of()).size();
    }
}
