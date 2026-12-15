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
 * Reports a reply whose body is not the shape the specification said it would be.
 *
 * <p>A specification describes what goes in and what comes back. If a document says a successful
 * call to {@code GET /pets/{id}} returns an object with a whole number {@code id} and a text {@code
 * name}, and the API returns {@code id} as text, or leaves {@code name} out altogether, then the
 * API and its documentation disagree. Either is a real problem: anyone writing a program against
 * that document has been misled.
 *
 * <p>What a reply is judged against is the document itself, exactly as the user handed it over -
 * not RESTest's reading of it. So composition, discriminators, references between shapes and every
 * other thing a specification can say all count, whether or not RESTest itself understands them.
 * Doing the checking is an off-the-shelf job, and an off-the-shelf checker does it.
 *
 * <p>The rule throughout is that nothing uncertain is ever reported. No complaint here means one of
 * two quite different things - the reply was fine, or there was no way to tell - and the second
 * happens far more often than people expect. A document need not say anything about the shape of
 * what comes back. The body may not be JSON, or may have been too large to keep in full. Every one
 * of those ends the check without a complaint, because a tool that guesses in those situations
 * produces complaints about APIs that were behaving perfectly, and a tool that does that gets
 * switched off. But it does not end it silently: the check says why it could not judge the reply,
 * so that a run can say how much it could not check rather than seem to have checked it all. A
 * reply whose status code or content type the document leaves out is not one of these: the rules
 * for those report it.
 *
 * <p>One thing a specification can say is deliberately not checked: {@code format}. Saying a piece
 * of text is a {@code date} or an {@code email} is, in the standard, a note to the reader and not a
 * rule; different tools enforce different ones, and enforcing them here would report working APIs
 * as broken over a matter of opinion.
 */
public final class ResponseSchemaOracle extends SaysWhyNot {

    /** What a JSON reply calls itself: {@code application/json}, or anything ending in +json. */
    private static final String JSON_SUFFIX = "+json";
    private static final String JSON_TYPE = "application/json";

    /** The document being tested against, prepared once. Guarded by this object's own lock. */
    private Reader reader;

    /** Which API {@link #reader} was prepared for, compared by identity. Guarded likewise. */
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
     * In this order. A reply with nothing to judge, or whose status code or content type the
     * document leaves out, which other rules report, is passed over. Then it cannot be judged: when
     * the document describes the reply only in words; when the document was not kept; when the
     * document gives no shape for the reply's media type, or one that cannot be reached; when the
     * reply is not JSON, was cut short, or names a character set other than UTF-8; when the checker
     * cannot be built for the shape; when a hidden key stopped the body being JSON; and when the
     * checker cannot finish. Otherwise the body is compared with the shape.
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
        Optional<Reader> reader = readerFor(api);
        if (reader.isEmpty()) {
            return Judgement.couldNot(WhyNotJudged.SHAPE_UNUSABLE);
        }
        SpecificationDocument.Shape shape = reader.get().shapeOf(operation.get(), declared.get(),
                contentType.get());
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
        Optional<Schema> checker = reader.get().checkerAt(at.trail());
        if (checker.isEmpty()) {
            return Judgement.couldNot(WhyNotJudged.SHAPE_UNUSABLE);
        }
        return judgeBody(interaction, checker.get(), bodyText(response), response.statusCode(),
                contentType.get());
    }

    /**
     * Prepares the document a reply will be checked against, once per API rather than once per
     * reply.
     *
     * <p>Compared by identity rather than by contents on purpose: a specification is a large thing
     * to compare, this is asked once for every reply, and a run works with one model throughout.
     * Meeting a different one simply prepares again.
     */
    private synchronized Optional<Reader> readerFor(ApiModel api) {
        if (preparedFor != api) {
            preparedFor = api;
            reader = Reader.forApi(api).orElse(null);
        }
        return Optional.ofNullable(reader);
    }

    /**
     * Whether only part of the reply was kept, because it was larger than the run was willing to
     * hold. Half a reply cannot be judged: what looked like a fault would be RESTest's own setting.
     */
    private static boolean isTruncated(HttpResponseRecord response) {
        return response.body().map(Payload::truncated).orElse(false);
    }

    /**
     * Whether there is a body to judge at all.
     *
     * <p>A reply with no body is left alone even where the document declares a shape for one, which
     * looks at first like a check being given away. It is not. An answer to a {@code HEAD} request
     * carries the headers a {@code GET} would - the declared media type among them - and no body,
     * by the rules of HTTP; so does a {@code 304}. Reporting those would be complaining about an
     * API for doing what it is supposed to do. Whether a reply was allowed to be empty at all is a
     * question about status codes, and belongs with the rules that judge those.
     */
    static boolean hasBody(HttpResponseRecord response) {
        return response.body().map(payload -> payload.size() > 0).orElse(false);
    }

    private static String bodyText(HttpResponseRecord response) {
        return new String(response.body().orElseThrow().content(), StandardCharsets.UTF_8);
    }

    /**
     * Whether the reply's own description of itself allows it to be read as UTF-8.
     *
     * <p>JSON is UTF-8; the standard says so and offers no alternative, so a reply naming no
     * character set is read as UTF-8 and a reply naming UTF-8 agrees. A reply insisting on some
     * other character set is left unjudged rather than read wrongly and then complained about.
     */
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
        // Whether the body is JSON at all is decided here, with our own reader, before the checker
        // is asked anything. It used to be decided by the checker throwing, and that was a way of
        // reporting faults that were not faults: every exception out of the checker was read as
        // "this is not JSON", so a shape the checker could not handle - a reference it resolves
        // only when it gets there, a pattern its regular-expression engine rejects - was announced
        // as a broken reply from an API that had answered perfectly. Reporting a fault that is not
        // one is the single thing a testing tool must not do, and it is what this rule exists to
        // avoid rather than cause.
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
            // A reply is judged as a reply: a property the document marks write-only is one the API
            // is sent, never one it hands back, so its being required does not make a reply without
            // it wrong.
            errors = checker.validate(body, InputFormat.JSON,
                    context -> context.executionConfig(config -> config.writeOnly(true)));
        } catch (RuntimeException cannotBeJudged) {
            // The body is JSON and the checker still could not finish. Whatever the reason, it is
            // something about the declared shape rather than about the reply, so nothing is claimed.
            // A reply RESTest was unable to check is not evidence that the API did anything wrong.
            return Judgement.couldNot(WhyNotJudged.SHAPE_UNUSABLE);
        }
        // Each line once: a document that says one thing two ways - in OpenAPI 3.1, a kind written
        // beside a pointer to a shape that says it too - has one wrong value break it twice.
        Set<String> details = new LinkedHashSet<>();
        for (Error error : errors) {
            if ("writeOnly".equals(error.getKeyword())) {
                // The same switch also objects to a write-only property that is there. The
                // specification only says it should not be, so that is no fault to report.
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

    /**
     * The first line of a complaint, without the reader's note about where in the bytes it was.
     *
     * <p>Package-private so that it can be checked directly: what a report says when a body is not
     * JSON is the whole use of it, and the complaints that reach it are somebody else's to word.
     */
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

    /**
     * One API's document, with the checker that reads shapes out of it.
     *
     * <p>The document is registered under a name that is never fetched, so that a reference inside
     * it such as {@code #/components/schemas/Pet} has something to be relative to and resolves
     * without anything leaving this computer. Fetching references from the network is switched off
     * outright: a specification is somebody else's file, and a file that could make the tool call
     * out to an address of its choosing is not something to leave switched on.
     */
    private record Reader(SpecificationDocument document, SchemaRegistry registry,
            Map<String, Optional<Schema>> checkers,
            Map<Declared, SpecificationDocument.Shape> shapes) {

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
                                        // Its explanations come in the machine's own language
                                        // otherwise, which puts Spanish or German inside an
                                        // English report, and differently on every machine.
                                        .locale(Locale.ROOT)
                                        .build()));
                return new Reader(document, registry, new ConcurrentHashMap<>(),
                        new ConcurrentHashMap<>());
            });
        }

        /**
         * Where the shape of one declared reply is, worked out once and kept: an operation answers
         * the same few status codes and types thousands of times in a run, and the document never
         * changes under it.
         */
        SpecificationDocument.Shape shapeOf(Operation operation, ResponseModel declared,
                String contentType) {
            return shapes.computeIfAbsent(
                    new Declared(operation.id(), declared.status(), contentType),
                    ignored -> document.pointerToSchema(operation, declared, contentType));
        }

        /**
         * The checker for one shape, built once and kept.
         *
         * <p>Kept here, beside the document it came from, rather than on the oracle. A trail of
         * names means nothing on its own: two specifications can spell the same trail and mean two
         * different shapes by it, so anything remembering a shape by its trail alone would sooner
         * or later answer for the wrong API.
         */
        Optional<Schema> checkerAt(String pointer) {
            return checkers().computeIfAbsent(pointer, where -> {
                try {
                    return Optional.of(registry().getSchema(
                            SchemaLocation.of(SpecificationDocument.URI + where)));
                } catch (RuntimeException notUsable) {
                    // Anything at all going wrong here means one thing: the shape this points at
                    // cannot be used. Caught broadly rather than by name, because an exception
                    // escaping from here does not merely lose this reply - it abandons every
                    // remaining rule for this attempt, and the report then reads as though the
                    // whole thing had been checked. Saying nothing is honest; saying nothing while
                    // appearing to have looked is not.
                    return Optional.empty();
                }
            });
        }
    }

    /** One reply as the document declares it: an operation, a status or range, a media type. */
    private record Declared(OperationId operation, String status, String contentType) {
    }
}
