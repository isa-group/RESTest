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

import io.restest.core.execution.Interaction;
import io.restest.core.execution.StatusCodes;
import io.restest.core.model.OperationId;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * How many distinct operations answered 500, and how many any status from 500 to 599, over every
 * reply whatever the oracles judged. The console and {@code report.json} both use it, so their
 * numbers agree.
 */
final class ServerErrors {

    private static final int INTERNAL_SERVER_ERROR = 500;

    private final Set<OperationId> answering500 = new LinkedHashSet<>();
    private final Set<OperationId> answeringAny5xx = new LinkedHashSet<>();

    /** Takes note of one attempt; a reply that was not read whole counts by its status line. */
    void note(Interaction interaction) {
        interaction.statusCode()
                .filter(StatusCodes::isServerError)
                .ifPresent(status -> {
                    answeringAny5xx.add(interaction.testCase().operation());
                    if (status == INTERNAL_SERVER_ERROR) {
                        answering500.add(interaction.testCase().operation());
                    }
                });
    }

    int operationsAnswering500() {
        return answering500.size();
    }

    int operationsAnsweringAny5xx() {
        return answeringAny5xx.size();
    }

    /** Whether no operation answered a status from 500 to 599. */
    boolean none() {
        return answeringAny5xx.isEmpty();
    }
}
