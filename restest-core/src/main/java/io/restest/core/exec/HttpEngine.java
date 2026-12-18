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
package io.restest.core.exec;

import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.TestCase;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/**
 * Sends requests to the API under test. What goes wrong on the network, such as a refused
 * connection, a timeout or a reply cut short, is the outcome of an {@link Interaction}, never an
 * exception.
 *
 * <p>An engine limits how many requests are in flight at once, and moves that limit itself between
 * {@link EngineSettings#minConcurrency()} and {@link EngineSettings#maxConcurrency()}. Any number
 * of threads may use it, and a process may have several engines.
 */
public interface HttpEngine extends AutoCloseable {

    /**
     * Hands a request over and returns at once. The request may wait in the engine: for room among
     * those in flight, for its turn under a rate limit, or for a hold to end. The future completes
     * with the interaction, or exceptionally if the engine itself fails.
     *
     * @throws IllegalStateException if the engine is closed
     */
    CompletableFuture<Interaction> sendAsync(TestCase testCase, HttpRequestRecord request);

    /**
     * Sends a request and waits for its interaction.
     *
     * @throws IllegalStateException if the engine is closed
     */
    default Interaction send(TestCase testCase, HttpRequestRecord request) {
        return sendAsync(testCase, request).join();
    }

    EngineStatistics statistics();

    /**
     * Sends nothing for {@code howLong} from now, or until a hold in force ends if that is later.
     * Requests in flight are not affected. The limit on requests in flight falls to
     * {@link EngineSettings#minConcurrency()}, and can climb again once the hold is over.
     */
    void holdFor(Duration howLong);

    /**
     * Gives up on every request that a hold or the rate limit makes wait, now or later: each comes
     * back as a transport failure, not sent. One waiting only for room among those in flight still
     * goes.
     */
    void dropWhatIsHeld();

    /**
     * How long a request handed over now would wait for its turn under the rate limit, behind those
     * handed over and not yet sent. A hold and the wait for room are not counted. Zero without a
     * rate limit, which is what this default answers.
     */
    default Duration untilItsTurn() {
        return Duration.ZERO;
    }

    /**
     * Releases connections and threads without waiting for in-flight requests.
     * Requests still awaiting dispatch complete with a transport failure.
     * Await pending responses before closing if needed.
     * Repeated calls have no effect. Closing does not throw.
     */
    @Override
    void close();
}
