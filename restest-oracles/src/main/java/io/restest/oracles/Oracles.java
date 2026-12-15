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

import io.restest.core.oracle.Oracle;
import io.restest.core.settings.CheckSettings;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.ServiceLoader;

/**
 * Lists the oracles: those RESTest ships, each behind a switch of {@link CheckSettings}, or every
 * one a {@link ServiceLoader} finds.
 */
public final class Oracles {

    private Oracles() {
    }

    /**
     * The oracles RESTest ships that {@code switches} leave on, ordered by the code of the fault
     * each reports. An oracle switched off is not in the list.
     */
    public static List<Oracle> standard(CheckSettings switches) {
        List<Oracle> on = new ArrayList<>();
        if (switches.internalServerError()) {
            on.add(new ServerErrorOracle());
        }
        if (switches.otherServerError()) {
            on.add(new OtherServerErrorOracle());
        }
        if (switches.replyOffSchema()) {
            on.add(new ResponseSchemaOracle());
        }
        if (switches.notImplemented()) {
            on.add(new NotImplementedOracle());
        }
        if (switches.invalidDataAccepted()) {
            on.add(new InvalidDataAcceptedOracle());
        }
        if (switches.noReplyInTime()) {
            on.add(new NoReplyInTimeOracle());
        }
        if (switches.undeclaredStatusCode()) {
            on.add(new UndeclaredStatusOracle());
        }
        if (switches.undeclaredContentType()) {
            on.add(new UndeclaredContentTypeOracle());
        }
        return List.copyOf(on);
    }

    /** Every oracle a {@link ServiceLoader} finds, RESTest's own included, ordered by name. */
    public static List<Oracle> discovered() {
        List<Oracle> found = new ArrayList<>();
        ServiceLoader.load(Oracle.class).forEach(found::add);
        found.sort(Comparator.comparing(Oracle::name));
        return List.copyOf(found);
    }
}
