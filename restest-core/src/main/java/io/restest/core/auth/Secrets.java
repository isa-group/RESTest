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
package io.restest.core.auth;

import io.restest.core.execution.BodyValue;
import io.restest.core.execution.Header;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.HttpResponseRecord;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.InteractionOutcome;
import io.restest.core.execution.Mutation;
import io.restest.core.execution.ParameterValue;
import io.restest.core.execution.Payload;
import io.restest.core.execution.SequenceStep;
import io.restest.core.execution.StatusLine;
import io.restest.core.execution.TestCase;
import io.restest.core.execution.ValueOrigin;
import io.restest.core.json.JsonValue;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The keys a run was handed, and the one thing done with them after a request has gone out: every
 * appearance of one of them, however it was written and in part as well as whole, replaced by the
 * text that stands for it, such as {@code REDACTED-AUTH.api_key}.
 *
 * <p>Every exchange with the API passes through here before anything shows it, writes it into a
 * report or keeps it: the key is where it was put on the way out and wherever the API repeated it.
 * This must not fail, or the exchange would be lost to every report: if something goes wrong
 * nonetheless, the exchange is passed on with every header value, every body and the address
 * replaced whole, and the number of times that happened is kept so a run can say so.
 */
public final class Secrets {

    /**
     * The text every replacement begins with, so that anything reading what a run kept can tell that
     * a key was taken out of it: the part of the tool that judges replies against the document, for
     * one, which does not hold against the API what the replacement may have changed.
     */
    public static final String MARKER = "REDACTED-AUTH";

    /**
     * The fewest characters a key handed over can have. Every appearance of a key is hidden, and a
     * shorter one turns up inside ordinary words and numbers so often that most of what a run
     * writes would be hidden with it - a key typed without the name it goes under, which leaves an
     * {@code =} or two to be taken for the key, is one way to arrive at one. As long as the least
     * of a key recognised at the end of a reply cut short, and for the same reason.
     */
    static final int SHORTEST_KEY = KeyFinder.SHORTEST_HALF_KEY;

    private final KeyFinder keys;

    private final AtomicLong hiddenWhole = new AtomicLong();

    private final AtomicLong repliesThatRepeatedAKey = new AtomicLong();

    Secrets(Collection<Secret> secrets) {
        Objects.requireNonNull(secrets, "secrets");
        this.keys = new KeyFinder(secrets);
    }

    /** Nothing to hide: what a run is when it was handed no key. */
    static Secrets none() {
        return new Secrets(List.of());
    }

    /** Whether there is anything to hide at all. */
    boolean isEmpty() {
        return keys.isEmpty();
    }

    /**
     * How many exchanges could not have their keys picked out, and were passed on with everything
     * that could have held one replaced whole instead. Nothing should ever make this more than
     * nought; it is counted so that a run can say so if something does.
     */
    public long hiddenWhole() {
        return hiddenWhole.get();
    }

    /**
     * How many replies repeated a key back - in a header, the body, or the words after the status
     * code - and had it hidden there. Such a reply is no longer exactly what the API sent, and an
     * API that hands a key back to whoever sent it is worth knowing about, so a run says how many.
     */
    public long repliesThatRepeatedAKey() {
        return repliesThatRepeatedAKey.get();
    }

    /**
     * The exchange with every appearance of a key hidden, under the same identity, or the very same
     * exchange when there was nothing to hide. Never fails: see the class's own description.
     */
    Interaction hidden(Interaction interaction) {
        Objects.requireNonNull(interaction, "interaction");
        if (keys.isEmpty()) {
            return interaction;
        }
        try {
            TestCase testCase = hidden(interaction.testCase());
            HttpRequestRecord request = hidden(interaction.request());
            InteractionOutcome outcome = hidden(interaction.outcome());
            if (testCase == interaction.testCase() && request == interaction.request()
                    && outcome == interaction.outcome()) {
                return interaction;
            }
            if (outcome != interaction.outcome()
                    && !(outcome instanceof InteractionOutcome.TransportFailure)) {
                repliesThatRepeatedAKey.incrementAndGet();
            }
            return new Interaction(interaction.id(), testCase, request, outcome,
                    interaction.sentAt(), interaction.elapsed());
        } catch (RuntimeException | StackOverflowError couldNotPickThemOut) {
            hiddenWhole.incrementAndGet();
            return hiddenWhole(interaction);
        }
    }

    /** A text with every appearance of a key replaced. */
    String hidden(String text) {
        return hidden(text, false);
    }

    private String hidden(String text, boolean mayEndHalfway) {
        List<KeyFinder.Stretch> stretches = keys.in(text, mayEndHalfway);
        if (stretches.isEmpty()) {
            return text;
        }
        StringBuilder written = new StringBuilder(text.length());
        int cursor = 0;
        for (KeyFinder.Stretch stretch : stretches) {
            written.append(text, cursor, stretch.start()).append(stretch.mask());
            cursor = stretch.end();
        }
        written.append(text, cursor, text.length());
        return written.toString();
    }

    /**
     * Bytes with every appearance of a key replaced, read one byte to one character so that bytes
     * that are not text come out exactly as they went in. The same array when nothing was there.
     */
    private byte[] hidden(byte[] bytes, boolean mayEndHalfway) {
        String read = new String(bytes, StandardCharsets.ISO_8859_1);
        String written = hidden(read, mayEndHalfway);
        return written.equals(read) ? bytes : written.getBytes(StandardCharsets.ISO_8859_1);
    }

    /**
     * A body with every appearance of a key replaced. One the API stopped sending, or that was kept
     * only in part, may end halfway through a key; and one kept in part never grows past what was
     * kept, so that it still says, truthfully, that it is only part of what arrived.
     */
    private Payload hidden(Payload payload, boolean stoppedEarly) {
        byte[] content = payload.content();
        byte[] written = hidden(content, stoppedEarly || payload.truncated());
        String mediaType = hidden(payload.mediaType());
        if (written == content && mediaType.equals(payload.mediaType())) {
            return payload;
        }
        if (payload.wireLength().isPresent() && written.length > content.length) {
            written = Arrays.copyOf(written, content.length);
        }
        return new Payload(written, mediaType, payload.wireLength());
    }

    private HttpRequestRecord hidden(HttpRequestRecord request) {
        String url = hidden(request.url());
        List<Header> headers = hidden(request.headers());
        Optional<Payload> body = request.body().map(payload -> hidden(payload, false));
        if (url.equals(request.url()) && headers == request.headers()
                && same(body, request.body())) {
            return request;
        }
        return new HttpRequestRecord(request.method(), url, headers, body);
    }

    private InteractionOutcome hidden(InteractionOutcome outcome) {
        return switch (outcome) {
            case InteractionOutcome.Answered answered -> {
                HttpResponseRecord response = answered.response();
                StatusLine statusLine = hidden(response.statusLine());
                List<Header> headers = hidden(response.headers());
                Optional<Payload> body = response.body().map(payload -> hidden(payload, false));
                yield statusLine == response.statusLine() && headers == response.headers()
                        && same(body, response.body())
                        ? outcome
                        : new InteractionOutcome.Answered(
                                new HttpResponseRecord(statusLine, headers, body));
            }
            case InteractionOutcome.MalformedResponse malformed -> {
                String reason = hidden(malformed.reason());
                Optional<StatusLine> statusLine = malformed.statusLine().map(this::hidden);
                List<Header> headers = hidden(malformed.headers());
                Optional<Payload> partial = malformed.partial().map(payload -> hidden(payload, true));
                yield reason.equals(malformed.reason()) && same(statusLine, malformed.statusLine())
                        && headers == malformed.headers() && same(partial, malformed.partial())
                        ? outcome
                        : new InteractionOutcome.MalformedResponse(reason, statusLine, headers,
                                partial);
            }
            case InteractionOutcome.TransportFailure failure -> {
                String reason = hidden(failure.reason());
                yield reason.equals(failure.reason())
                        ? outcome
                        : new InteractionOutcome.TransportFailure(reason,
                                failure.timedOutWaitingFor());
            }
        };
    }

    private StatusLine hidden(StatusLine statusLine) {
        Optional<String> reason = statusLine.reasonPhrase().map(this::hidden);
        return same(reason, statusLine.reasonPhrase())
                ? statusLine
                : new StatusLine(statusLine.statusCode(), reason, statusLine.protocolVersion());
    }

    private List<Header> hidden(List<Header> headers) {
        List<Header> written = new ArrayList<>(headers.size());
        boolean changed = false;
        for (Header header : headers) {
            String name = hidden(header.name());
            String value = hidden(header.value());
            changed |= !name.equals(header.name()) || !value.equals(header.value());
            written.add(Header.of(name, value));
        }
        return changed ? List.copyOf(written) : headers;
    }

    /**
     * A test case with every value it carries and every description of how it was made hidden, or
     * the same test case when none of them holds a key. The names of its inputs are never touched:
     * a key is a value, and a name changed here could clash with another.
     */
    TestCase hidden(TestCase testCase) {
        List<ParameterValue> values = new ArrayList<>(testCase.parameterValues().size());
        boolean changed = false;
        for (ParameterValue value : testCase.parameterValues()) {
            JsonValue written = hidden(value.value());
            ValueOrigin origin = hidden(value.origin());
            changed |= written != value.value() || origin != value.origin();
            values.add(new ParameterValue(value.name(), value.location(), written, origin));
        }
        Optional<BodyValue> body = testCase.body().map(this::hidden);
        Optional<Mutation> mutation = testCase.mutation().map(this::hidden);
        Optional<SequenceStep> sequence = testCase.sequence().map(this::hidden);
        if (!changed && same(body, testCase.body()) && same(mutation, testCase.mutation())
                && same(sequence, testCase.sequence())) {
            return testCase;
        }
        return new TestCase(testCase.id(), testCase.operation(), values, body, testCase.intent(),
                mutation, sequence);
    }

    private BodyValue hidden(BodyValue body) {
        JsonValue value = hidden(body.value());
        ValueOrigin origin = hidden(body.origin());
        Optional<String> sentAs = body.sentAs().map(this::hidden);
        return value == body.value() && origin == body.origin() && same(sentAs, body.sentAs())
                ? body : new BodyValue(body.mediaType(), value, origin, sentAs);
    }

    private Mutation hidden(Mutation mutation) {
        String path = hidden(mutation.path());
        String description = hidden(mutation.description());
        return path.equals(mutation.path()) && description.equals(mutation.description())
                ? mutation
                : new Mutation(mutation.of(), mutation.operator(), mutation.location(), path,
                        description);
    }

    private SequenceStep hidden(SequenceStep step) {
        String description = hidden(step.description());
        return description.equals(step.description())
                ? step
                : new SequenceStep(step.shape(), step.step(), step.follows(), description);
    }

    private ValueOrigin hidden(ValueOrigin origin) {
        return switch (origin) {
            case ValueOrigin.Declared declared -> declared;
            case ValueOrigin.Generated generated -> {
                String source = hidden(generated.source());
                yield source.equals(generated.source())
                        ? generated : new ValueOrigin.Generated(source);
            }
            case ValueOrigin.Derived derived -> {
                String description = hidden(derived.description());
                yield description.equals(derived.description())
                        ? derived : new ValueOrigin.Derived(derived.from(), description);
            }
        };
    }

    /**
     * A value with every text in it hidden, and every number whose digits hold a key turned into
     * the text that replaces it, since a number cannot hold letters. The names of an object's
     * members are left as they are.
     */
    JsonValue hidden(JsonValue value) {
        return switch (value) {
            case JsonValue.JsonString text -> {
                String written = hidden(text.value());
                yield written.equals(text.value()) ? value : JsonValue.of(written);
            }
            case JsonValue.JsonNumber number -> {
                String digits = number.value().toPlainString();
                String written = hidden(digits);
                yield written.equals(digits) ? value : JsonValue.of(written);
            }
            case JsonValue.JsonArray array -> {
                List<JsonValue> elements = new ArrayList<>(array.elements().size());
                boolean changed = false;
                for (JsonValue element : array.elements()) {
                    JsonValue written = hidden(element);
                    changed |= written != element;
                    elements.add(written);
                }
                yield changed ? JsonValue.array(elements) : value;
            }
            case JsonValue.JsonObject object -> {
                Map<String, JsonValue> members = new LinkedHashMap<>();
                boolean changed = false;
                for (Map.Entry<String, JsonValue> member : object.members().entrySet()) {
                    JsonValue written = hidden(member.getValue());
                    changed |= written != member.getValue();
                    members.put(member.getKey(), written);
                }
                yield changed ? JsonValue.object(members) : value;
            }
            case JsonValue.JsonBoolean ignored -> value;
            case JsonValue.JsonNull ignored -> value;
        };
    }

    /**
     * The exchange with everything that could hold a key replaced whole: what is passed on when the
     * keys could not be picked out of it. It says which operation was tried and what the API
     * answered with, and nothing else.
     */
    static Interaction hiddenWhole(Interaction interaction) {
        TestCase original = interaction.testCase();
        List<ParameterValue> values = original.parameterValues().stream()
                .map(value -> new ParameterValue(value.name(), value.location(),
                        JsonValue.of(MARKER), ValueOrigin.DECLARED))
                .toList();
        Optional<BodyValue> body = original.body().map(value -> new BodyValue(value.mediaType(),
                JsonValue.of(MARKER), ValueOrigin.DECLARED));
        Optional<Mutation> mutation = original.mutation().map(change -> new Mutation(change.of(),
                change.operator(), change.location(), MARKER, MARKER));
        Optional<SequenceStep> sequence = original.sequence().map(step -> new SequenceStep(
                step.shape(), step.step(), step.follows(), MARKER));
        TestCase testCase = new TestCase(original.id(), original.operation(), values, body,
                original.intent(), mutation, sequence);
        HttpRequestRecord request = new HttpRequestRecord(interaction.request().method(), MARKER,
                everyValueHidden(interaction.request().headers()), Optional.empty());
        String why = "RESTest could not pick the key out of this exchange, so it is kept without "
                + "its details";
        InteractionOutcome outcome = switch (interaction.outcome()) {
            case InteractionOutcome.Answered answered -> new InteractionOutcome.Answered(
                    new HttpResponseRecord(StatusLine.of(answered.response().statusCode()),
                            everyValueHidden(answered.response().headers()), Optional.empty()));
            case InteractionOutcome.MalformedResponse malformed ->
                    new InteractionOutcome.MalformedResponse(why,
                            malformed.statusLine().map(line -> StatusLine.of(line.statusCode())),
                            everyValueHidden(malformed.headers()), Optional.empty());
            // What it was waiting for when time ran out holds no key, and is kept.
            case InteractionOutcome.TransportFailure failure ->
                    new InteractionOutcome.TransportFailure(why, failure.timedOutWaitingFor());
        };
        return new Interaction(interaction.id(), testCase, request, outcome, interaction.sentAt(),
                interaction.elapsed());
    }

    private static List<Header> everyValueHidden(List<Header> headers) {
        return headers.stream().map(header -> Header.of(header.name(), MARKER)).toList();
    }

    private static <T> boolean same(Optional<T> one, Optional<T> other) {
        return one.isPresent() == other.isPresent()
                && (one.isEmpty() || one.get() == other.get());
    }
}
