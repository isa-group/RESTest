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
import io.restest.core.execution.StatusCodes;
import io.restest.core.model.ApiModel;
import io.restest.core.oracle.Finding;
import io.restest.core.oracle.Oracle;
import io.restest.core.oracle.WfcFault;
import java.util.List;

/**
 * Reports every reply from 502 to 599, whatever was sent and whether or not the document declares
 * the code, as {@link WfcFault#HTTP_OTHER_STATUS_5XX}. 500 is left to {@link ServerErrorOracle},
 * and 501 to {@link NotImplementedOracle}.
 */
public final class OtherServerErrorOracle implements Oracle {

    private static final int FIRST_REPORTED = 502;

    public OtherServerErrorOracle() {
    }

    @Override
    public String name() {
        return "other-server-error";
    }

    @Override
    public String description() {
        return "reports an API that answered a server error other than 500 and 501, such as 503";
    }

    @Override
    public List<Finding> judge(Interaction interaction, ApiModel api) {
        return interaction.response()
                .map(HttpResponseRecord::statusCode)
                .filter(code -> StatusCodes.isServerError(code) && code >= FIRST_REPORTED)
                .map(code -> List.of(Finding.of(WfcFault.HTTP_OTHER_STATUS_5XX, interaction,
                        "the API answered " + code + ", a server error other than 500: "
                                + "something in it, or in front of it, failed while handling "
                                + "this request")))
                .orElseGet(List::of);
    }
}
