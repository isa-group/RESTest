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

import io.restest.core.event.Unauthorized;
import java.time.InstantSource;
import java.util.Objects;
import java.util.Optional;

/**
 * Says whether the API answered 401 to every request of a run's opening lap, so that the run can
 * stop instead of collecting the same refusal until its time is up. A status other than 401, from
 * the lap or after it, and a request of the lap with no reply make the decision no, if they come
 * before it is given: the run can still learn something. A lap that sent nothing is never refused.
 *
 * <p>Any thread may call it. {@link RunLoop} tells it of each answer on the thread the answer
 * arrives on, not through the announcements, which reach their listeners later.
 */
final class RefusedOpeningLap {

    private final InstantSource clock;
    private final Object lock = new Object();

    // Everything below but the decision is read and written holding the lock.
    private long lapRequests;
    private boolean lapOver;
    private long lapSettled;
    private boolean somethingElseCameBack;

    // The decision about the refusal, read without the lock: once it is given, lapIsOver, settled
    // and refused take none.
    private volatile Decision decision;

    private RefusedOpeningLap(boolean asked, InstantSource clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
        this.decision = asked ? Decision.NOT_GIVEN : Decision.NO;
    }

    /**
     * Watches the opening lap of a run, whose {@code clock} dates the refusal.
     *
     * @param asked whether the run stops when the API refuses its opening lap; if not, the decision
     *     is no from the start
     */
    static RefusedOpeningLap watching(boolean asked, InstantSource clock) {
        return new RefusedOpeningLap(asked, clock);
    }

    /** A request of the opening lap is about to be sent. */
    void sentInTheLap() {
        synchronized (lock) {
            lapRequests++;
        }
    }

    /** The opening lap has sent all it will. Calling it again changes nothing. */
    void lapIsOver() {
        if (decision.given()) {
            return;
        }
        synchronized (lock) {
            lapOver = true;
        }
    }

    /** A request settled, with the status of its reply, or empty when no reply came. */
    void settled(Optional<Integer> statusCode, boolean inTheLap) {
        if (decision.given()) {
            return;
        }
        synchronized (lock) {
            if (inTheLap) {
                lapSettled++;
                if (statusCode.isEmpty()) {
                    somethingElseCameBack = true;
                }
            }
            if (statusCode.isPresent() && statusCode.get() != 401) {
                somethingElseCameBack = true;
            }
            // The decision can only be no now, so it is given at once, not when the lap is over.
            if (somethingElseCameBack && !decision.given()) {
                decision = Decision.NO;
            }
        }
    }

    /**
     * The refusal, when the API refused the whole opening lap. Empty otherwise, and until the
     * decision is given: at the first call once the lap is over and every request of it has
     * settled, or as soon as it can only be no. A given decision never changes.
     */
    Optional<Unauthorized> refused() {
        Decision current = decision;
        if (current.given()) {
            return current.refusal();
        }
        synchronized (lock) {
            if (!decision.given() && lapOver && lapSettled >= lapRequests) {
                decision = lapRequests > 0 && !somethingElseCameBack
                        ? new Decision(true,
                                Optional.of(new Unauthorized(clock.instant(), lapRequests)))
                        : Decision.NO;
            }
            return decision.refusal();
        }
    }

    // Not given yet, given as no, or given as a refusal, which only a decision given can hold.
    private record Decision(boolean given, Optional<Unauthorized> refusal) {

        static final Decision NOT_GIVEN = new Decision(false, Optional.empty());
        static final Decision NO = new Decision(true, Optional.empty());

        Decision {
            Objects.requireNonNull(refusal, "refusal");
            if (!given && refusal.isPresent()) {
                throw new IllegalArgumentException("a refusal comes only with a decision given");
            }
        }
    }
}
