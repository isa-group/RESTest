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
package io.restest.core.codec;

import io.restest.core.execution.BodyValue;
import io.restest.core.execution.Header;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.HttpResponseRecord;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.InteractionId;
import io.restest.core.execution.Intent;
import io.restest.core.execution.InteractionOutcome;
import io.restest.core.execution.Mutation;
import io.restest.core.execution.ParameterValue;
import io.restest.core.execution.Payload;
import io.restest.core.execution.SequenceStep;
import io.restest.core.execution.StatusLine;
import io.restest.core.execution.TestCase;
import io.restest.core.execution.TestCaseId;
import io.restest.core.execution.ValueOrigin;
import io.restest.core.json.JsonException;
import io.restest.core.json.JsonValue;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.OperationId;
import io.restest.core.model.ParameterLocation;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * The JSON form of an {@link Interaction}: the stored run writes and reads it, and
 * {@code report.json} writes it with each body cut to {@code report.mostBodyBytesKept}, so that the
 * two describe an attempt the same way.
 *
 * <p>A body that is valid UTF-8 is written as text under {@code text}, any other as base64 under
 * {@code base64}. An instant is written as {@code 2026-09-12T16:00:00Z} and a duration as
 * {@code PT0.403S}, and both read back exactly.
 */
public final class InteractionDocument {

    private static final long EVERYTHING = Long.MAX_VALUE;

    private InteractionDocument() {
    }

    /** The interaction as the JSON object the store keeps, every body whole. */
    public static JsonValue of(Interaction interaction) {
        return of(interaction, EVERYTHING);
    }

    /**
     * As {@link #of(Interaction)}, keeping at most {@code mostBodyBytes} bytes of each body, cut at
     * the start of a character. A body cut short says how many bytes arrived under
     * {@code wireLength}, and the text a body was sent as, when cut, says its whole length under
     * {@code sentAsBytes}.
     *
     * <p>A body cut short cannot be judged again against the document: half of a JSON object is not
     * one. Whatever keeps a run to read again uses {@link #of(Interaction)}.
     */
    public static JsonValue of(Interaction interaction, long mostBodyBytes) {
        Map<String, JsonValue> document = new LinkedHashMap<>();
        document.put("id", JsonValue.of(interaction.id().value()));
        document.put("sentAt", JsonValue.of(interaction.sentAt().toString()));
        document.put("elapsed", JsonValue.of(interaction.elapsed().toString()));
        document.put("testCase", of(interaction.testCase(), mostBodyBytes));
        document.put("request", of(interaction.request(), mostBodyBytes));
        document.put("outcome", of(interaction.outcome(), mostBodyBytes));
        return JsonValue.object(document);
    }

    /**
     * The interaction a stored document describes.
     *
     * @throws JsonException if the document does not describe one, such as one of a later version
     *     of RESTest; any other {@link RuntimeException} of the reading comes wrapped in one
     */
    public static Interaction toInteraction(JsonValue value) {
        JsonValue.JsonObject document = object(value, "the interaction");
        try {
            return new Interaction(
                    InteractionId.of(string(document, "id")),
                    toTestCase(member(document, "testCase")),
                    toRequest(member(document, "request")),
                    toOutcome(member(document, "outcome")),
                    Instant.parse(string(document, "sentAt")),
                    Duration.parse(string(document, "elapsed")));
        } catch (JsonException alreadyExplained) {
            throw alreadyExplained;
        } catch (RuntimeException e) {
            throw new JsonException("A stored interaction could not be read back: "
                    + e.getClass().getSimpleName() + ": " + e.getMessage(), e);
        }
    }

    private static JsonValue of(TestCase testCase, long mostBodyBytes) {
        Map<String, JsonValue> document = new LinkedHashMap<>();
        document.put("id", JsonValue.of(testCase.id().value()));
        document.put("operation", JsonValue.of(testCase.operation().value()));
        document.put("parameters", JsonValue.array(
                testCase.parameterValues().stream().map(InteractionDocument::of).toList()));
        testCase.body().ifPresent(body -> document.put("body", of(body, mostBodyBytes)));
        document.put("intent", JsonValue.of(written(testCase.intent())));
        testCase.mutation().ifPresent(mutation -> document.put("mutation", of(mutation)));
        testCase.sequence().ifPresent(step -> document.put("sequence", of(step)));
        return JsonValue.object(document);
    }

    // A missing intent, as in a test case stored before intents were kept, reads as Intent.UNKNOWN;
    // a missing mutation or sequence reads as none.
    private static TestCase toTestCase(JsonValue value) {
        JsonValue.JsonObject document = object(value, "the test case");
        List<ParameterValue> parameters = array(document, "parameters").stream()
                .map(InteractionDocument::toParameterValue)
                .toList();
        return new TestCase(
                TestCaseId.of(string(document, "id")),
                OperationId.of(string(document, "operation")),
                parameters,
                document.member("body").map(InteractionDocument::toBodyValue),
                document.member("intent").map(intent -> toIntent(text(intent, "intent")))
                        .orElse(Intent.UNKNOWN),
                document.member("mutation").map(InteractionDocument::toMutation),
                document.member("sequence").map(InteractionDocument::toSequenceStep));
    }

    // Spelled out, not taken from the names of the constants, so that renaming one does not change
    // what a stored run says.
    private static String written(Intent intent) {
        return switch (intent) {
            case ACCEPTABLE -> "acceptable";
            case REFUSAL_EXPECTED -> "refusalExpected";
            case UNKNOWN -> "unknown";
            case PUSHING -> "pushing";
        };
    }

    private static Intent toIntent(String written) {
        for (Intent intent : Intent.values()) {
            if (written(intent).equals(written)) {
                return intent;
            }
        }
        throw new JsonException("A test case was recorded with the intent '" + written
                + "', which is not one this version knows");
    }

    private static JsonValue of(Mutation mutation) {
        Map<String, JsonValue> document = new LinkedHashMap<>();
        document.put("of", JsonValue.of(mutation.of().value()));
        document.put("operator", JsonValue.of(mutation.operator()));
        document.put("in", JsonValue.of(mutation.location().name()));
        document.put("path", JsonValue.of(mutation.path()));
        document.put("description", JsonValue.of(mutation.description()));
        return JsonValue.object(document);
    }

    private static Mutation toMutation(JsonValue value) {
        JsonValue.JsonObject document = object(value, "what was changed");
        return new Mutation(
                InteractionId.of(string(document, "of")),
                string(document, "operator"),
                ParameterLocation.valueOf(string(document, "in")),
                string(document, "path"),
                string(document, "description"));
    }

    private static JsonValue of(SequenceStep step) {
        Map<String, JsonValue> document = new LinkedHashMap<>();
        document.put("shape", JsonValue.of(step.shape()));
        document.put("step", JsonValue.of(step.step()));
        document.put("follows", JsonValue.array(step.follows().stream()
                .<JsonValue>map(exchange -> JsonValue.of(exchange.value())).toList()));
        document.put("description", JsonValue.of(step.description()));
        return JsonValue.object(document);
    }

    private static SequenceStep toSequenceStep(JsonValue value) {
        JsonValue.JsonObject document = object(value, "the step of a series");
        return new SequenceStep(
                string(document, "shape"),
                number(member(document, "step"), "step").intValueExact(),
                array(document, "follows").stream()
                        .map(exchange -> InteractionId.of(text(exchange, "follows")))
                        .toList(),
                string(document, "description"));
    }

    private static JsonValue of(ParameterValue parameter) {
        Map<String, JsonValue> document = new LinkedHashMap<>();
        document.put("name", JsonValue.of(parameter.name()));
        document.put("in", JsonValue.of(parameter.location().name()));
        document.put("value", parameter.value());
        document.put("origin", of(parameter.origin()));
        return JsonValue.object(document);
    }

    private static ParameterValue toParameterValue(JsonValue value) {
        JsonValue.JsonObject document = object(value, "a parameter value");
        return new ParameterValue(
                string(document, "name"),
                ParameterLocation.valueOf(string(document, "in")),
                member(document, "value"),
                toOrigin(member(document, "origin")));
    }

    // The text a body was sent as is cut as the other bodies are; when it is cut, sentAsBytes gives
    // its whole length in bytes.
    private static JsonValue of(BodyValue body, long mostBodyBytes) {
        Map<String, JsonValue> document = new LinkedHashMap<>();
        document.put("mediaType", JsonValue.of(body.mediaType()));
        document.put("value", body.value());
        document.put("origin", of(body.origin()));
        body.sentAs().ifPresent(text -> {
            Payload whole = Payload.of(text.getBytes(StandardCharsets.UTF_8), body.mediaType());
            Payload kept = trimmed(whole, mostBodyBytes);
            document.put("sentAs", JsonValue.of(new String(kept.content(),
                    StandardCharsets.UTF_8)));
            if (kept != whole) {
                document.put("sentAsBytes", JsonValue.of(whole.size()));
            }
        });
        return JsonValue.object(document);
    }

    // No sentAs: the body was sent as its value written out, as every body stored before sentAs
    // was.
    private static BodyValue toBodyValue(JsonValue value) {
        JsonValue.JsonObject document = object(value, "the body that was sent");
        return new BodyValue(string(document, "mediaType"), member(document, "value"),
                toOrigin(member(document, "origin")),
                document.member("sentAs").map(text -> text(text, "sentAs")));
    }

    // stated is written only when the origin knows which statement of the document the value came
    // from; one read without it, as from a run stored before stated was, is ValueOrigin.DECLARED.
    private static JsonValue of(ValueOrigin origin) {
        Map<String, JsonValue> document = new LinkedHashMap<>();
        switch (origin) {
            case ValueOrigin.Declared declared -> {
                document.put("kind", JsonValue.of("declared"));
                declared.statement().ifPresent(statement -> document.put("stated",
                        JsonValue.of(statement.name().toLowerCase(Locale.ROOT))));
            }
            case ValueOrigin.Generated generated -> {
                document.put("kind", JsonValue.of("generated"));
                document.put("source", JsonValue.of(generated.source()));
            }
            case ValueOrigin.Derived derived -> {
                document.put("kind", JsonValue.of("derived"));
                document.put("from", JsonValue.of(derived.from().value()));
                document.put("description", JsonValue.of(derived.description()));
            }
        }
        return JsonValue.object(document);
    }

    private static ValueOrigin.Declared.Statement toStatement(String stated) {
        return switch (stated) {
            case "default" -> ValueOrigin.Declared.Statement.DEFAULT;
            case "enumeration" -> ValueOrigin.Declared.Statement.ENUMERATION;
            case "example" -> ValueOrigin.Declared.Statement.EXAMPLE;
            default -> throw new JsonException("A value was stated as '" + stated
                    + "', which is not something this version knows");
        };
    }

    private static ValueOrigin toOrigin(JsonValue value) {
        JsonValue.JsonObject document = object(value, "where a value came from");
        String kind = string(document, "kind");
        return switch (kind) {
            case "declared" -> document.member("stated")
                    .map(stated -> (ValueOrigin) ValueOrigin.declared(
                            toStatement(text(stated, "stated"))))
                    .orElse(ValueOrigin.DECLARED);
            case "generated" -> new ValueOrigin.Generated(string(document, "source"));
            case "derived" -> new ValueOrigin.Derived(
                    InteractionId.of(string(document, "from")), string(document, "description"));
            default -> throw new JsonException(
                    "A value came from '" + kind + "', which is not something this version knows");
        };
    }

    private static JsonValue of(HttpRequestRecord request, long mostBodyBytes) {
        Map<String, JsonValue> document = new LinkedHashMap<>();
        document.put("method", JsonValue.of(request.method().name()));
        document.put("url", JsonValue.of(request.url()));
        document.put("headers", of(request.headers()));
        request.body().ifPresent(body -> document.put("body", of(body, mostBodyBytes)));
        return JsonValue.object(document);
    }

    private static HttpRequestRecord toRequest(JsonValue value) {
        JsonValue.JsonObject document = object(value, "the request");
        HttpMethod method = HttpMethod.named(string(document, "method"))
                .orElseThrow(() -> new JsonException("A request was recorded with the "
                        + "method '" + string(document, "method") + "', which is not one this "
                        + "version knows"));
        return new HttpRequestRecord(method, string(document, "url"),
                toHeaders(document), document.member("body").map(InteractionDocument::toPayload));
    }

    private static JsonValue of(InteractionOutcome outcome, long mostBodyBytes) {
        Map<String, JsonValue> document = new LinkedHashMap<>();
        switch (outcome) {
            case InteractionOutcome.Answered answered -> {
                document.put("kind", JsonValue.of("answered"));
                HttpResponseRecord response = answered.response();
                document.putAll(of(response.statusLine()));
                document.put("headers", of(response.headers()));
                response.body().ifPresent(body ->
                        document.put("body", of(body, mostBodyBytes)));
            }
            case InteractionOutcome.MalformedResponse malformed -> {
                document.put("kind", JsonValue.of("malformed"));
                document.put("reason", JsonValue.of(malformed.reason()));
                malformed.statusLine().ifPresent(line -> document.putAll(of(line)));
                document.put("headers", of(malformed.headers()));
                malformed.partial().ifPresent(body ->
                        document.put("body", of(body, mostBodyBytes)));
            }
            case InteractionOutcome.TransportFailure failure -> {
                document.put("kind", JsonValue.of("failed"));
                document.put("reason", JsonValue.of(failure.reason()));
                // Written only when time ran out, so that a failure of any other kind is stored as
                // before.
                failure.timedOutWaitingFor().ifPresent(wait ->
                        document.put("timedOutWaitingFor", JsonValue.of(written(wait))));
            }
        }
        return JsonValue.object(document);
    }

    // Spelled out for the reason given above written(Intent).
    private static String written(InteractionOutcome.TransportFailure.Wait wait) {
        return switch (wait) {
            case CONNECTION -> "connection";
            case REPLY -> "reply";
        };
    }

    private static InteractionOutcome.TransportFailure.Wait toWait(String written) {
        for (InteractionOutcome.TransportFailure.Wait wait
                : InteractionOutcome.TransportFailure.Wait.values()) {
            if (written(wait).equals(written)) {
                return wait;
            }
        }
        throw new JsonException("An attempt was recorded as having timed out waiting for '"
                + written + "', which is not something this version knows");
    }

    private static InteractionOutcome toOutcome(JsonValue value) {
        JsonValue.JsonObject document = object(value, "how the attempt ended");
        String kind = string(document, "kind");
        Optional<Payload> body = document.member("body").map(InteractionDocument::toPayload);
        return switch (kind) {
            case "answered" -> new InteractionOutcome.Answered(new HttpResponseRecord(
                    toStatusLine(document).orElseThrow(() -> new JsonException(
                            "An answered interaction was recorded without a status code")),
                    toHeaders(document), body));
            case "malformed" -> new InteractionOutcome.MalformedResponse(
                    string(document, "reason"), toStatusLine(document), toHeaders(document), body);
            case "failed" -> new InteractionOutcome.TransportFailure(string(document, "reason"),
                    document.member("timedOutWaitingFor")
                            .map(wait -> toWait(text(wait, "timedOutWaitingFor"))));
            default -> throw new JsonException(
                    "An attempt ended as '" + kind + "', which is not something this version knows");
        };
    }

    private static Map<String, JsonValue> of(StatusLine statusLine) {
        Map<String, JsonValue> document = new LinkedHashMap<>();
        document.put("status", JsonValue.of(statusLine.statusCode()));
        statusLine.reasonPhrase().ifPresent(phrase ->
                document.put("statusText", JsonValue.of(phrase)));
        statusLine.protocolVersion().ifPresent(protocol ->
                document.put("protocol", JsonValue.of(protocol)));
        return document;
    }

    private static Optional<StatusLine> toStatusLine(JsonValue.JsonObject document) {
        return document.member("status").map(status -> new StatusLine(
                number(status, "status").intValueExact(),
                document.member("statusText").map(text -> text(text, "statusText")),
                document.member("protocol").map(protocol -> text(protocol, "protocol"))));
    }

    private static JsonValue of(List<Header> headers) {
        return JsonValue.array(headers.stream()
                .map(InteractionDocument::of)
                .toList());
    }

    private static JsonValue of(Header header) {
        // A LinkedHashMap, not Map.of, whose order changes from one run of the JVM to the next: the
        // same interaction would be stored differently each time.
        Map<String, JsonValue> document = new LinkedHashMap<>();
        document.put("name", JsonValue.of(header.name()));
        document.put("value", JsonValue.of(header.value()));
        return JsonValue.object(document);
    }

    private static List<Header> toHeaders(JsonValue.JsonObject document) {
        List<Header> headers = new ArrayList<>();
        for (JsonValue header : array(document, "headers")) {
            JsonValue.JsonObject one = object(header, "a header");
            headers.add(Header.of(string(one, "name"), string(one, "value")));
        }
        return headers;
    }

    private static JsonValue of(Payload payload, long mostBodyBytes) {
        Map<String, JsonValue> document = new LinkedHashMap<>();
        document.put("mediaType", JsonValue.of(payload.mediaType()));
        payload = trimmed(payload, mostBodyBytes);
        byte[] content = payload.content();
        asText(content).ifPresentOrElse(
                text -> document.put("text", JsonValue.of(text)),
                () -> document.put("base64",
                        JsonValue.of(Base64.getEncoder().encodeToString(content))));
        payload.wireLength().ifPresent(length ->
                document.put("wireLength", JsonValue.of(length)));
        return JsonValue.object(document);
    }

    private static Payload toPayload(JsonValue value) {
        JsonValue.JsonObject document = object(value, "a body");
        String mediaType = string(document, "mediaType");
        byte[] content = document.member("text")
                .map(text -> text(text, "text").getBytes(StandardCharsets.UTF_8))
                .orElseGet(() -> Base64.getDecoder().decode(string(document, "base64")));
        return new Payload(content, mediaType, document.member("wireLength")
                .map(length -> number(length, "wireLength").longValueExact()));
    }

    // Cut at the start of a character, so that a body that was valid UTF-8 still is.
    private static Payload trimmed(Payload payload, long mostBodyBytes) {
        if (payload.size() <= mostBodyBytes) {
            return payload;
        }
        byte[] content = payload.content();
        int keep = (int) mostBodyBytes;
        // Back off to the start of the character that was cut through: UTF-8 continuation bytes all
        // begin 10, so walking back off them lands on the first byte of that character.
        while (keep > 0 && (content[keep] & 0xC0) == 0x80) {
            keep--;
        }
        return Payload.partial(Arrays.copyOf(content, keep), payload.mediaType(),
                payload.deliveredLength());
    }

    // Strict: a decoder that replaced bad bytes would store a body that reads back different from
    // what arrived.
    private static Optional<String> asText(byte[] content) {
        try {
            CharBuffer decoded = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(content));
            return Optional.of(decoded.toString());
        } catch (CharacterCodingException notText) {
            return Optional.empty();
        }
    }

    private static JsonValue.JsonObject object(JsonValue value, String what) {
        if (value instanceof JsonValue.JsonObject object) {
            return object;
        }
        throw new JsonException(
                "A stored interaction is not shaped as it should be: " + what + " is not an object");
    }

    private static JsonValue member(JsonValue.JsonObject document, String name) {
        return document.member(name).orElseThrow(() -> new JsonException(
                "A stored interaction is missing its '" + name + "'"));
    }

    private static String string(JsonValue.JsonObject document, String name) {
        return text(member(document, name), name);
    }

    private static String text(JsonValue value, String name) {
        if (value instanceof JsonValue.JsonString string) {
            return string.value();
        }
        throw new JsonException("A stored interaction's '" + name + "' is not text");
    }

    private static BigDecimal number(JsonValue value, String name) {
        if (value instanceof JsonValue.JsonNumber number) {
            return number.value();
        }
        throw new JsonException("A stored interaction's '" + name + "' is not a number");
    }

    private static List<JsonValue> array(JsonValue.JsonObject document, String name) {
        JsonValue value = member(document, name);
        if (value instanceof JsonValue.JsonArray array) {
            return array.elements();
        }
        throw new JsonException("A stored interaction's '" + name + "' is not a list");
    }
}
