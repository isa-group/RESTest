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
package io.restest.gen;

import io.restest.core.gen.ValueProvider;
import java.util.Objects;

/**
 * One way of building requests, ready to run, and its share of the run.
 *
 * <p>Every request belongs to one strategy. An ordinary one builds requests meant to work; one that
 * pushes at the API builds them from awkward values, for which a refusal is a fair answer; one that
 * mutates sends again a request the API accepted with one thing changed; one that sends series
 * makes a creation the first request of a series about the thing created.
 *
 * @param share its weight against the shares of the other strategies of the run
 * @param mutatesAccepted whether it changes accepted requests; values build its request when there
 *     is nothing to change
 * @param sendsSequences whether a creation it builds starts a series, every step of which values
 *     build
 */
public record Strategy(String name, int share, boolean pushesAtTheApi, ValueProvider values,
        boolean mutatesAccepted, boolean sendsSequences) {

    public Strategy {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(values, "values");
        if (name.isBlank()) {
            throw new IllegalArgumentException("a strategy has a name, which a report prints");
        }
        if (share <= 0) {
            throw new IllegalArgumentException("a strategy given none of the time would never run, "
                    + "so leaving it out is the way to say that: " + name + " asked for " + share);
        }
    }

    /** A strategy that neither mutates nor sends series. */
    public Strategy(String name, int share, boolean pushesAtTheApi, ValueProvider values) {
        this(name, share, pushesAtTheApi, values, false, false);
    }

    /** A strategy that sends no series. */
    public Strategy(String name, int share, boolean pushesAtTheApi, ValueProvider values,
            boolean mutatesAccepted) {
        this(name, share, pushesAtTheApi, values, mutatesAccepted, false);
    }

    /** Whether it is ordinary: it does not push, change accepted requests or send series. */
    public boolean isOrdinary() {
        return !pushesAtTheApi && !mutatesAccepted && !sendsSequences;
    }
}
