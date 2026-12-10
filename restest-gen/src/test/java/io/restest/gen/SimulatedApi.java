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
package io.restest.gen;

import io.restest.core.execution.BodyValue;
import io.restest.core.execution.Header;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.HttpResponseRecord;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.ParameterValue;
import io.restest.core.execution.Payload;
import io.restest.core.execution.StatusLine;
import io.restest.core.execution.TestCase;
import io.restest.core.json.JsonText;
import io.restest.core.json.JsonValue;
import io.restest.core.model.ApiModel;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.Operation;
import io.restest.core.model.ParameterLocation;
import io.restest.core.model.ResponseModel;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A small REST API kept in memory, which answers the requests of a test as a simple real one
 * would, and the same way every time.
 *
 * <p>Some of the requests RESTest sends are built from what the API answered before: an identifier
 * it handed back, a request it accepted, a thing a short series of requests created. Testing those
 * parts of RESTest needs an API that answers. This one reads the operations of an API description
 * and follows a few rules over their addresses, such as {@code /owners/{ownerId}/pets}:
 *
 * <ul>
 *   <li>A {@code POST} to a list of things, such as {@code /owners}, stores the JSON object it was
 *       sent, with {@code id} set to the next whole number, and answers with it. Owners get 1, 2,
 *       3 and so on; pets have numbers of their own.</li>
 *   <li>A {@code GET} of one thing, such as {@code /owners/2}, answers 200 with it, or 404 when it
 *       is not stored. A {@code GET} of a list answers 200 with every thing stored in it, oldest
 *       first.</li>
 *   <li>A {@code PUT} of one thing replaces it, and a {@code DELETE} removes it. Each answers 404
 *       when the thing is not stored.</li>
 *   <li>A thing named earlier in the address, such as the owner in {@code /owners/2/pets}, must be
 *       stored, or the answer is 404.</li>
 *   <li>An identifier in the address that is not a whole number gets 400, and so does a body that
 *       is to be stored and is not a JSON object.</li>
 *   <li>Any other request gets the success status the description declares, with no body.</li>
 * </ul>
 *
 * <p>A thing is found only at the address it was created under. A pet created under an owner, at
 * {@code /owners/1/pets}, is not stored in {@code /pets}, so asking for {@code /pets/1} gets 404.
 *
 * <p>Every success uses the status the description declares for the operation, except a read,
 * which answers 200. Nothing is drawn by chance and nothing depends on the clock, so a run that
 * sends the same requests gets the same answers. {@link SeededRunsTest} relies on that.
 */
final class SimulatedApi {

    /** Where the simulated requests go: a name that can never be reached. */
    private static final String ADDRESS = "http://simulated.invalid";

    private static final String JSON = "application/json";

    /** One segment of an address that is a gap for an identifier, such as {@code {ownerId}}. */
    private static final Pattern GAP = Pattern.compile("\\{([^{}]+)}");

    /** At most 18 digits, so that it always fits in a {@code long}. */
    private static final Pattern WHOLE_NUMBER = Pattern.compile("-?[0-9]{1,18}");

    private final ApiModel model;

    /**
     * The things stored, by the address of the list they are in, such as {@code /owners/2/pets},
     * each list in the order its things were created.
     */
    private final Map<String, Map<Long, JsonValue.JsonObject>> stored = new HashMap<>();

    /**
     * The last identifier given, by the address the operation declares, so that the pets of every
     * owner share one count, as rows of one table do.
     */
    private final Map<String, Long> lastIdentifier = new HashMap<>();

    /**
     * An empty API for this description.
     *
     * @param model the description whose operations this API answers
     */
    SimulatedApi(ApiModel model) {
        this.model = Objects.requireNonNull(model, "model");
    }

    /**
     * What this API answers to a request, as the exchange a run would have recorded.
     *
     * @param request the request
     * @return the request and its answer
     * @throws IllegalArgumentException if the description has no such operation
     */
    Interaction answer(TestCase request) {
        Objects.requireNonNull(request, "request");
        Operation operation = model.operation(request.operation()).orElseThrow(() ->
                new IllegalArgumentException("the description has no " + request.operation()));
        return Interaction.answered(request,
                HttpRequestRecord.of(operation.method(), ADDRESS + operation.path()),
                response(operation, request), Instant.EPOCH, Duration.ZERO);
    }

    private HttpResponseRecord response(Operation operation, TestCase request) {
        String[] segments = operation.path().substring(1).split("/", -1);
        StringBuilder address = new StringBuilder();
        List<Thing> named = new ArrayList<>();
        for (String segment : segments) {
            Matcher gap = GAP.matcher(segment);
            if (gap.matches()) {
                Optional<Long> identifier = wholeNumberIn(request, gap.group(1));
                if (identifier.isEmpty()) {
                    return status(400);
                }
                named.add(new Thing(address.toString(), identifier.get()));
                address.append('/').append(identifier.get());
            } else {
                address.append('/').append(segment);
            }
        }
        boolean oneThing = GAP.matcher(segments[segments.length - 1]).matches();
        Thing thing = oneThing ? named.removeLast() : null;
        HttpMethod method = operation.method();
        Optional<JsonValue.JsonObject> body = sentAsAnObject(request);
        boolean storesTheBody = method == HttpMethod.POST && !oneThing
                || method == HttpMethod.PUT && oneThing;
        if (storesTheBody && body.isEmpty()) {
            return status(400);
        }
        if (!named.stream().allMatch(this::isStored)) {
            return status(404);
        }
        if (method == HttpMethod.POST && !oneThing) {
            return create(operation, address.toString(), body.get());
        }
        if (method == HttpMethod.GET) {
            return oneThing ? read(thing) : list(address.toString());
        }
        if (method == HttpMethod.PUT && oneThing) {
            return replace(operation, thing, body.get());
        }
        if (method == HttpMethod.DELETE && oneThing) {
            return delete(operation, thing);
        }
        return status(success(operation));
    }

    private HttpResponseRecord create(Operation operation, String list,
            JsonValue.JsonObject sent) {
        long identifier = lastIdentifier.merge(operation.path(), 1L, Long::sum);
        JsonValue.JsonObject created = withIdentifier(sent, identifier);
        stored.computeIfAbsent(list, empty -> new LinkedHashMap<>()).put(identifier, created);
        return json(success(operation), created);
    }

    private HttpResponseRecord read(Thing thing) {
        JsonValue.JsonObject found = stored.getOrDefault(thing.list(), Map.of()).get(thing.id());
        return found == null ? status(404) : json(200, found);
    }

    private HttpResponseRecord list(String list) {
        return json(200, new JsonValue.JsonArray(
                List.copyOf(stored.getOrDefault(list, Map.of()).values())));
    }

    private HttpResponseRecord replace(Operation operation, Thing thing,
            JsonValue.JsonObject sent) {
        if (!isStored(thing)) {
            return status(404);
        }
        stored.get(thing.list()).put(thing.id(), withIdentifier(sent, thing.id()));
        return status(success(operation));
    }

    private HttpResponseRecord delete(Operation operation, Thing thing) {
        if (!isStored(thing)) {
            return status(404);
        }
        stored.get(thing.list()).remove(thing.id());
        return status(success(operation));
    }

    private boolean isStored(Thing thing) {
        return stored.getOrDefault(thing.list(), Map.of()).containsKey(thing.id());
    }

    /**
     * The identifier written in the address for this gap, when it is a whole number. A value that
     * is missing, or that is not text or a number, is not one.
     */
    private static Optional<Long> wholeNumberIn(TestCase request, String gap) {
        Optional<JsonValue> sent = request.parameterValues().stream()
                .filter(value -> value.location() == ParameterLocation.PATH
                        && value.name().equals(gap))
                .map(ParameterValue::value)
                .findFirst();
        String written = switch (sent.orElse(null)) {
            case JsonValue.JsonString text -> text.value();
            case JsonValue.JsonNumber number -> JsonText.write(number);
            case null, default -> "";
        };
        return WHOLE_NUMBER.matcher(written).matches()
                ? Optional.of(Long.parseLong(written))
                : Optional.empty();
    }

    /**
     * The body as a JSON object, when it arrives as one: not sent as some other text, nor under
     * another media type.
     */
    private static Optional<JsonValue.JsonObject> sentAsAnObject(TestCase request) {
        return request.body()
                .filter(body -> body.sentAs().isEmpty())
                .map(BodyValue::value)
                .filter(JsonValue.JsonObject.class::isInstance)
                .map(JsonValue.JsonObject.class::cast);
    }

    /** What was sent, with {@code id} first and set to this number. */
    private static JsonValue.JsonObject withIdentifier(JsonValue.JsonObject sent,
            long identifier) {
        Map<String, JsonValue> members = new LinkedHashMap<>();
        members.put("id", JsonValue.of(identifier));
        sent.members().forEach(members::putIfAbsent);
        return new JsonValue.JsonObject(members);
    }

    /** The first success status the description declares, 200 for a range or for none. */
    private static int success(Operation operation) {
        return operation.responses().stream()
                .map(ResponseModel::status)
                .filter(status -> status.startsWith("2"))
                .findFirst()
                .map(status -> status.equals("2XX") ? 200 : Integer.parseInt(status))
                .orElse(200);
    }

    private static HttpResponseRecord status(int code) {
        return HttpResponseRecord.of(code);
    }

    private static HttpResponseRecord json(int code, JsonValue value) {
        byte[] content = JsonText.write(value).getBytes(StandardCharsets.UTF_8);
        return new HttpResponseRecord(StatusLine.of(code), List.of(Header.of("Content-Type",
                JSON)), Optional.of(Payload.of(content, JSON)));
    }

    /** One thing an address names: the list it is in, and its number there. */
    private record Thing(String list, long id) {
    }
}
