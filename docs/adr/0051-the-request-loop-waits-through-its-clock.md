# ADR-0051: The request loop waits through the clock it is given

**Status:** Accepted
**Date:** 2026-12-17

## Context

`RunLoop`, the request loop, reads the time and also stops its thread: for room for a request, for the
reports, for a wait the API asked for, for a rate. It did both with the computer itself:
`Instant.now()`, `System.nanoTime()`, `Thread.sleep` and waits with a limit on a `Semaphore`.

- A test of a wait lasted as long as the wait. `RunLoopTest` took 98.5 s for 59 tests, measured on
  17 December 2026 on a laptop with 18 processors.
- Its limits had to leave a margin for slow machines, such as 10 s for something that takes 50 ms.
- `Scheduler`, `ToldToWait` and `RefusedOpeningLap` already received an `InstantSource`. It tells the
  time, and cannot wait.

## Decision

**The loop receives a `WaitingClock`: an `InstantSource` that also waits.** It is an interface, internal
to `restest-cli`.

- **What it has:** the time, a monotonic reading, a sleep, a wait for permits of a semaphore, and a wait
  for the reports. Nothing the loop does not use.
- **In a run,** `WaitingClock.system()` delegates each one to Java or to the stream of events. The waits
  are those the loop made before.
- **The steps of the opening lap keep the monotonic reading,** so that a change of the hour of the
  computer does not make one longer or shorter.
- **One clock for the loop, the scheduler and the watchers.** `RunCommand` receives it, and hands it to
  the loop, the scheduler, the opening lap, the waits the API asks for, and the stop from outside, which
  notes its moment by it. The HTTP engine keeps its own: it measures idle time, and says when each
  request was sent. Other parts of a run read the computer's clock too.
- **The simulation is test code.** In `RunLoopTest` a wait moves the time to the next thing due, an answer
  or the end of the wait, and runs it. Time moves only once the thread of the reports has nothing left
  to do, or waits for the time itself.

## Consequences

- `RunLoopTest` takes 7.8 s for 69 tests, on the same laptop.
- In the prototype that led to this decision, the 59 tests took 5.4 to 5.9 s in three runs, and 5.8 to
  6.8 s in five runs with twice as many busy threads as processors. None failed. It still waited in real
  time for two slow listeners, and one of its assertions was weaker.
- A test says exactly when something happens, and no longer depends on how fast the machine is.
- Answers no longer arrive on other threads in those tests. Some tests keep real time and real threads,
  among them four of `RunLoopTest`, for a run with several requests in flight, a wait an answer asks for
  and runs stopped while answers arrive; `WaitingClockTest`, for the waits of `WaitingClock.system()`;
  and the tests that run whole commands, in 23 classes.
- Production has one interface more, and the loop must wait through it. A wait made directly on the
  thread would make the tests slow again, or stop them.
- ADR-0050 leaves `restest-cli` out of the mutation gate because `RunLoopTest` waited over 80 s. That
  reason is gone. The tests that run whole commands still run in real time, and what the gate would cost
  is not measured.

## Alternatives considered

| Alternative | Rejected because |
|---|---|
| Only an `InstantSource` | the thread still stops for real, so another thread has to guess when the loop waits and move the time then. In a simple prototype, 52 of the 59 tests failed in each of three runs: the time moved while the loop was still waking up |
| The same tests with shorter waits | margins shrink with the waits, so slow machines fail more often, and the time is still real |
| A clock that runs faster than real time | a wait of 1 ms of real time becomes many of the run, so nothing can be checked exactly |
| The steps of the opening lap measured with the hour | it changes what a run does when the hour of the computer changes during a step |
