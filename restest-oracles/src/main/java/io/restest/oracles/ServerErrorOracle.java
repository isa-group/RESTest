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

/**
 * Reports every reply of 500, whatever was sent, as {@link WfcFault#HTTP_STATUS_500}. Other
 * server errors are left to {@link OtherServerErrorOracle}, and 501 to
 * {@link NotImplementedOracle}.
 */
public final class ServerErrorOracle implements Oracle {

    private static final int INTERNAL_SERVER_ERROR = 500;

    public ServerErrorOracle() {
    }

    @Override
    public String name() {
        return "server-error";
    }

    @Override
    public String description() {
        return "reports an API that answered 500, which means it fell over handling the request";
    }

    @Override
    public List<Finding> judge(Interaction interaction, ApiModel api) {
        return interaction.response()
                .filter(response -> response.statusCode() == INTERNAL_SERVER_ERROR)
                .map(response -> List.of(Finding.of(WfcFault.HTTP_STATUS_500, interaction,
                        "the API answered 500, so it fell over while handling this request")))
                .orElseGet(List::of);
    }
}
