package io.restest.oracles;

import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.restest.core.model.OperationId;
import io.restest.core.oracle.Finding;
import io.restest.core.oracle.WfcFault;
import io.restest.core.oracle.WhyNotJudged;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class JudgementTest {

    private static final Finding FELL_OVER = Finding.of(WfcFault.HTTP_STATUS_500,
            Attempts.answered(OperationId.of("GET /pets"), "/pets", 500, "application/json", "{}"),
            "the API answered 500");

    @Test
    void a_judgement_with_findings_cannot_have_a_reason_not_judged() {
        assertThatIllegalArgumentException().isThrownBy(() -> new Judgement(List.of(FELL_OVER),
                Optional.of(WhyNotJudged.NO_SHAPE_DECLARED)));
    }
}
