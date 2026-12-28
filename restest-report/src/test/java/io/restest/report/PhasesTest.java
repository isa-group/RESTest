package io.restest.report;

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.event.RunEvent;
import io.restest.core.execution.TestCase;
import io.restest.core.model.OperationId;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PhasesTest {

    private static final Instant START = Instant.parse("2026-09-23T10:00:00Z");

    private final Phases phases = new Phases();

    @Test
    void a_phase_counts_its_requests_replies_and_operations_answering_2xx() {
        TestCase listPets = testCase("GET /pets");
        TestCase addPet = testCase("POST /pets");
        TestCase getPet = testCase("GET /pets/{petId}");

        phases.on(new RunEvent.PhaseStarted(START, "opening lap"));
        planned(listPets, addPet, getPet);
        phases.on(new RunEvent.InteractionCompleted(START, Runs.answering(listPets, 200)));
        phases.on(new RunEvent.InteractionCompleted(START, Runs.answering(addPet, 201)));
        phases.on(new RunEvent.InteractionCompleted(START, Runs.answering(getPet, 404)));
        phases.on(new RunEvent.PhaseFinished(START.plusMillis(900), "opening lap", false));

        Phases.Phase lap = phases.all().get(0);
        assertThat(lap.name()).isEqualTo("opening lap");
        assertThat(lap.requests()).isEqualTo(3);
        assertThat(lap.operations()).isEqualTo(3);
        assertThat(lap.operationsAnswering2xx()).isEqualTo(2);
        assertThat(lap.repliesByClass()).containsExactly(Map.entry("2xx", 2), Map.entry("4xx", 1));
        assertThat(lap.elapsed()).isEqualTo(Duration.ofMillis(900));
        assertThat(lap.cutShort()).isFalse();
    }

    @Test
    void a_late_answer_counts_where_it_was_sent() {
        TestCase slow = testCase("POST /pets");
        TestCase afterwards = testCase("GET /pets");

        phases.on(new RunEvent.PhaseStarted(START, "opening lap"));
        planned(slow);
        phases.on(new RunEvent.PhaseFinished(START.plusSeconds(2), "opening lap", false));
        planned(afterwards);
        phases.on(new RunEvent.InteractionCompleted(START, Runs.answering(afterwards, 200)));
        phases.on(new RunEvent.InteractionCompleted(START, Runs.answering(slow, 201)));

        Phases.Phase lap = phases.all().get(0);
        assertThat(lap.requests())
                .describedAs("the request sent after the stretch ended is not one of its own")
                .isEqualTo(1);
        assertThat(lap.operationsAnswering2xx())
                .describedAs("the slow answer arrived late and still belongs to the stretch")
                .isEqualTo(1);
    }

    @Test
    void a_phase_still_open_when_the_run_finishes_was_cut_short() {
        phases.on(new RunEvent.PhaseStarted(START, "opening lap"));
        planned(testCase("GET /pets"));
        phases.on(new RunEvent.RunFinished(START.plusSeconds(5), Duration.ofSeconds(5),
                Runs.engine()));

        Phases.Phase lap = phases.all().get(0);
        assertThat(lap.cutShort()).isTrue();
        assertThat(lap.elapsed()).isEqualTo(Duration.ofSeconds(5));
        assertThat(lap.operationsAnswering2xx()).isZero();
    }

    @Test
    void no_reply_is_counted_apart() {
        TestCase refused = testCase("GET /pets");

        phases.on(new RunEvent.PhaseStarted(START, "opening lap"));
        planned(refused);
        phases.on(new RunEvent.InteractionCompleted(START, Runs.neverAnswering(refused)));
        phases.on(new RunEvent.PhaseFinished(START, "opening lap", false));

        Phases.Phase lap = phases.all().get(0);
        assertThat(lap.repliesByClass()).containsExactly(Map.entry("noReply", 1));
    }

    @Test
    void requests_outside_any_phase_belong_to_none() {
        TestCase outside = testCase("GET /pets");

        planned(outside);
        phases.on(new RunEvent.InteractionCompleted(START, Runs.answering(outside, 200)));
        phases.on(new RunEvent.FaultFound(START, Runs.fellOver()));
        phases.on(Runs.started(START));

        assertThat(phases.all()).isEmpty();
    }

    @Test
    void a_new_phase_cuts_short_the_one_before() {
        phases.on(new RunEvent.PhaseStarted(START, "first"));
        phases.on(new RunEvent.PhaseStarted(START.plusSeconds(1), "second"));
        phases.on(new RunEvent.PhaseFinished(START.plusSeconds(2), "first", false));
        phases.on(new RunEvent.PhaseFinished(START.plusSeconds(3), "second", false));

        List<Phases.Phase> all = phases.all();
        assertThat(all).extracting(Phases.Phase::name).containsExactly("first", "second");
        assertThat(all.get(0).cutShort()).isTrue();
        assertThat(all.get(0).elapsed()).isEqualTo(Duration.ofSeconds(1));
        assertThat(all.get(1).cutShort())
                .describedAs("the late end of the first is not taken for the end of the second")
                .isFalse();
        assertThat(all.get(1).elapsed()).isEqualTo(Duration.ofSeconds(2));
    }

    private void planned(TestCase... testCases) {
        for (TestCase testCase : testCases) {
            phases.on(new RunEvent.TestCasePlanned(START, testCase));
        }
    }

    private static TestCase testCase(String operation) {
        return TestCase.of(OperationId.of(operation), List.of());
    }
}
