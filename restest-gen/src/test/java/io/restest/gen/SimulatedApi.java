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

final class SimulatedApi {

    private static final String ADDRESS = "http://simulated.invalid";

    private static final String JSON = "application/json";

    private static final Pattern GAP = Pattern.compile("\\{([^{}]+)}");

    private static final Pattern WHOLE_NUMBER = Pattern.compile("-?[0-9]{1,18}");

    private final ApiModel model;

    private final Map<String, Map<Long, Stored>> stored = new HashMap<>();

    private final Map<String, Long> lastIdentifier = new HashMap<>();

    SimulatedApi(ApiModel model) {
        this.model = Objects.requireNonNull(model, "model");
    }

    Interaction answer(TestCase request) {
        Objects.requireNonNull(request, "request");
        Operation operation = model.operation(request.operation()).orElseThrow(() ->
                new IllegalArgumentException("the description has no " + request.operation()));
        return Interaction.answered(request,
                HttpRequestRecord.of(operation.method(), ADDRESS + operation.path()),
                response(operation, request), Instant.EPOCH, Duration.ZERO);
    }

    private HttpResponseRecord response(Operation operation, TestCase request) {
        return addressIfEveryGapHoldsAWholeNumber(operation.path(), request)
                .map(address -> respondAt(operation, request, address))
                .orElseGet(() -> status(400));
    }

    private HttpResponseRecord respondAt(Operation operation, TestCase request, Address address) {
        // After the 400 for a gap with no whole number, the 400 for a missing body comes before
        // the 404 for a thing not stored: a pinned status depends on this order.
        boolean oneThing = address.endsOn().isPresent();
        Thing thing = address.endsOn().orElse(null);
        HttpMethod method = operation.method();
        Optional<JsonValue.JsonObject> body = sentAsAnObject(request);
        boolean storesTheBody = method == HttpMethod.POST && !oneThing
                || method == HttpMethod.PUT && oneThing;
        if (storesTheBody && body.isEmpty()) {
            return status(400);
        }
        if (!address.namedBefore().stream().allMatch(this::isStored)) {
            return status(404);
        }
        if (method == HttpMethod.POST && !oneThing) {
            return create(operation, address.path(), body.get());
        }
        if (method == HttpMethod.GET) {
            return oneThing ? read(thing) : listOf(address.path());
        }
        if (method == HttpMethod.PUT && oneThing) {
            return replace(operation, thing, body.get());
        }
        if (method == HttpMethod.DELETE && oneThing) {
            return delete(operation, thing);
        }
        return status(success(operation));
    }

    private static Optional<Address> addressIfEveryGapHoldsAWholeNumber(String template,
            TestCase request) {
        String[] segments = template.substring(1).split("/", -1);
        StringBuilder path = new StringBuilder();
        List<Thing> named = new ArrayList<>();
        for (String segment : segments) {
            Matcher gap = GAP.matcher(segment);
            if (gap.matches()) {
                Optional<Long> identifier = wholeNumberIn(request, gap.group(1));
                if (identifier.isEmpty()) {
                    return Optional.empty();
                }
                named.add(new Thing(path.toString(), identifier.get()));
                path.append('/').append(identifier.get());
            } else {
                path.append('/').append(segment);
            }
        }
        Optional<Thing> endsOn = GAP.matcher(segments[segments.length - 1]).matches()
                ? Optional.of(named.removeLast())
                : Optional.empty();
        return Optional.of(new Address(path.toString(), named, endsOn));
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

    private Optional<Stored> find(Thing thing) {
        Stored found = stored.getOrDefault(kindIn(thing.listAddress()), Map.of()).get(thing.id());
        return found != null && holds(thing.listAddress(), found)
                ? Optional.of(found)
                : Optional.empty();
    }

    private static boolean holds(String listAddress, Stored found) {
        return found.listAddress().equals(listAddress) || listAddress.lastIndexOf('/') == 0;
    }

    private static String kindIn(String listAddress) {
        return listAddress.substring(listAddress.lastIndexOf('/') + 1);
    }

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

    private static Optional<JsonValue.JsonObject> sentAsAnObject(TestCase request) {
        return request.body()
                .filter(body -> body.sentAs().isEmpty())
                .map(BodyValue::value)
                .filter(JsonValue.JsonObject.class::isInstance)
                .map(JsonValue.JsonObject.class::cast);
    }

    private static JsonValue.JsonObject withIdentifier(JsonValue.JsonObject sent,
            long identifier) {
        Map<String, JsonValue> members = new LinkedHashMap<>();
        members.put("id", JsonValue.of(identifier));
        sent.members().forEach(members::putIfAbsent);
        return new JsonValue.JsonObject(members);
    }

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

    private record Address(String path, List<Thing> namedBefore, Optional<Thing> endsOn) {
    }

    private record Thing(String listAddress, long id) {
    }

    private record Stored(String listAddress, JsonValue.JsonObject value) {
    }
}
