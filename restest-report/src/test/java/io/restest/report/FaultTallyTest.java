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
import static org.assertj.core.api.Assertions.tuple;

import io.restest.core.oracle.Finding;
import io.restest.core.oracle.Severity;
import io.restest.core.oracle.WfcFault;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class FaultTallyTest {

    private final FaultTally tally = new FaultTally();

    @Test
    @DisplayName("a tally that heard of no fault counts nothing, of either severity, on no operation")
    void nothing_heard_nothing_counted() {
        assertThat(tally.isEmpty()).isTrue();
        assertThat(tally.kinds()).isEmpty();
        assertThat(tally.total()).isZero();
        assertThat(tally.count(Severity.ERROR)).isZero();
        assertThat(tally.count(Severity.WARNING)).isZero();
        assertThat(tally.operationsWith(Severity.ERROR)).isZero();
        assertThat(tally.operationsWith(Severity.WARNING)).isZero();
    }

    @Test
    @DisplayName("faults of one number are one kind, counted together, and the kinds come in the "
            + "order each was first found")
    void kinds_in_the_order_first_found() {
        FaultTally.KindFound first = tally.note(Runs.wrongShape("listPets"));
        tally.note(Runs.fellOver("listPets"));
        FaultTally.KindFound again = tally.note(Runs.wrongShape("getPet"));

        assertThat(again).isSameAs(first);
        assertThat(tally.isEmpty()).isFalse();
        assertThat(tally.kinds())
                .extracting(kind -> kind.category().code(), FaultTally.KindFound::count)
                .containsExactly(tuple(200, 2), tuple(100, 1));
        assertThat(tally.total()).isEqualTo(3);
    }

    @Test
    @DisplayName("errors and warnings are counted apart, each with the operations it was found on, "
            + "and an operation with both is counted under both")
    void errors_and_warnings_apart() {
        tally.note(Runs.fellOver("listPets"));
        tally.note(Runs.fellOver("listPets"));
        tally.note(Runs.acceptedBroken(Runs.attempt("addPet", "/pets", 201)));
        tally.note(Runs.wrongShape("listPets"));
        tally.note(Runs.undeclaredStatus(Runs.attempt("getPet", "/pets/7", 418)));

        assertThat(tally.count(Severity.ERROR)).isEqualTo(3);
        assertThat(tally.count(Severity.WARNING)).isEqualTo(2);
        assertThat(tally.operationsWith(Severity.ERROR)).isEqualTo(2);
        assertThat(tally.operationsWith(Severity.WARNING)).isEqualTo(2);
        assertThat(tally.total()).isEqualTo(5);
    }

    @Test
    @DisplayName("a kind RESTest does not know is an error, and is described by the first fault "
            + "that carried its number, however many descriptions of it arrive")
    void a_kind_of_another_party() {
        FaultTally.KindFound kind = tally.note(Finding.of(new Runs.AnotherPartysKind(950, ""),
                Runs.attempt("listPets", "/pets", 200), "another party's rule found something"));
        tally.note(Finding.of(new Runs.AnotherPartysKind(950, "Odd thing"),
                Runs.attempt("getPet", "/pets/7", 200), "and something else"));

        assertThat(kind.reading().severity()).isEqualTo(Severity.ERROR);
        assertThat(kind.reading().title()).isEqualTo("F950");
        assertThat(kind.category().descriptiveName()).isEmpty();
        assertThat(kind.count()).isEqualTo(2);
        assertThat(tally.kinds()).containsExactly(kind);
        assertThat(tally.count(Severity.ERROR)).isEqualTo(2);
        assertThat(tally.operationsWith(Severity.ERROR)).isEqualTo(2);
    }

    @Test
    @DisplayName("a number gives the kind found with it, as the first fault of that number "
            + "described it")
    void the_kind_of_a_number() {
        FaultTally.KindFound first = tally.note(Finding.of(new Runs.AnotherPartysKind(950, ""),
                Runs.attempt("listPets", "/pets", 200), "another party's rule found something"));
        tally.note(Finding.of(new Runs.AnotherPartysKind(950, "Odd thing"),
                Runs.attempt("getPet", "/pets/7", 200), "and something else"));

        assertThat(tally.kind(950)).isSameAs(first);
        assertThat(tally.kind(950).category().descriptiveName()).isEmpty();
    }

    @Test
    @DisplayName("a number no fault carried has no kind, and asking for it is refused")
    void no_kind_for_a_number_never_found() {
        tally.note(Runs.fellOver("listPets"));

        assertThatThrownBy(() -> tally.kind(200))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("200");
    }

    @Test
    @DisplayName("the kinds read back cannot change the tally")
    void the_kinds_read_back_are_read_only() {
        tally.note(Runs.fellOver("listPets"));

        assertThatThrownBy(() -> tally.kinds().clear())
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(tally.kinds()).hasSize(1);
    }

    @Test
    @DisplayName("how a known kind is read comes from the catalogue RESTest keeps")
    void a_known_kind_is_read_as_restest_reads_it() {
        FaultTally.KindFound kind = tally.note(Runs.fellOver("listPets"));

        assertThat(kind.category()).isEqualTo(WfcFault.HTTP_STATUS_500);
        assertThat(kind.reading().title()).isEqualTo("Internal server error");
        assertThat(kind.reading().severity()).isEqualTo(Severity.ERROR);
    }
}
