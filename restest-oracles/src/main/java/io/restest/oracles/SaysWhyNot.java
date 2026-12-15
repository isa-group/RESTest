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
import io.restest.core.oracle.FaultCategory;
import io.restest.core.oracle.Finding;
import io.restest.core.oracle.Oracle;
import java.util.List;

/**
 * An oracle that says why when it cannot judge a reply. A subclass implements {@link #judgement}
 * alone: {@link #judge} returns its findings, and {@link OracleListener} announces its reason.
 */
abstract class SaysWhyNot implements Oracle {

    /** The kind of fault this oracle reports; a report names the oracle by it. */
    public abstract FaultCategory kind();

    /** What this oracle looks at, as a report puts it before "of 12 replies": {@code the shape}. */
    public abstract String what();

    abstract Judgement judgement(Interaction interaction, ApiModel api);

    @Override
    public List<Finding> judge(Interaction interaction, ApiModel api) {
        return judgement(interaction, api).findings();
    }
}
