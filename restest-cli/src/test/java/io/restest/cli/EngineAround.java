package io.restest.cli;

import io.restest.core.exec.EngineSettings;
import io.restest.core.exec.EngineStatistics;
import io.restest.core.exec.HttpEngine;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.TestCase;
import io.restest.exec.OkHttpEngine;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

class EngineAround implements HttpEngine {

    private final HttpEngine real;

    EngineAround(EngineSettings settings) {
        this.real = new OkHttpEngine(settings);
    }

    @Override
    public CompletableFuture<Interaction> sendAsync(TestCase testCase, HttpRequestRecord request) {
        return real.sendAsync(testCase, request);
    }

    @Override
    public void holdFor(Duration howLong) {
        real.holdFor(howLong);
    }

    @Override
    public void dropWhatIsHeld() {
        real.dropWhatIsHeld();
    }

    @Override
    public Duration untilItsTurn() {
        return real.untilItsTurn();
    }

    @Override
    public EngineStatistics statistics() {
        return real.statistics();
    }

    @Override
    public void close() {
        real.close();
    }
}
