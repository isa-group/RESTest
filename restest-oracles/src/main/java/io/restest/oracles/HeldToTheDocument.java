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
import io.restest.core.model.Operation;
import java.util.List;
import java.util.Optional;

/**
 * Finds the operation that {@link UndeclaredStatusOracle} and {@link UndeclaredContentTypeOracle}
 * hold a reply to.
 */
final class HeldToTheDocument {

    private HeldToTheDocument() {
    }

    /**
     * The operation of the attempt, or empty when the reply's status code is outside 100 to 599 or
     * a server error, which other oracles report; when the model has no such operation; or when the
     * request carried a body under a media type the operation does not accept, by name or by range,
     * whatever the case and parameters. An operation read in part is returned like any other.
     */
    static Optional<Operation> operationFor(Interaction interaction, HttpResponseRecord response,
            ApiModel api) {
        int code = response.statusCode();
        if (!StatusCodes.isHttpStatus(code) || StatusCodes.isServerError(code)) {
            return Optional.empty();
        }
        return api.operation(interaction.testCase().operation())
                .filter(operation -> !bodyTypeNotAccepted(interaction, operation));
    }

    /** The first of {@code contentTypes}, or empty when there is none or it is blank. */
    static Optional<String> contentType(List<String> contentTypes) {
        return contentTypes.stream().findFirst().filter(value -> !value.isBlank());
    }

    // RESTest sends a body under a type the operation does not accept to see whether the API
    // refuses it; a document is not expected to describe that refusal.
    private static boolean bodyTypeNotAccepted(Interaction interaction, Operation operation) {
        return interaction.request().body().isPresent()
                && operation.requestBody()
                        .flatMap(accepted -> contentType(
                                interaction.request().headerValues("Content-Type"))
                                .map(mediaType -> accepted.contentFor(mediaType).isEmpty()))
                        .orElse(false);
    }
}
