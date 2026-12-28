package io.restest.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import io.restest.core.oracle.Finding;
import io.restest.core.oracle.Severity;
import io.restest.core.oracle.WfcFault;
import org.junit.jupiter.api.Test;

class FaultTallyTest {

    private final FaultTally tally = new FaultTally();

    @Test
    void a_tally_that_noted_no_fault_counts_nothing() {
        assertThat(tally.isEmpty()).isTrue();
        assertThat(tally.kinds()).isEmpty();
        assertThat(tally.total()).isZero();
        assertThat(tally.count(Severity.ERROR)).isZero();
        assertThat(tally.count(Severity.WARNING)).isZero();
        assertThat(tally.operationsWith(Severity.ERROR)).isZero();
        assertThat(tally.operationsWith(Severity.WARNING)).isZero();
    }

    @Test
    void faults_of_one_code_are_one_kind_in_the_order_first_found() {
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
    void errors_and_warnings_are_counted_apart_with_their_operations() {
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
    void an_unknown_kind_is_an_error_described_by_its_first_fault() {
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
    void a_code_gives_the_kind_first_found_with_it() {
        FaultTally.KindFound first = tally.note(Finding.of(new Runs.AnotherPartysKind(950, ""),
                Runs.attempt("listPets", "/pets", 200), "another party's rule found something"));
        tally.note(Finding.of(new Runs.AnotherPartysKind(950, "Odd thing"),
                Runs.attempt("getPet", "/pets/7", 200), "and something else"));

        assertThat(tally.kind(950)).isSameAs(first);
        assertThat(tally.kind(950).category().descriptiveName()).isEmpty();
    }

    @Test
    void a_code_never_found_has_no_kind() {
        tally.note(Runs.fellOver("listPets"));

        assertThatThrownBy(() -> tally.kind(200))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("200");
    }

    @Test
    void the_kinds_read_back_are_read_only() {
        tally.note(Runs.fellOver("listPets"));

        assertThatThrownBy(() -> tally.kinds().clear())
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(tally.kinds()).hasSize(1);
    }

    @Test
    void a_known_kind_is_read_as_restest_reads_it() {
        FaultTally.KindFound kind = tally.note(Runs.fellOver("listPets"));

        assertThat(kind.category()).isEqualTo(WfcFault.HTTP_STATUS_500);
        assertThat(kind.reading().title()).isEqualTo("Internal server error");
        assertThat(kind.reading().severity()).isEqualTo(Severity.ERROR);
    }
}
