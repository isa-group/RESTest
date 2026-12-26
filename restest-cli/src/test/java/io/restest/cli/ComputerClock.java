package io.restest.cli;

import io.restest.core.event.EventStream;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Semaphore;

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
