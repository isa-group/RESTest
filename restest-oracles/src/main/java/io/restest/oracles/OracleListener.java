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
package io.restest.oracles;

import io.restest.core.event.EventStream;
import io.restest.core.event.RunEvent;
import io.restest.core.event.RunListener;
import io.restest.core.model.ApiModel;
import io.restest.core.oracle.CouldNotJudge;
import io.restest.core.oracle.Finding;
import io.restest.core.oracle.Oracle;
import io.restest.core.settings.CheckSettings;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Puts each finished attempt to every oracle in turn, and announces the faults they find and, once
 * per reply, the oracles that could not judge it. An oracle that throws a {@link RuntimeException}
 * or a {@link LinkageError} is counted, and the oracles after it still judge the attempt; any other
 * error propagates.
 */
public final class OracleListener implements RunListener {

    private final ApiModel api;
    private final List<Oracle> oracles;
    private final EventStream events;
    private final Clock clock;
    private final AtomicLong failures = new AtomicLong();
    private final Set<String> failedRules = ConcurrentHashMap.newKeySet();

    /** A listener judging with {@link Oracles#standard(CheckSettings)}, on the UTC clock. */
    public static OracleListener standard(ApiModel api, CheckSettings switches,
            EventStream events) {
        return new OracleListener(api, Oracles.standard(switches), events, Clock.systemUTC());
    }

    public OracleListener(ApiModel api, List<Oracle> oracles, EventStream events, Clock clock) {
        this.api = Objects.requireNonNull(api, "api");
        this.oracles = List.copyOf(oracles);
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** The oracles, in the order each attempt is put to them. */
    public List<Oracle> oracles() {
        return oracles;
    }

    /**
     * How many times an oracle threw a {@link RuntimeException} or a {@link LinkageError} while
     * judging an attempt: one that throws on every reply counts once per reply.
     * {@link #rulesThatFailed()} counts the oracles.
     */
    public long failures() {
        return failures.get();
    }

    /** How many distinct oracles {@link #failures()} counts, told apart by class. */
    public int rulesThatFailed() {
        return failedRules.size();
    }

    @Override
    public void on(RunEvent event) {
        if (!(event instanceof RunEvent.InteractionCompleted completed)) {
            return;
        }
        List<CouldNotJudge> couldNot = null;
        for (Oracle oracle : oracles) {
            try {
                if (oracle instanceof SaysWhyNot saysWhy) {
                    Judgement judgement = saysWhy.judgement(completed.interaction(), api);
                    announce(judgement.findings());
                    if (judgement.notJudged().isPresent()) {
                        if (couldNot == null) {
                            couldNot = new ArrayList<>();
                        }
                        couldNot.add(new CouldNotJudge(saysWhy.kind(), saysWhy.what(),
                                judgement.notJudged().get()));
                    }
                } else {
                    announce(oracle.judge(completed.interaction(), api));
                }
            } catch (RuntimeException | LinkageError itFailed) {
                // Caught per oracle, so that the oracles after it still judge the attempt.
                // LinkageError too, as EventStream catches it: an oracle whose library lacks a
                // class throws one.
                failures.incrementAndGet();
                // By class, since an oracle that threw may throw again from name().
                failedRules.add(oracle.getClass().getName());
            }
        }
        // One announcement per reply, after every oracle. An oracle that threw is not in it: it
        // is counted above, as a failure of RESTest, which changes how the run ends.
        if (couldNot != null) {
            events.publish(new RunEvent.ReplyNotJudged(clock.instant(), completed.interaction(),
                    couldNot));
        }
    }

    private void announce(List<Finding> findings) {
        for (Finding finding : findings) {
            events.publish(new RunEvent.FaultFound(clock.instant(), finding));
        }
    }
}
