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
 * <p>A list directly under the root, such as {@code /pets}, also holds the things of its kind
 * created in a list nested deeper, such as {@code /owners/1/pets}. The kind of a thing is the last
 * segment of the address of its list. So a read, a replacement or a deletion of {@code /pets/3},
 * and a read of {@code /pets}, find a pet created under an owner. A list nested deeper holds only
 * the things created in it: {@code /owners/2/pets/3} gets 404 for a pet of owner 1. Deleting a
 * thing leaves what was created under it, and a list directly under the root still finds it:
 * after {@code DELETE /owners/1}, {@code /pets} still holds the pets of owner 1.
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
     * The things stored, by their kind and then by their identifier, oldest first. The kind is the
     * last segment of the address of the list a thing was created in: {@code pets} for a pet
     * created at {@code /owners/2/pets}.
     */
    private final Map<String, Map<Long, Stored>> stored = new HashMap<>();

    /**
     * The last identifier given to a thing of each kind, so that the pets of every owner share one
     * count, as rows of one table do, and two things of one kind never share a number.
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
     * What this API answers to a request, as an exchange. Only the test case and the answer are
     * real: the request record holds the path template, not the address sent, and the times are
     * placeholders, because generation reads neither.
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
        // A request that is badly formed is refused with 400 before anything is looked up; 404
        // only follows. A pinned status depends on this order.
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
        // When the address ends with an identifier, the request is about that thing, and the
        // things named before it must be stored. Otherwise it is about the list at the address.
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
            return oneThing ? read(thing) : listOf(address.toString());
        }
        if (method == HttpMethod.PUT && oneThing) {
            return replace(operation, thing, body.get());
        }
        if (method == HttpMethod.DELETE && oneThing) {
            return delete(operation, thing);
        }
        return status(success(operation));
    }

    private HttpResponseRecord create(Operation operation, String listAddress,
            JsonValue.JsonObject sent) {
        String kind = kindIn(listAddress);
        long identifier = lastIdentifier.merge(kind, 1L, Long::sum);
        JsonValue.JsonObject created = withIdentifier(sent, identifier);
        stored.computeIfAbsent(kind, none -> new LinkedHashMap<>())
                .put(identifier, new Stored(listAddress, created));
        return json(success(operation), created);
    }

    private HttpResponseRecord read(Thing thing) {
        return find(thing).map(found -> json(200, found.value())).orElseGet(() -> status(404));
    }

    private HttpResponseRecord listOf(String listAddress) {
        List<JsonValue> things = new ArrayList<>();
        for (Stored found : stored.getOrDefault(kindIn(listAddress), Map.of()).values()) {
            if (holds(listAddress, found)) {
                things.add(found.value());
            }
        }
        return json(200, new JsonValue.JsonArray(things));
    }

    private HttpResponseRecord replace(Operation operation, Thing thing,
            JsonValue.JsonObject sent) {
        Optional<Stored> found = find(thing);
        if (found.isEmpty()) {
            return status(404);
        }
        stored.get(kindIn(thing.listAddress())).put(thing.id(),
                new Stored(found.get().listAddress(), withIdentifier(sent, thing.id())));
        return status(success(operation));
    }

    private HttpResponseRecord delete(Operation operation, Thing thing) {
        if (!isStored(thing)) {
            return status(404);
        }
        stored.get(kindIn(thing.listAddress())).remove(thing.id());
        return status(success(operation));
    }

    private boolean isStored(Thing thing) {
        return find(thing).isPresent();
    }

    /** The thing an address names, when the list at its address holds it. */
    private Optional<Stored> find(Thing thing) {
        Stored found = stored.getOrDefault(kindIn(thing.listAddress()), Map.of()).get(thing.id());
        return found != null && holds(thing.listAddress(), found)
                ? Optional.of(found)
                : Optional.empty();
    }

    /**
     * Whether the list at this address holds a stored thing of its kind: one created in it, or,
     * for a list directly under the root, such as {@code /pets}, one created in any list of that
     * kind.
     */
    private static boolean holds(String listAddress, Stored found) {
        return found.listAddress().equals(listAddress) || listAddress.lastIndexOf('/') == 0;
    }

    /** The kind of the things in a list: the last segment of its address, such as {@code pets}. */
    private static String kindIn(String listAddress) {
        return listAddress.substring(listAddress.lastIndexOf('/') + 1);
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

    /**
     * One thing an address names: the address of the list it is in, and its number among the
     * things of its kind.
     */
    private record Thing(String listAddress, long id) {
    }

    /** A thing stored, and the address of the list it was created in. */
    private record Stored(String listAddress, JsonValue.JsonObject value) {
    }
}
