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

/** The engine a run really uses, for a test to override the one method that goes differently. */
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
