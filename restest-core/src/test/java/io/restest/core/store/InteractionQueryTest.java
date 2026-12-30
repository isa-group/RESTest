package io.restest.core.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.restest.core.model.OperationId;
import org.junit.jupiter.api.Test;

class InteractionQueryTest {

    @Test
    void all_is_unfiltered_with_no_operation_or_limit() {
        InteractionQuery all = InteractionQuery.all();

        assertThat(all.isUnfiltered()).isTrue();
        assertThat(all.operation()).isEmpty();
        assertThat(all.limit()).isEmpty();
    }

    @Test
    void each_factory_sets_the_filter_its_name_says() {
        assertThat(InteractionQuery.serverErrors().statusClass()).contains(5);
        assertThat(InteractionQuery.withStatus(404).statusCode()).contains(404);
        assertThat(InteractionQuery.neverAnswered().outcome())
                .contains(InteractionQuery.Outcome.FAILED);
        assertThat(InteractionQuery.forOperation(OperationId.of("GET /pets")).operation())
                .contains(OperationId.of("GET /pets"));
    }

    @Test
    void queries_combine_without_changing_each_other() {
        InteractionQuery errors = InteractionQuery.serverErrors();
        InteractionQuery errorsFromOne = errors.andOperation(OperationId.of("GET /pets"))
                .limitedTo(10);

        assertThat(errorsFromOne.statusClass()).contains(5);
        assertThat(errorsFromOne.operation()).contains(OperationId.of("GET /pets"));
        assertThat(errorsFromOne.limit()).contains(10);
        assertThat(errorsFromOne.isUnfiltered()).isFalse();
        assertThat(errors.operation())
                .describedAs("a query is a value: keeping one and adding to it must not change it")
                .isEmpty();
    }

    @Test
    void an_impossible_status_code_status_class_or_limit_is_refused() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> InteractionQuery.withStatus(99))
                .withMessageContaining("between 100 and 599");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> InteractionQuery.all().andStatusClass(7))
                .withMessageContaining("first digit");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> InteractionQuery.all().limitedTo(0))
                .withMessageContaining("asking for none");
    }
}
