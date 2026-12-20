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
package io.restest.core.oracle;

import io.restest.core.execution.Interaction;
import io.restest.core.execution.InteractionId;
import io.restest.core.model.OperationId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One fault an oracle found in one interaction, with the evidence for it. It holds the whole
 * {@link Interaction}, so a report can print its request, and the {@code curl} command that sends
 * it again, without looking anything up.
 *
 * @param category the kind of fault
 * @param context a word that tells apart two findings of the same kind, where one kind covers more
 *     than one way to go wrong; empty when none is needed
 * @param interaction the interaction it was found in
 * @param summary one line, in plain words, saying what is wrong
 * @param details the particular disagreements, such as which field of a reply did not match its
 *     shape
 */
public record Finding(
        FaultCategory category,
        Optional<String> context,
        Interaction interaction,
        String summary,
        List<String> details) {

    public Finding {
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(interaction, "interaction");
        Objects.requireNonNull(summary, "summary");
        if (summary.isBlank()) {
            throw new IllegalArgumentException("a finding must say what is wrong; a blank summary "
                    + "is a report nobody can act on");
        }
        context.ifPresent(value -> {
            if (value.isBlank()) {
                throw new IllegalArgumentException("a finding's context either says something or "
                        + "is absent; a blank one only looks like it says something");
            }
        });
        details = List.copyOf(details);
    }

    /** A finding with no context and no details. */
    public static Finding of(FaultCategory category, Interaction interaction, String summary) {
        return new Finding(category, Optional.empty(), interaction, summary, List.of());
    }

    public Finding withDetails(List<String> value) {
        return new Finding(category, context, interaction, summary, value);
    }

    public Finding withContext(String value) {
        return new Finding(category, Optional.of(Objects.requireNonNull(value, "value")),
                interaction, summary, details);
    }

    public OperationId operation() {
        return interaction.testCase().operation();
    }

    public InteractionId interactionId() {
        return interaction.id();
    }

    /** How the catalogue writes this fault: {@code F100:HTTP Status 500}. */
    public String label() {
        return category.label();
    }
}
