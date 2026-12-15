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

import io.restest.core.execution.HttpResponseRecord;
import io.restest.core.execution.Interaction;
import io.restest.core.model.ApiModel;
import io.restest.core.oracle.Finding;
import io.restest.core.oracle.Oracle;
import io.restest.core.oracle.WfcFault;
import java.util.List;

/**
 * Reports every reply of 501 to an operation the document declares, whatever was sent and
 * whether or not the document lists 501 among its replies, as
 * {@link WfcFault#SCHEMA_STATUS_NO_501_IF_IMPLEMENTED}. A 501 to an operation the document does
 * not declare is left alone.
 */
public final class NotImplementedOracle implements Oracle {

    private static final int NOT_IMPLEMENTED = 501;

    public NotImplementedOracle() {
    }

    @Override
    public String name() {
        return "not-implemented";
    }

    @Override
    public String description() {
        return "reports a reply of 501, not implemented, to an operation the document declares";
    }

    @Override
    public List<Finding> judge(Interaction interaction, ApiModel api) {
        return interaction.response()
                .map(HttpResponseRecord::statusCode)
                .filter(code -> code == NOT_IMPLEMENTED)
                .filter(code -> api.operation(interaction.testCase().operation()).isPresent())
                .map(code -> List.of(Finding.of(WfcFault.SCHEMA_STATUS_NO_501_IF_IMPLEMENTED,
                        interaction, "the API answered 501, not implemented, to an operation its "
                                + "document declares")))
                .orElseGet(List::of);
    }
}
