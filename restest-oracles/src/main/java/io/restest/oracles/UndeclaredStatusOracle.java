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
import io.restest.core.model.Operation;
import io.restest.core.model.ResponseModel;
import io.restest.core.oracle.FaultCategory;
import io.restest.core.oracle.Finding;
import io.restest.core.oracle.RestestFault;
import io.restest.core.oracle.WhyNotJudged;
import java.util.stream.Collectors;

/**
 * Reports a reply whose status code the document does not declare for its operation, by number,
 * by range such as {@code 4XX}, or by {@code default}. Such a reply is not judged, and not
 * reported, on an operation read in part, for {@link WhyNotJudged#READ_IN_PART}, or else on one
 * that declares no reply, for {@link WhyNotJudged#NO_REPLY_DECLARED}. A server error, a code
 * outside 100 to 599, a reply to an operation not in the model, and one to a request whose body
 * went under a media type the operation does not accept are left alone.
 */
public final class UndeclaredStatusOracle extends SaysWhyNot {

    public UndeclaredStatusOracle() {
    }

    @Override
    public String name() {
        return "undeclared-status-code";
    }

    @Override
    public String description() {
        return "reports a reply whose status code, below 500, the document does not declare for "
                + "the operation";
    }

    @Override
    public FaultCategory kind() {
        return RestestFault.UNDECLARED_STATUS_CODE;
    }

    @Override
    public String what() {
        return "the status code";
    }

    @Override
    Judgement judgement(Interaction interaction, ApiModel api) {
        return interaction.response()
                .flatMap(response -> HeldToTheDocument.operationFor(interaction, response, api)
                        .map(operation -> judgement(interaction, response, operation, api)))
                .orElse(Judgement.NOTHING);
    }

    private Judgement judgement(Interaction interaction, HttpResponseRecord response,
            Operation operation, ApiModel api) {
        if (operation.responseFor(response.statusCode()).isPresent()) {
            return Judgement.NOTHING;
        }
        if (api.readInPart(operation.id())) {
            return Judgement.couldNot(WhyNotJudged.READ_IN_PART);
        }
        if (operation.responses().isEmpty()) {
            return Judgement.couldNot(WhyNotJudged.NO_REPLY_DECLARED);
        }
        return Judgement.of(Finding.of(kind(), interaction,
                "the API answered " + response.statusCode() + ", which the document does not "
                        + "declare for this operation; it declares " + declared(operation)));
    }

    private static String declared(Operation operation) {
        return operation.responses().stream()
                .map(ResponseModel::status)
                .collect(Collectors.joining(", "));
    }
}
