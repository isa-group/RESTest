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

import io.restest.core.execution.Interaction;
import io.restest.core.model.ApiModel;
import io.restest.core.oracle.Finding;
import io.restest.core.oracle.Oracle;
import io.restest.core.oracle.WfcFault;
import java.util.List;
import java.util.Locale;

/**
 * Reports an attempt that {@linkplain Interaction#timedOutWaitingForAReply() timed out waiting
 * for a reply}, as {@link WfcFault#SECURITY_CALL_TIMEOUT}: the request went out on a connection
 * open to the API, and no status line came back. A reply whose status line arrived, however long
 * the rest took, and a connection not made in time are left alone.
 */
public final class NoReplyInTimeOracle implements Oracle {

    public NoReplyInTimeOracle() {
    }

    @Override
    public String name() {
        return "no-reply-in-time";
    }

    @Override
    public String description() {
        return "reports a request that got no reply, on a connection open to the API, before "
                + "RESTest stopped waiting";
    }

    @Override
    public List<Finding> judge(Interaction interaction, ApiModel api) {
        if (interaction.timedOutWaitingForAReply()) {
            return List.of(Finding.of(WfcFault.SECURITY_CALL_TIMEOUT, interaction,
                    "no reply within " + elapsedText(interaction) + ": a connection to the API was "
                            + "open, and RESTest stopped waiting before a reply's status line and "
                            + "headers came back"));
        }
        return List.of();
    }

    private static String elapsedText(Interaction interaction) {
        return String.format(Locale.ROOT, "%.1fs", interaction.elapsed().toMillis() / 1000.0);
    }
}
