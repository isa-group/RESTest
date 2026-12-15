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

import com.networknt.schema.Error;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SchemaRegistryConfig;
import com.networknt.schema.dialect.Dialect;
import com.networknt.schema.dialect.OpenApi30;
import com.networknt.schema.dialect.OpenApi31;
import io.restest.core.json.JsonException;
import io.restest.core.json.JsonText;
import io.restest.core.execution.HttpResponseRecord;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.Payload;
import io.restest.core.model.ApiModel;
import io.restest.core.model.Operation;
import io.restest.core.model.OperationId;
import io.restest.core.model.ResponseModel;
import io.restest.core.oracle.FaultCategory;
import io.restest.core.oracle.Finding;
import io.restest.core.oracle.WfcFault;
import io.restest.core.oracle.WhyNotJudged;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reports a reply whose body, under a JSON media type, is not JSON or does not match the schema the
 * document declares for its operation, status code and media type, as
 * {@link WfcFault#SCHEMA_INVALID_RESPONSE}. The body is checked against
 * {@link ApiModel#document()}, not against the model, and {@code format} is not asserted. A reply
 * with no body, to an operation not in the model, or whose status code the document does not
 * declare is left alone. For a reply with a body and a declared status, the rule reports it as not
 * judged, with {@link WhyNotJudged#NO_SHAPE_DECLARED}, if the status declares no content. If the
 * status declares content, the rule leaves it alone when its media type is missing or undeclared.
 * Any other reply it cannot judge is reported as not judged, with its {@link WhyNotJudged}.
 */
public final class ResponseSchemaOracle extends SaysWhyNot {

    private static final String JSON_SUFFIX = "+json";
    private static final String JSON_TYPE = "application/json";

    // Both guarded by this object's lock; reader is null while no usable document is prepared.
    private Reader reader;
    private ApiModel preparedFor;

    public ResponseSchemaOracle() {
    }

    @Override
    public String name() {
        return "response-schema";
    }

    @Override
    public String description() {
        return "reports a reply whose body is not the shape the specification said it would be";
    }

    @Override
    public FaultCategory kind() {
        return WfcFault.SCHEMA_INVALID_RESPONSE;
    }

    @Override
    public String what() {
        return "the shape";
    }

    /**
     * Takes the first of these that applies. Left alone: no reply, an operation not in the model,
     * no body, a status code not declared. Not judged: a reply declared only in words. Left alone:
     * no {@code Content-Type}, or a media type not declared. Not judged: the document not kept, or
     * not a JSON object; no schema for the media type, or one out of reach; a media type other than
     * JSON; a body cut short; a character set other than UTF-8; a checker that cannot be built; a
     * body a hidden key made unreadable; a checker that cannot finish. Otherwise the body is
     * checked, and a body that is not JSON is a fault.
     */
    @Override
    Judgement judgement(Interaction interaction, ApiModel api) {
        Optional<HttpResponseRecord> answer = interaction.response();
        if (answer.isEmpty()) {
            return Judgement.NOTHING;
        }
        HttpResponseRecord response = answer.get();
        Optional<Operation> operation = api.operation(interaction.testCase().operation());
        if (operation.isEmpty() || !hasBody(response)) {
            return Judgement.NOTHING;
        }
        Optional<ResponseModel> declared = operation.get().responseFor(response.statusCode());
        if (declared.isEmpty()) {
            return Judgement.NOTHING;
        }
        if (declared.get().content().isEmpty()) {
            return Judgement.couldNot(WhyNotJudged.NO_SHAPE_DECLARED);
        }
        Optional<String> mediaType = response.headerValues("Content-Type").stream().findFirst();
        Optional<String> contentType = mediaType.flatMap(declared.get()::declaredContentTypeFor);
        if (contentType.isEmpty()) {
            return Judgement.NOTHING;
        }
        Optional<Reader> usableReader = readerFor(api);
        if (usableReader.isEmpty()) {
            return Judgement.couldNot(WhyNotJudged.SHAPE_UNUSABLE);
        }
        SpecificationDocument.Shape shape = usableReader.get().shapeOf(operation.get(),
                declared.get(), contentType.get());
        if (!(shape instanceof SpecificationDocument.Shape.At at)) {
            return Judgement.couldNot(shape == SpecificationDocument.Shape.Missing.NONE_GIVEN
                    ? WhyNotJudged.NO_SHAPE_DECLARED
                    : WhyNotJudged.SHAPE_UNUSABLE);
        }
        if (!isJson(mediaType.get())) {
            return Judgement.couldNot(WhyNotJudged.NOT_JSON);
        }
        if (isTruncated(response)) {
            return Judgement.couldNot(WhyNotJudged.CUT_SHORT);
        }
        if (!isUtf8(mediaType.get())) {
            return Judgement.couldNot(WhyNotJudged.NOT_UTF8);
        }
        Optional<Schema> checker = usableReader.get().checkerAt(at.trail());
        if (checker.isEmpty()) {
            return Judgement.couldNot(WhyNotJudged.SHAPE_UNUSABLE);
        }
        return judgeBody(interaction, checker.get(), bodyText(response), response.statusCode(),
                contentType.get());
    }

    // The model is compared by identity: this runs for every reply, and a run keeps one model.
    private synchronized Optional<Reader> readerFor(ApiModel api) {
        if (preparedFor != api) {
            preparedFor = api;
            reader = Reader.forApi(api).orElse(null);
        }
        return Optional.ofNullable(reader);
    }

    private static boolean isTruncated(HttpResponseRecord response) {
        return response.body().map(Payload::truncated).orElse(false);
    }

    /** Whether the reply has a body of one byte or more. */
    static boolean hasBody(HttpResponseRecord response) {
        return response.body().map(payload -> payload.size() > 0).orElse(false);
    }

    private static String bodyText(HttpResponseRecord response) {
        return new String(response.body().orElseThrow().content(), StandardCharsets.UTF_8);
    }

    // JSON is UTF-8 (RFC 8259), so a media type that names no character set is read as UTF-8.
    private static boolean isUtf8(String mediaType) {
        for (String parameter : mediaType.split(";")) {
            String[] named = parameter.split("=", 2);
            if (named.length == 2 && named[0].trim().equalsIgnoreCase("charset")) {
                String charset = named[1].trim().replace("\"", "");
                return charset.isEmpty()
                        || charset.equalsIgnoreCase("utf-8")
                        || charset.equalsIgnoreCase("utf8");
            }
        }
        return true;
    }

    private Judgement judgeBody(Interaction interaction, Schema checker, String body,
            int statusCode, String contentType) {
        HidingTolerance hiding = HidingTolerance.of(body);
        // Parsed first with RESTest's reader, so that an exception of the checker is never taken
        // for a body that is not JSON.
        try {
            JsonText.checkOneValue(body);
        } catch (JsonException notJson) {
            return hiding.keyWasHidden()
                    ? Judgement.couldNot(WhyNotJudged.KEY_HIDDEN)
                    : Judgement.of(mismatch(interaction, statusCode, contentType,
                            "the body is not JSON at all", List.of(firstLineOf(notJson))));
        }
        List<Error> errors;
        try {
            // Checked as a reply: a required write-only property may be missing.
            errors = checker.validate(body, InputFormat.JSON,
                    context -> context.executionConfig(config -> config.writeOnly(true)));
        } catch (RuntimeException cannotBeJudged) {
            // The body is JSON, so a checker that cannot finish is taken to fail on the schema.
            return Judgement.couldNot(WhyNotJudged.SHAPE_UNUSABLE);
        }
        // Each line once: in OpenAPI 3.1, a type beside a $ref to a schema of the same type
        // objects twice to one wrong value.
        Set<String> details = new LinkedHashSet<>();
        for (Error error : errors) {
            if ("writeOnly".equals(error.getKeyword())) {
                // The same option objects to a write-only property that is present, which OpenAPI
                // only says SHOULD NOT be sent in a response.
                continue;
            }
            if (hiding.excuses(error)) {
                continue;
            }
            String where = String.valueOf(error.getInstanceLocation());
            details.add((where.isEmpty() ? "the body" : where) + ": " + error.getMessage());
        }
        if (details.isEmpty()) {
            return Judgement.NOTHING;
        }
        return Judgement.of(mismatch(interaction, statusCode, contentType,
                "the body does not match the shape the specification declares for it",
                List.copyOf(details)));
    }

    private Finding mismatch(Interaction interaction, int statusCode, String contentType,
            String summary, List<String> details) {
        return Finding.of(kind(), interaction,
                        summary + ", answering " + statusCode + " as " + contentType)
                .withDetails(details);
    }

    /** The first non-blank line of {@code e}'s message, trimmed, or its simple class name. */
    static String firstLineOf(RuntimeException e) {
        String message = e.getMessage();
        if (message == null) {
            return e.getClass().getSimpleName();
        }
        return message.lines()
                .map(String::trim)
                .filter(line -> !line.isEmpty())
                .findFirst()
                .orElseGet(() -> e.getClass().getSimpleName());
    }

    private static boolean isJson(String mediaType) {
        String bare = mediaType.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
        return bare.equals(JSON_TYPE) || bare.endsWith(JSON_SUFFIX);
    }

    // One API's document, registered under URI so that its local references resolve. Remote
    // references are never fetched: a document must not make RESTest call an address it names.
    private record Reader(SpecificationDocument document, SchemaRegistry registry,
            Map<String, Optional<Schema>> checkers,
            Map<DeclaredReply, SpecificationDocument.Shape> shapes) {

        static Optional<Reader> forApi(ApiModel api) {
            return SpecificationDocument.of(api).map(document -> {
                Dialect dialect = document.openApiVersion().orElse("").startsWith("3.1")
                        ? OpenApi31.getInstance()
                        : OpenApi30.getInstance();
                SchemaRegistry registry = SchemaRegistry.withDefaultDialect(dialect,
                        builder -> builder
                                .schemas(Map.of(SpecificationDocument.URI, document.text()))
                                .schemaLoader(loader -> loader.fetchRemoteResources(false))
                                .schemaRegistryConfig(SchemaRegistryConfig.builder()
                                        .formatAssertionsEnabled(false)
                                        // Otherwise its messages follow the machine's locale.
                                        .locale(Locale.ROOT)
                                        .build()));
                return new Reader(document, registry, new ConcurrentHashMap<>(),
                        new ConcurrentHashMap<>());
            });
        }

        SpecificationDocument.Shape shapeOf(Operation operation, ResponseModel declared,
                String contentType) {
            return shapes.computeIfAbsent(
                    new DeclaredReply(operation.id(), declared.status(), contentType),
                    ignored -> document.pointerToSchema(operation, declared, contentType));
        }

        // Kept per document: two documents can give one pointer two different schemas.
        Optional<Schema> checkerAt(String pointer) {
            return checkers().computeIfAbsent(pointer, where -> {
                try {
                    return Optional.of(registry().getSchema(
                            SchemaLocation.of(SpecificationDocument.URI + where)));
                } catch (RuntimeException notUsable) {
                    // Caught broadly: the schema is then unusable. An exception would count as a
                    // failure of RESTest for every reply that meets this schema.
                    return Optional.empty();
                }
            });
        }
    }

    private record DeclaredReply(OperationId operation, String status, String contentType) {
    }
}
