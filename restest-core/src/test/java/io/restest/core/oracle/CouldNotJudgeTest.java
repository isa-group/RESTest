package io.restest.core.oracle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.restest.core.event.RunEvent;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.HttpResponseRecord;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.TestCase;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.OperationId;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class CouldNotJudgeTest {

    private static final CouldNotJudge NO_SHAPE = new CouldNotJudge(
            WfcFault.SCHEMA_INVALID_RESPONSE, "the shape", WhyNotJudged.NO_SHAPE_DECLARED);

    @Test
    void could_not_judge_refuses_a_blank_what() {
        assertThatIllegalArgumentException().isThrownBy(() -> new CouldNotJudge(
                WfcFault.SCHEMA_INVALID_RESPONSE, " ", WhyNotJudged.NO_SHAPE_DECLARED));
    }

    @Test
    void every_why_not_judged_has_its_own_word_and_in_words() {
        assertThat(WhyNotJudged.values()).allSatisfy(why -> {
            assertThat(why.word()).matches("[a-z][A-Za-z0-9]*");
            assertThat(why.inWords()).isNotBlank();
        });
        assertThat(Arrays.stream(WhyNotJudged.values()).map(WhyNotJudged::word))
                .doesNotHaveDuplicates();
        assertThat(WhyNotJudged.NO_SHAPE_DECLARED.word()).isEqualTo("noShapeDeclared");
        assertThat(WhyNotJudged.NO_SHAPE_DECLARED.inWords())
                .isEqualTo("the document gives no shape");
    }

    @Test
    void reply_not_judged_copies_the_checks_it_is_given() {
        List<CouldNotJudge> checks = new ArrayList<>(List.of(NO_SHAPE));

        RunEvent.ReplyNotJudged announced = new RunEvent.ReplyNotJudged(Instant.EPOCH,
                interaction(), checks);
        checks.clear();

        assertThat(announced.checks()).containsExactly(NO_SHAPE);
    }

    @Test
    void reply_not_judged_refuses_an_empty_list_of_checks() {
        assertThatIllegalArgumentException().isThrownBy(() -> new RunEvent.ReplyNotJudged(
                Instant.EPOCH, interaction(), List.of()));
    }

    private static Interaction interaction() {
        return Interaction.answered(TestCase.of(OperationId.of("GET /pets"), List.of()),
                HttpRequestRecord.of(HttpMethod.GET, "https://api.example/pets"),
                HttpResponseRecord.of(200), Instant.EPOCH, Duration.ofMillis(9));
    }
}
