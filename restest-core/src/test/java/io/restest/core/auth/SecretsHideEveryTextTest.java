package io.restest.core.auth;

import static io.restest.core.auth.CredentialModels.KEY;
import static io.restest.core.auth.CredentialModels.PLAIN_PART_OF_KEY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.restest.core.execution.BodyValue;
import io.restest.core.execution.Header;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.HttpResponseRecord;
import io.restest.core.execution.Intent;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.InteractionId;
import io.restest.core.execution.InteractionOutcome;
import io.restest.core.execution.Mutation;
import io.restest.core.execution.ParameterValue;
import io.restest.core.execution.Payload;
import io.restest.core.execution.SequenceStep;
import io.restest.core.execution.StatusLine;
import io.restest.core.execution.TestCase;
import io.restest.core.execution.TestCaseId;
import io.restest.core.execution.ValueOrigin;
import io.restest.core.json.JsonText;
import io.restest.core.json.JsonValue;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.OperationId;
import io.restest.core.model.ParameterLocation;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class SecretsHideEveryTextTest {

    private static final String MASK = "REDACTED-AUTH.api_key";

    private static final String PLANTED = "sent with " + KEY + " in it";

    private static final Set<Class<?>> TEXTS = Set.of(String.class, byte[].class);

    private static final Set<Class<?>> NO_TEXT = Set.of(Boolean.class, Character.class,
            Byte.class, Short.class, Integer.class, Long.class, Float.class, Double.class,
            Instant.class, Duration.class);

    private static final RecordField MEMBER_NAMES =
            new RecordField(JsonValue.JsonObject.class, "members");

    private static final List<LeftAlone> LEFT_ALONE = List.of(
            new LeftAlone(InteractionId.class, "value",
                    "an identifier RESTest makes up for each interaction"),
            new LeftAlone(TestCaseId.class, "value",
                    "an identifier RESTest makes up for each test case"),
            new LeftAlone(OperationId.class, "value",
                    "the name the document gives an operation, or its method and path"),
            new LeftAlone(ParameterValue.class, "name",
                    "the name the document gives a parameter: a key is its value, never its name"),
            new LeftAlone(BodyValue.class, "mediaType",
                    "the media type the document declares for a body, or one from a list of "
                            + "RESTest when a change sends the body under another"),
            new LeftAlone(Mutation.class, "operator",
                    "the name of a kind of change RESTest makes"),
            new LeftAlone(SequenceStep.class, "shape",
                    "the name of a kind of series RESTest sends"),
            new LeftAlone(StatusLine.class, "protocolVersion",
                    "the protocol a reply came over, named by OkHttp from a fixed list"),
            new LeftAlone(MEMBER_NAMES.owner(), MEMBER_NAMES.name(),
                    "the names of the members of a JSON object: written by the document, by a "
                            + "dictionary or by RESTest, or taken from an earlier reply, which "
                            + "Secrets hid as bytes before it was read"));

    private static final List<Interaction> INTERACTIONS = interactions();

    private final Secrets secrets = new Secrets(List.of(new Secret(KEY, MASK)));

    @Test
    void a_key_planted_in_any_text_of_an_interaction_is_hidden() {
        for (Interaction interaction : INTERACTIONS) {
            assertThat(whereTheKeyIs(interaction, "Interaction"))
                    .describedAs("an interaction holds a key before any is planted in it")
                    .isEmpty();
        }
        List<String> letThrough = new ArrayList<>();
        for (TextPlace place : textsToHide()) {
            for (Interaction interaction : INTERACTIONS) {
                letThrough.addAll(plantHideAndReportWhatGotThrough(place, interaction));
            }
        }
        assertThat(letThrough)
                .describedAs("texts of an interaction that carry a key past Secrets: hide each in "
                        + "Secrets or, if a key handed to a run cannot be in it, add it to "
                        + "LEFT_ALONE with the reason, such as a text only RESTest or the document "
                        + "writes")
                .isEmpty();
    }

    private List<String> plantHideAndReportWhatGotThrough(TextPlace place, Interaction interaction) {
        Optional<Interaction> planted = place.plantedIn(interaction);
        if (planted.isEmpty()) {
            return List.of();
        }
        assertThat(whereTheKeyIs(planted.get(), "Interaction"))
                .describedAs("the key planted at %s is there before Secrets sees it", place)
                .isNotEmpty();
        long keptWithoutDetailsBefore = secrets.hiddenWhole();

        Interaction hidden = secrets.hidden(planted.get());

        List<String> letThrough = new ArrayList<>();
        whereTheKeyIs(hidden, "Interaction").forEach(where -> letThrough.add(place
                + " (" + place.field() + "): the key planted there came out at " + where));
        if (secrets.hiddenWhole() != keptWithoutDetailsBefore) {
            letThrough.add(place + " (" + place.field() + "): Secrets could not pick the "
                    + "key out, and kept the interaction without its details");
        }
        return letThrough;
    }

    @Test
    void the_interactions_the_key_is_planted_in_reach_every_text_not_left_alone() {
        List<String> unreached = textsToHide().stream()
                .filter(place -> INTERACTIONS.stream()
                        .noneMatch(interaction -> place.plantedIn(interaction).isPresent()))
                .map(place -> place + " (" + place.field() + ")")
                .toList();

        assertThat(unreached)
                .describedAs("texts no interaction here holds, so no key was planted in them: give "
                        + "one of the interactions here that part, with every optional part present "
                        + "and an element in every list on the way")
                .isEmpty();
    }

    @Test
    void every_text_left_alone_is_still_a_record_field_an_interaction_holds() {
        Set<RecordField> held = textsOf(Interaction.class).stream()
                .map(TextPlace::field)
                .collect(Collectors.toSet());

        // Asked of the record too: the walk never reaches the field of the names of JSON members.
        assertThat(LEFT_ALONE.stream()
                .filter(leftAlone -> !leftAlone.field().exists()
                        || !held.contains(leftAlone.field()))
                .map(leftAlone -> leftAlone.field() + ", left alone as " + leftAlone.why())
                .toList())
                .describedAs("texts in LEFT_ALONE that are no longer a field of their record, or "
                        + "that no interaction holds any more: take them off the list, or name them "
                        + "again, so that nothing is left alone under a name that may come to mean "
                        + "something else")
                .isEmpty();
    }

    @Test
    void texts_of_fails_naming_a_part_it_cannot_look_into() {
        assertThatThrownBy(() -> textsOf(WithAMap.class))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("java.util.Map<java.lang.String, java.lang.String>")
                .hasMessageContaining("WithAMap.byName");
    }

    private record WithAMap(Map<String, String> byName) {
    }

    private static List<TextPlace> textsToHide() {
        Set<RecordField> leftAlone = LEFT_ALONE.stream().map(LeftAlone::field)
                .collect(Collectors.toSet());
        return textsOf(Interaction.class).stream()
                .filter(place -> !leftAlone.contains(place.field()))
                .toList();
    }

    private static List<TextPlace> textsOf(Class<?> root) {
        List<TextPlace> found = new ArrayList<>();
        walk(root, root, List.of(), new HashSet<>(), found);
        return found;
    }

    private static void walk(Class<?> root, Type declared, List<Segment> segments,
            Set<Class<?>> onTheWay, List<TextPlace> found) {
        if (declared instanceof ParameterizedType generic
                && (generic.getRawType() == Optional.class || generic.getRawType() == List.class)) {
            walk(root, generic.getActualTypeArguments()[0],
                    with(segments, new Segment.Inside((Class<?>) generic.getRawType())), onTheWay, found);
            return;
        }
        if (!(declared instanceof Class<?> type)) {
            throw cannotLookInto(declared, new TextPlace(root, segments, Object.class));
        }
        if (type == JsonValue.class) {
            found.add(new TextPlace(root, segments, type));
            found.add(new TextPlace(root, with(segments, new Segment.MemberNames()), type));
            return;
        }
        if (TEXTS.contains(type)) {
            found.add(new TextPlace(root, segments, type));
            return;
        }
        if (type.isPrimitive() || type.isEnum() || NO_TEXT.contains(type)) {
            return;
        }
        if (!onTheWay.add(type)) {
            throw new AssertionError(new TextPlace(root, segments, type) + " holds a "
                    + nameOf(type) + " inside a " + nameOf(type) + ", and the walk would never "
                    + "end: teach it where to stop");
        }
        if (type.isRecord()) {
            for (RecordComponent field : type.getRecordComponents()) {
                walk(root, field.getGenericType(),
                        with(segments, new Segment.Part(new RecordField(type, field.getName()))),
                        onTheWay, found);
            }
        } else if (type.isSealed()) {
            for (Class<?> kind : type.getPermittedSubclasses()) {
                walk(root, kind, with(segments, new Segment.OfKind(kind)), onTheWay, found);
            }
        } else {
            throw cannotLookInto(type, new TextPlace(root, segments, type));
        }
        onTheWay.remove(type);
    }

    private static AssertionError cannotLookInto(Type type, TextPlace place) {
        return new AssertionError("the walk does not know how to look into "
                + type.getTypeName() + ", at " + place + ": teach it how to reach every text "
                + "inside, or that there is none");
    }

    private static List<Segment> with(List<Segment> segments, Segment next) {
        return Stream.concat(segments.stream(), Stream.of(next)).toList();
    }

    private sealed interface Segment {

        record Part(RecordField field) implements Segment {
        }

        record Inside(Class<?> container) implements Segment {
        }

        record OfKind(Class<?> kind) implements Segment {
        }

        record MemberNames() implements Segment {
        }
    }

    private record RecordField(Class<?> owner, String name) {

        boolean exists() {
            return owner.isRecord() && Arrays.stream(owner.getRecordComponents())
                    .anyMatch(field -> field.getName().equals(name));
        }

        @Override
        public String toString() {
            return nameOf(owner) + "." + name;
        }
    }

    private record LeftAlone(Class<?> owner, String name, String why) {

        RecordField field() {
            return new RecordField(owner, name);
        }
    }

    private record TextPlace(Class<?> root, List<Segment> segments, Class<?> textType) {

        RecordField field() {
            if (segments.getLast() instanceof Segment.MemberNames) {
                return MEMBER_NAMES;
            }
            for (Segment segment : segments.reversed()) {
                if (segment instanceof Segment.Part(RecordField field)) {
                    return field;
                }
            }
            throw new AssertionError(this + " is the interaction itself, not a part of it");
        }

        Optional<Interaction> plantedIn(Interaction interaction) {
            Object planted;
            if (segments.getLast() instanceof Segment.MemberNames) {
                planted = JsonValue.object(Map.of(PLANTED, JsonValue.of("a value")));
            } else if (textType == String.class) {
                planted = PLANTED;
            } else if (textType == JsonValue.class) {
                planted = JsonValue.of(PLANTED);
            } else if (textType == byte[].class) {
                planted = PLANTED.getBytes(StandardCharsets.UTF_8);
            } else {
                throw new AssertionError("no way to plant a key in a " + textType.getTypeName());
            }
            return SecretsHideEveryTextTest.plantedIn(interaction, segments, planted)
                    .map(Interaction.class::cast);
        }

        @Override
        public String toString() {
            StringBuilder written = new StringBuilder(nameOf(root));
            for (Segment segment : segments) {
                switch (segment) {
                    case Segment.Part(RecordField field) -> written.append('.').append(field.name());
                    case Segment.Inside(Class<?> container) ->
                            written.append(container == List.class ? "[]" : "");
                    case Segment.OfKind(Class<?> kind) ->
                            written.append('(').append(kind.getSimpleName()).append(')');
                    case Segment.MemberNames ignored -> written.append("{member names}");
                }
            }
            return written.toString();
        }
    }

    private static Optional<Object> plantedIn(Object value, List<Segment> segments, Object planted) {
        if (segments.isEmpty()) {
            return Optional.of(planted);
        }
        List<Segment> rest = segments.subList(1, segments.size());
        return switch (segments.getFirst()) {
            case Segment.Part(RecordField field) -> {
                Object[] parts = partsOf(value);
                int at = Arrays.stream(value.getClass().getRecordComponents())
                        .map(RecordComponent::getName).toList().indexOf(field.name());
                yield plantedIn(parts[at], rest, planted).map(part -> {
                    parts[at] = part;
                    return rebuilt(value.getClass(), parts);
                });
            }
            case Segment.Inside inside when value instanceof Optional<?> optional ->
                    optional.flatMap(held -> plantedIn(held, rest, planted))
                            .<Object>map(Optional::of);
            case Segment.Inside inside -> {
                List<?> elements = (List<?>) value;
                for (int i = 0; i < elements.size(); i++) {
                    Optional<Object> changed = plantedIn(elements.get(i), rest, planted);
                    if (changed.isPresent()) {
                        List<Object> written = new ArrayList<>(elements);
                        written.set(i, changed.get());
                        yield Optional.of(List.copyOf(written));
                    }
                }
                yield Optional.empty();
            }
            case Segment.OfKind(Class<?> kind) -> kind.isInstance(value)
                    ? plantedIn(value, rest, planted) : Optional.empty();
            // The JSON value is replaced whole by an object whose one member is named with the key.
            case Segment.MemberNames ignored -> Optional.of(planted);
        };
    }

    private static Object[] partsOf(Object record) {
        RecordComponent[] components = record.getClass().getRecordComponents();
        Object[] parts = new Object[components.length];
        try {
            for (int i = 0; i < components.length; i++) {
                parts[i] = components[i].getAccessor().invoke(record);
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("the parts of " + nameOf(record.getClass())
                    + " could not be read", e);
        }
        return parts;
    }

    private static Object rebuilt(Class<?> record, Object[] parts) {
        Class<?>[] types = Arrays.stream(record.getRecordComponents())
                .map(RecordComponent::getType)
                .toArray(Class<?>[]::new);
        try {
            return record.getDeclaredConstructor(types).newInstance(parts);
        } catch (InvocationTargetException refused) {
            throw new AssertionError("a " + nameOf(record) + " refused the planted text: "
                    + refused.getCause().getMessage() + "; plant one it accepts",
                    refused.getCause());
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("a " + nameOf(record) + " could not be built again", e);
        }
    }

    private static List<String> whereTheKeyIs(Object value, String where) {
        return switch (value) {
            case String text -> text.contains(PLAIN_PART_OF_KEY) ? List.of(where) : List.of();
            case byte[] bytes -> new String(bytes, StandardCharsets.ISO_8859_1).contains(PLAIN_PART_OF_KEY)
                    ? List.of(where) : List.of();
            case JsonValue json -> JsonText.write(json).contains(PLAIN_PART_OF_KEY) ? List.of(where) : List.of();
            case Optional<?> optional -> optional.map(held -> whereTheKeyIs(held, where))
                    .orElse(List.of());
            case List<?> elements -> {
                List<String> found = new ArrayList<>();
                for (int i = 0; i < elements.size(); i++) {
                    found.addAll(whereTheKeyIs(elements.get(i), where + "[" + i + "]"));
                }
                yield found;
            }
            case Record record -> {
                List<String> found = new ArrayList<>();
                RecordComponent[] components = record.getClass().getRecordComponents();
                Object[] parts = partsOf(record);
                for (int i = 0; i < components.length; i++) {
                    found.addAll(whereTheKeyIs(parts[i], where + "." + components[i].getName()));
                }
                yield found;
            }
            default -> List.of();
        };
    }

    private static String nameOf(Class<?> type) {
        return type.getCanonicalName().substring(type.getPackageName().length() + 1);
    }

    private static List<Interaction> interactions() {
        InteractionId earlier = InteractionId.of("c0ffee00-the-exchange-before");
        Instant sentAt = Instant.parse("2026-12-10T10:00:00Z");
        // Answered; a value of every origin; a body RESTest made and sent as exact text; a change.
        Interaction answered = new Interaction(InteractionId.generate(),
                new TestCase(TestCaseId.generate(), OperationId.of("addPet"),
                        List.of(ParameterValue.of("status", ParameterLocation.QUERY,
                                        JsonValue.of("sold"), ValueOrigin.declared(
                                                ValueOrigin.Declared.Statement.EXAMPLE)),
                                ParameterValue.of("limit", ParameterLocation.QUERY,
                                        JsonValue.of("10"), new ValueOrigin.Generated("random")),
                                ParameterValue.of("ownerId", ParameterLocation.PATH,
                                        JsonValue.of("3"), new ValueOrigin.Derived(earlier,
                                                "the id of the owner just created"))),
                        Optional.of(new BodyValue("application/json",
                                JsonValue.object(Map.of("name", JsonValue.of("Rex"))),
                                new ValueOrigin.Generated("random"),
                                Optional.of("{\"name\":\"Rex\"}"))),
                        Intent.REFUSAL_EXPECTED,
                        Optional.of(new Mutation(earlier, "dropRequired", ParameterLocation.QUERY,
                                "limit", "left out the required query parameter 'limit'")),
                        Optional.empty()),
                request(),
                new InteractionOutcome.Answered(new HttpResponseRecord(
                        new StatusLine(400, Optional.of("Bad Request"), Optional.of("http/1.1")),
                        List.of(Header.of("Content-Type", "application/json")),
                        Optional.of(Payload.text("{\"error\":\"limit\"}", "application/json")))),
                sentAt, Duration.ofMillis(42));
        // A reply that broke off; a body taken from an earlier reply; a later segment of a series.
        Interaction malformed = new Interaction(InteractionId.generate(),
                new TestCase(TestCaseId.generate(), OperationId.of("getPet"), List.of(),
                        Optional.of(new BodyValue("application/json",
                                JsonValue.object(Map.of("id", JsonValue.of("7"))),
                                new ValueOrigin.Derived(earlier, "the pet just created"),
                                Optional.empty())),
                        Intent.UNKNOWN, Optional.empty(),
                        Optional.of(new SequenceStep("readAfterDelete", 2, List.of(earlier),
                                "read the pet the API said it deleted"))),
                request(),
                new InteractionOutcome.MalformedResponse("the reply stopped after 9 bytes",
                        Optional.of(new StatusLine(200, Optional.of("OK"), Optional.of("h2"))),
                        List.of(Header.of("Content-Length", "4096")),
                        Optional.of(Payload.partial("{\"id\": 7".getBytes(StandardCharsets.UTF_8),
                                "application/json", 4096))),
                sentAt, Duration.ofMillis(42));
        // A request time ran out on; a body the document stated.
        Interaction unanswered = new Interaction(InteractionId.generate(),
                new TestCase(TestCaseId.generate(), OperationId.of("listPets"), List.of(),
                        Optional.of(new BodyValue("application/json", JsonValue.of("{}"),
                                ValueOrigin.DECLARED, Optional.empty())),
                        Intent.UNKNOWN, Optional.empty(), Optional.empty()),
                request(),
                new InteractionOutcome.TransportFailure("SocketTimeoutException: timeout",
                        Optional.of(InteractionOutcome.TransportFailure.Wait.REPLY)),
                sentAt, Duration.ofSeconds(30));
        return List.of(answered, malformed, unanswered);
    }

    private static HttpRequestRecord request() {
        return new HttpRequestRecord(HttpMethod.POST, "https://api.example/pets?limit=10",
                List.of(Header.of("Accept", "application/json")),
                Optional.of(Payload.text("{\"name\":\"Rex\"}", "application/json")));
    }
}
