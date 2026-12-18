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

import io.restest.core.event.EventStream;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Semaphore;

/**
 * The clock of the computer, for a test to override a method of. Each one it does not override is
 * that of {@link WaitingClock#system()}.
 */
abstract class ComputerClock implements WaitingClock {

    private final WaitingClock computer = WaitingClock.system();

    @Override
    public Instant instant() {
        return computer.instant();
    }

    @Override
    public long nanoTime() {
        return computer.nanoTime();
    }

    @Override
    public void sleep(Duration length) throws InterruptedException {
        computer.sleep(length);
    }

    @Override
    public boolean tryAcquire(Semaphore semaphore, int permits, Duration atMost)
            throws InterruptedException {
        return computer.tryAcquire(semaphore, permits, atMost);
    }

    @Override
    public boolean awaitDelivery(EventStream events, Duration atMost) {
        return computer.awaitDelivery(events, atMost);
    }
}
