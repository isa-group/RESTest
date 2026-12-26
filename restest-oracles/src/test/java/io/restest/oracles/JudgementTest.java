package io.restest.oracles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.restest.core.model.OperationId;
import io.restest.core.oracle.Finding;
import io.restest.core.oracle.WfcFault;
import io.restest.core.oracle.WhyNotJudged;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class JudgementTest {

    private static final Finding FELL_OVER = Finding.of(WfcFault.HTTP_STATUS_500,
            Attempts.answered(OperationId.of("GET /pets"), "/pets", 500, "application/json", "{}"),
            "the API answered 500");

    @Test
    @DisplayName("a rule that found something wrong with a reply has judged it, so cannot also say "
            + "it could not")
    void a_judgement_with_faults_has_no_reason_it_could_not_judge() {
        assertThatIllegalArgumentException().isThrownBy(() -> new Judgement(List.of(FELL_OVER),
                Optional.of(WhyNotJudged.NO_SHAPE_DECLARED)));
    }

    @Test
    @DisplayName("a judgement is the faults found, or the reason the rule could not judge, or "
            + "neither")
    void a_judgement_is_faults_or_a_reason_or_neither() {
        assertThat(Judgement.of(FELL_OVER).findings()).containsExactly(FELL_OVER);
        assertThat(Judgement.of(FELL_OVER).notJudged()).isEmpty();
        assertThat(Judgement.couldNot(WhyNotJudged.CUT_SHORT).findings()).isEmpty();
        assertThat(Judgement.couldNot(WhyNotJudged.CUT_SHORT).notJudged())
                .contains(WhyNotJudged.CUT_SHORT);
        assertThat(Judgement.NOTHING.findings()).isEmpty();
        assertThat(Judgement.NOTHING.notJudged()).isEmpty();
    }
}
