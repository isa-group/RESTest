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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.restest.core.execution.Intent;
import io.restest.core.execution.InteractionId;
import io.restest.core.execution.Mutation;
import io.restest.core.execution.SequenceStep;
import io.restest.core.execution.TestCase;
import io.restest.core.model.OperationId;
import io.restest.core.model.ParameterLocation;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ReplyTallyTest {

    private final ReplyTally tally = new ReplyTally();

    @Test
    @DisplayName("a tally that heard of no request counts nothing")
    void nothing_heard_nothing_counted() {
        assertThat(tally.requests()).isZero();
        assertThat(tally.operations()).isZero();
        assertThat(tally.byStatusClass()).isEmpty();
        assertThat(tally.refusals()).isZero();
        assertThat(tally.pushing()).isZero();
        assertThat(tally.changed()).isZero();
        assertThat(tally.stepsByShape()).isEmpty();
        assertThat(tally.sequencesBegun()).isZero();
        assertThat(tally.sequencesNotBegun()).isZero();
    }

    @Test
    @DisplayName("every request is counted once, and every operation once however many went to it")
    void requests_and_operations() {
        tally.note(Runs.attempt("listPets", "/pets", 200));
        tally.note(Runs.attempt("listPets", "/pets", 500));
        tally.note(Runs.neverAnswering(TestCase.of(OperationId.of("getPet"), List.of())));

        assertThat(tally.requests()).isEqualTo(3);
        assertThat(tally.operations()).isEqualTo(2);
    }

    @Test
    @DisplayName("replies are counted by family, in the order of the families, a request that got "
            + "none last")
    void replies_by_family() {
        tally.note(Runs.neverAnswering(TestCase.of(OperationId.of("getPet"), List.of())));
        tally.note(Runs.attempt("listPets", "/pets", 503));
        tally.note(Runs.attempt("listPets", "/pets", 404));
        tally.note(Runs.attempt("listPets", "/pets", 200));
        tally.note(Runs.attempt("listPets", "/pets", 400));

        assertThat(tally.byStatusClass()).containsExactly(Map.entry("2xx", 1L), Map.entry("4xx", 2L),
                Map.entry("5xx", 1L), Map.entry(StatusClass.NO_REPLY, 1L));
        assertThat(tally.refusals()).isEqualTo(2);
    }

    @Test
    @DisplayName("what is read back cannot change the tally")
    void what_is_read_back_is_read_only() {
        tally.note(Runs.attempt("listPets", "/pets", 200));

        assertThatThrownBy(() -> tally.byStatusClass().clear())
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> tally.stepsByShape().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("requests are counted apart by what each says it was: pushing, or a change to an "
            + "accepted request, whatever it expected")
    void pushing_and_changed() {
        tally.note(Runs.answering(TestCase.of(OperationId.of("listPets"), List.of()), 200));
        tally.note(Runs.answering(TestCase.of(OperationId.of("listPets"), List.of(),
                Optional.empty(), Intent.PUSHING), 400));
        tally.note(Runs.answering(TestCase.changed(OperationId.of("listPets"), List.of(),
                Optional.empty(), Intent.REFUSAL_EXPECTED, change()), 400));
        tally.note(Runs.answering(TestCase.changed(OperationId.of("listPets"), List.of(),
                Optional.empty(), Intent.UNKNOWN, change()), 200));

        assertThat(tally.pushing()).isEqualTo(1);
        assertThat(tally.changed()).isEqualTo(2);
    }

    @Test
    @DisplayName("a creation the API accepted begins a series and is its first step; every later "
            + "step counts, whatever came back")
    void steps_of_series() {
        tally.note(Runs.answering(step(SequenceStep.first("readAfterDelete", "create a thing")),
                201));
        tally.note(Runs.answering(step(later("readAfterDelete", 2)), 204));
        tally.note(Runs.answering(step(later("readAfterDelete", 3)), 404));
        tally.note(Runs.neverAnswering(step(later("readAfterDelete", 3))));
        tally.note(Runs.answering(step(SequenceStep.first("createTwice", "create a thing")), 200));

        assertThat(tally.stepsByShape()).containsExactly(Map.entry("readAfterDelete", 4L),
                Map.entry("createTwice", 1L));
        assertThat(tally.sequencesBegun()).isEqualTo(2);
        assertThat(tally.sequencesNotBegun()).isZero();
    }

    @Test
    @DisplayName("a creation the API refused, or never answered, begins no series and is no step "
            + "of one")
    void a_creation_not_accepted_begins_nothing() {
        tally.note(Runs.answering(step(SequenceStep.first("deleteTwice", "create a thing")), 400));
        tally.note(Runs.neverAnswering(step(SequenceStep.first("deleteTwice", "create a thing"))));

        assertThat(tally.stepsByShape()).isEmpty();
        assertThat(tally.sequencesBegun()).isZero();
        assertThat(tally.sequencesNotBegun()).isEqualTo(2);
        assertThat(tally.requests())
                .describedAs("still requests, counted with every other")
                .isEqualTo(2);
    }

    private static Mutation change() {
        return new Mutation(InteractionId.of("accepted"), "dropRequired", ParameterLocation.QUERY,
                "limit", "left out 'limit'");
    }

    private static SequenceStep later(String series, int step) {
        return new SequenceStep(series, step, List.of(InteractionId.of("creation")),
                "step " + step);
    }

    private static TestCase step(SequenceStep step) {
        return TestCase.stepOf(OperationId.of("addPet"), List.of(), Optional.empty(),
                Intent.UNKNOWN, step);
    }
}
