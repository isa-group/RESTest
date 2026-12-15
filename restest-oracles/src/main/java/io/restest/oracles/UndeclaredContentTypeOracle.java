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
import io.restest.core.schema.CanonicalSchema;
import java.util.Map;
import java.util.Optional;

/**
 * Reports a reply with a body, to a status code the document declares, whose {@code Content-Type}
 * that code does not declare, or that has none. Such a reply is not judged, and not reported, on
 * an operation read in part, for {@link WhyNotJudged#READ_IN_PART}, or else when the code declares
 * no type, for {@link WhyNotJudged#NO_CONTENT_TYPE_DECLARED}. Types are compared without case or
 * parameters; a declared {@code type/*} covers its subtypes, and a declared <code>*&#47;*</code>
 * every reply. {@code application/problem+json} does not match {@code application/json}. A server
 * error, a code outside 100 to 599, a reply to an operation not in the model, and one to a request
 * whose body went under a media type the operation does not accept are left alone.
 */
public final class UndeclaredContentTypeOracle extends SaysWhyNot {

    private static final String ANYTHING = "*/*";

    private static final int LONGEST_QUOTED = 100;

    public UndeclaredContentTypeOracle() {
    }

    @Override
    public String name() {
        return "undeclared-content-type";
    }

    @Override
    public String description() {
        return "reports a reply with a body whose content type the document does not declare for "
                + "its status code, below 500";
    }

    @Override
    public FaultCategory kind() {
        return RestestFault.UNDECLARED_CONTENT_TYPE;
    }

    @Override
    public String what() {
        return "the content type";
    }

    @Override
    Judgement judgement(Interaction interaction, ApiModel api) {
        return interaction.response()
                .filter(ResponseSchemaOracle::hasBody)
                .flatMap(response -> HeldToTheDocument.operationFor(interaction, response, api)
                        .map(operation -> judgement(interaction, response, operation, api)))
                .orElse(Judgement.NOTHING);
    }

    private Judgement judgement(Interaction interaction, HttpResponseRecord response,
            Operation operation, ApiModel api) {
        Optional<ResponseModel> answered = operation.responseFor(response.statusCode());
        if (answered.isEmpty()) {
            return Judgement.NOTHING;
        }
        ResponseModel declared = answered.get();
        Map<String, CanonicalSchema> types = declared.content();
        if (types.containsKey(ANYTHING)) {
            return Judgement.NOTHING;
        }
        Optional<String> said = HeldToTheDocument.contentType(
                response.headerValues("Content-Type"));
        if (said.isPresent() && declared.declaredContentTypeFor(said.get()).isPresent()) {
            return Judgement.NOTHING;
        }
        if (api.readInPart(operation.id())) {
            return Judgement.couldNot(WhyNotJudged.READ_IN_PART);
        }
        if (types.isEmpty()) {
            return Judgement.couldNot(WhyNotJudged.NO_CONTENT_TYPE_DECLARED);
        }
        String contentTypeClause = said
                .map(value -> " as " + quoted(value) + ", which the document does not "
                        + "declare for that status; it declares ")
                .orElse(" with a body and no Content-Type; the document declares ");
        return Judgement.of(Finding.of(kind(), interaction,
                "the API answered " + response.statusCode() + contentTypeClause
                        + String.join(", ", types.keySet())));
    }

    /**
     * {@code value} with each control and format character replaced by {@code ?}. A value over
     * {@code LONGEST_QUOTED} code points is cut there and followed by {@code ...}.
     */
    static String quoted(String value) {
        StringBuilder written = new StringBuilder();
        value.codePoints().limit(LONGEST_QUOTED).forEach(codePoint ->
                written.appendCodePoint(Character.isISOControl(codePoint)
                        || Character.getType(codePoint) == Character.FORMAT ? '?' : codePoint));
        if (value.codePointCount(0, value.length()) > LONGEST_QUOTED) {
            written.append("...");
        }
        return written.toString();
    }
}
