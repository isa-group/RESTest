package io.restest.cli;

import static io.restest.cli.RunLoopScenario.WORK_AHEAD;
import static io.restest.cli.RunLoopScenario.answered;

import io.restest.core.exec.EngineStatistics;
import io.restest.core.exec.HttpEngine;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.TestCase;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;

// Answers every request 401 before the call that sends it returns, except the first list of
// shelters, whose 401 comes inside the call that sends the last request.
final class RefusingInsideTheCall implements HttpEngine {

    private final int last;
    private final WaitingClock clock;
    private final CompletableFuture<Interaction> shelters = new CompletableFuture<>();
    private Interaction toTheShelters;
    private int sent;

    RefusingInsideTheCall(int last, WaitingClock clock) {
        this.last = last;
        this.clock = clock;
    }

    @Override
    public CompletableFuture<Interaction> sendAsync(TestCase testCase,
            HttpRequestRecord request) {
        sent++;
        Interaction refusal = answered(testCase, request, 401, List.of(), "[]",
                clock.instant());
        if (toTheShelters == null && testCase.operation().value().equals("listShelters")) {
            toTheShelters = refusal;
            return shelters;
        }
        if (sent == last) {
            shelters.complete(toTheShelters);
        }
        return CompletableFuture.completedFuture(refusal);
    }

    @Override
    public EngineStatistics statistics() {
        return new EngineStatistics(sent, Duration.ofSeconds(1), Duration.ZERO, Duration.ZERO,
                1, WORK_AHEAD);
    }

    @Override
    public void holdFor(Duration howLong) {
    }

    @Override
    public void dropWhatIsHeld() {
    }

    @Override
    public void close() {
    }
}
