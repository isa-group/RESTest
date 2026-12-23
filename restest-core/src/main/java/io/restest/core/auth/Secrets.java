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
 * The keys of a run, and the hiding of them. A key is replaced by its mask, such as
 * {@code REDACTED-AUTH.api_key}, in the spellings {@code KeyFinder} looks for, whole or in pieces
 * of 8 characters or more: in the values, origins and descriptions of a test case and the path of
 * its mutation, in the address, headers and body of the request, and in the reason phrase, headers,
 * body and reason of failure of what came back. The names of parameters and of JSON members stay,
 * as do the media type a test case chose for its body and names RESTest gives, such as a mutation
 * operator. {@link CredentialedEngine} passes each exchange through here before anything else sees
 * it. When hiding throws a {@link RuntimeException} or a {@link StackOverflowError}, the exchange
 * is passed on with its values, address, bodies, mutation path, descriptions and reasons replaced
 * or dropped, the names of headers and parameters kept, and counted.
 */
public final class Secrets {

    /**
     * The text every mask begins with, so that a reader of what a run kept can tell a key was taken
     * out: the check of replies against the document passes over what hiding changed.
     */
    public static final String MARKER = "REDACTED-AUTH";

    /**
     * The fewest characters a key may have, also the least of a key taken for its beginning at the
     * end of a text cut short: a shorter key would be hidden inside ordinary words and numbers too.
     * With a scheme named {@code abc}, a key {@code abc==} typed alone reads as the key {@code =}
     * for it, which this length refuses.
     */
    static final int SHORTEST_KEY = KeyFinder.SHORTEST_HALF_KEY;

    private final KeyFinder keys;

    private final AtomicLong hiddenWhole = new AtomicLong();

    private final AtomicLong repliesWithEchoedKey = new AtomicLong();

    Secrets(Collection<Secret> secrets) {
        Objects.requireNonNull(secrets, "secrets");
        this.keys = new KeyFinder(secrets);
    }

    /** Nothing to hide, as for a run handed no key. */
    static Secrets none() {
        return new Secrets(List.of());
    }

    /** Whether there is nothing to hide. */
    boolean isEmpty() {
        return keys.isEmpty();
    }

    /**
     * How many exchanges were passed on with their values, address, bodies, descriptions and
     * reasons replaced or dropped, since hiding failed on them; a run says so when it is not zero.
     */
    public long hiddenWhole() {
        return hiddenWhole.get();
    }

    /**
     * How many replies held a key, in a header, the body or the words after the status code, and
     * had it hidden there: such a reply is no longer what the API sent.
     */
    public long repliesWithEchoedKey() {
        return repliesWithEchoedKey.get();
    }

    /**
     * The exchange with its keys hidden as the class says, under the same identity; the same
     * exchange when nothing was hidden. On a {@link RuntimeException} or a
     * {@link StackOverflowError} of the hiding, {@link #hiddenWhole(Interaction)} gives what is
     * passed on.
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
                repliesWithEchoedKey.incrementAndGet();
            }
            return new Interaction(interaction.id(), testCase, request, outcome,
                    interaction.sentAt(), interaction.elapsed());
        } catch (RuntimeException | StackOverflowError couldNotPickThemOut) {
            hiddenWhole.incrementAndGet();
            return hiddenWhole(interaction);
        }
    }

    /**
     * A text with each key in it replaced by its mask, in the spellings and pieces the class names.
     */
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

    // Read one byte to one character, as ISO-8859-1, so that bytes that are not text come out as
    // they went in; a key is plain ASCII, so it is found in UTF-8 the same.
    private byte[] hidden(byte[] bytes, boolean mayEndHalfway) {
        String read = new String(bytes, StandardCharsets.ISO_8859_1);
        String written = hidden(read, mayEndHalfway);
        return written.equals(read) ? bytes : written.getBytes(StandardCharsets.ISO_8859_1);
    }

    // A body the API stopped sending, or kept in part, may end halfway through a key. One with a
    // wireLength is cut back to its length, since Payload refuses more content than wireLength.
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
     * A value with every text in it hidden; a number whose digits hold a key becomes a text, since
     * a number cannot hold the mask. The names of the members of an object are left as they are.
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
     * The exchange with its values, address, bodies, mutation path, descriptions and reasons
     * replaced or dropped: what is passed on when hiding fails. The operation, the method, the
     * status code and the names of headers and parameters stay.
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
