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

import static io.restest.core.auth.CredentialPlanTest.CORE;
import static io.restest.core.auth.CredentialPlanTest.KEY;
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks that a key handed to a run gets past {@link Secrets} in no text an exchange with the API
 * holds, a text added to the exchange after this test was written included.
 *
 * <p>Every exchange passes through {@link Secrets} before anything shows it, writes it or keeps it,
 * and {@link Secrets} hides a key by visiting the texts of an exchange one by one, by name. A text
 * added to the exchange later, and not visited there too, would carry a key onto the screen, into
 * the reports and into the stored run. So this test finds the texts for itself: it looks into an
 * {@link Interaction} part by part, down to every text it holds, plants a key in each text in turn,
 * passes the exchange through {@link Secrets}, and fails, naming the text, wherever the key comes
 * out again.
 *
 * <p>A few texts are left alone on purpose, because a key handed to a run cannot be in them: each
 * is named in {@link #LEFT_ALONE} with the reason. A part this test does not know how to look into
 * fails it, rather than being passed over.
 */
class SecretsHideEveryTextTest {

    private static final String MASK = "REDACTED-AUTH.api_key";

    /** What a planted text says: the key, with words around it, as a key is usually found. */
    private static final String PLANTED = "sent with " + KEY + " in it";

    /** The types a key can be written into, besides a JSON value. */
    private static final Set<Class<?>> TEXTS = Set.of(String.class, byte[].class);

    /** Types that hold no text, besides the primitives and the enums. */
    private static final Set<Class<?>> NO_TEXT = Set.of(Boolean.class, Character.class,
            Byte.class, Short.class, Integer.class, Long.class, Float.class, Double.class,
            Instant.class, Duration.class);

    /**
     * The names of the members of a JSON object. Not a field the walk reaches: the walk treats a
     * JSON value as a whole, and this stands for the names only, under the name of the field that
     * holds them with their values.
     */
    private static final RecordField MEMBER_NAMES =
            new RecordField(JsonValue.JsonObject.class, "members");

    /**
     * The texts this test does not require {@link Secrets} to hide, each with the reason a key
     * handed to a run cannot be in it. Every other text of an exchange must be hidden.
     *
     * <p>Each entry is a field of a record, or the names of the members of JSON objects, and is
     * left alone wherever an exchange holds it: on every way to it the walk finds today, and on
     * any way a later change adds. So a new field of one of these types, or a new JSON value, is
     * left alone without anyone deciding, and whoever adds one checks that the reason still holds
     * there.
     */
    private static final List<LeftAlone> LEFT_ALONE = List.of(
            new LeftAlone(InteractionId.class, "value",
                    "an identifier RESTest makes up for each exchange"),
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

    /**
     * The exchanges keys are planted in. Between them they hold every kind of outcome and of
     * origin, in every place either can be, every optional part, and an element in every list;
     * and no text in them holds a key until one is planted.
     */
    private static final List<Interaction> EXCHANGES = exchanges();

    private final Secrets secrets = new Secrets(List.of(new Secret(KEY, MASK)));

    @Test
    @DisplayName("a key planted in any text of an exchange is hidden, wherever that text is")
    void a_key_planted_in_any_text_is_hidden() {
        for (Interaction exchange : EXCHANGES) {
            assertThat(whereTheKeyIs(exchange, "Interaction"))
                    .describedAs("an exchange holds a key before any is planted in it")
                    .isEmpty();
        }
        List<String> letThrough = new ArrayList<>();
        for (Place place : textsToHide()) {
            for (Interaction exchange : EXCHANGES) {
                Optional<Interaction> planted = place.plantedIn(exchange);
                if (planted.isEmpty()) {
                    continue;
                }
                assertThat(whereTheKeyIs(planted.get(), "Interaction"))
                        .describedAs("the key planted at %s is there before Secrets sees it", place)
                        .isNotEmpty();
                long keptWithoutDetailsBefore = secrets.hiddenWhole();

                Interaction hidden = secrets.hidden(planted.get());

                whereTheKeyIs(hidden, "Interaction").forEach(where -> letThrough.add(place
                        + " (" + place.field() + "): the key planted there came out at " + where));
                if (secrets.hiddenWhole() != keptWithoutDetailsBefore) {
                    letThrough.add(place + " (" + place.field() + "): Secrets could not pick the "
                            + "key out, and kept the exchange without its details");
                }
            }
        }
        assertThat(letThrough)
                .describedAs("texts of an exchange that carry a key past Secrets: hide each in "
                        + "Secrets or, if a key handed to a run cannot be in it, add it to "
                        + "LEFT_ALONE with the reason, such as a text only RESTest or the document "
                        + "writes")
                .isEmpty();
    }

    @Test
    @DisplayName("the exchanges the key is planted in reach every text that is not left alone")
    void the_exchanges_reach_every_text() {
        List<String> unreached = textsToHide().stream()
                .filter(place -> EXCHANGES.stream()
                        .noneMatch(exchange -> place.plantedIn(exchange).isPresent()))
                .map(place -> place + " (" + place.field() + ")")
                .toList();

        assertThat(unreached)
                .describedAs("texts no exchange here holds, so no key was planted in them: give "
                        + "one of the exchanges here that part, with every optional part present "
                        + "and an element in every list on the way")
                .isEmpty();
    }

    @Test
    @DisplayName("every text left alone is still a field of its record, and a text an exchange "
            + "holds")
    void every_text_left_alone_is_still_one() {
        Set<RecordField> held = textsOf(Interaction.class).stream()
                .map(Place::field)
                .collect(Collectors.toSet());

        // Asked of the record too, since the walk never reaches the field the names of JSON
        // members are left alone under, and would find them under any name.
        assertThat(LEFT_ALONE.stream()
                .filter(leftAlone -> !leftAlone.field().exists()
                        || !held.contains(leftAlone.field()))
                .map(leftAlone -> leftAlone.field() + ", left alone as " + leftAlone.why())
                .toList())
                .describedAs("texts in LEFT_ALONE that are no longer a field of their record, or "
                        + "that no exchange holds any more: take them off the list, or name them "
                        + "again, so that nothing is left alone under a name that may come to mean "
                        + "something else")
                .isEmpty();
    }

    @Test
    @DisplayName("a part the walk does not know how to look into fails it, rather than being "
            + "passed over")
    void a_part_the_walk_cannot_look_into_fails_it() {
        assertThatThrownBy(() -> textsOf(WithAMap.class))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("java.util.Map<java.lang.String, java.lang.String>")
                .hasMessageContaining("WithAMap.byName");
    }

    /** A part an exchange could come to hold: texts inside something the walk cannot enter. */
    private record WithAMap(Map<String, String> byName) {
    }

    // --- finding every text --------------------------------------------------------------------

    /** Every text an exchange holds, except those left alone. */
    private static List<Place> textsToHide() {
        Set<RecordField> leftAlone = LEFT_ALONE.stream().map(LeftAlone::field)
                .collect(Collectors.toSet());
        return textsOf(Interaction.class).stream()
                .filter(place -> !leftAlone.contains(place.field()))
                .toList();
    }

    /**
     * Every text a value of this type can hold, by every way that leads to it, found by looking
     * into the type part by part: into each field of a record, into what an optional or a list
     * holds, and into each kind a sealed type allows. A JSON value holds two texts: its strings,
     * and the names of the members of its objects. A type that cannot hold text ends the way; any
     * other type fails, naming the way to it.
     */
    private static List<Place> textsOf(Class<?> root) {
        List<Place> found = new ArrayList<>();
        walk(root, root, List.of(), new HashSet<>(), found);
        return found;
    }

    private static void walk(Class<?> root, Type declared, List<Step> steps,
            Set<Class<?>> onTheWay, List<Place> found) {
        if (declared instanceof ParameterizedType generic
                && (generic.getRawType() == Optional.class || generic.getRawType() == List.class)) {
            walk(root, generic.getActualTypeArguments()[0],
                    with(steps, new Step.Inside((Class<?>) generic.getRawType())), onTheWay, found);
            return;
        }
        if (!(declared instanceof Class<?> type)) {
            throw cannotLookInto(declared, new Place(root, steps, Object.class));
        }
        if (type == JsonValue.class) {
            found.add(new Place(root, steps, type));
            found.add(new Place(root, with(steps, new Step.MemberNames()), type));
            return;
        }
        if (TEXTS.contains(type)) {
            found.add(new Place(root, steps, type));
            return;
        }
        if (type.isPrimitive() || type.isEnum() || NO_TEXT.contains(type)) {
            return;
        }
        if (!onTheWay.add(type)) {
            throw new AssertionError(new Place(root, steps, type) + " holds a "
                    + nameOf(type) + " inside a " + nameOf(type) + ", and the walk would never "
                    + "end: teach it where to stop");
        }
        if (type.isRecord()) {
            for (RecordComponent field : type.getRecordComponents()) {
                walk(root, field.getGenericType(),
                        with(steps, new Step.Part(new RecordField(type, field.getName()))),
                        onTheWay, found);
            }
        } else if (type.isSealed()) {
            for (Class<?> kind : type.getPermittedSubclasses()) {
                walk(root, kind, with(steps, new Step.OfKind(kind)), onTheWay, found);
            }
        } else {
            throw cannotLookInto(type, new Place(root, steps, type));
        }
        onTheWay.remove(type);
    }

    private static AssertionError cannotLookInto(Type type, Place place) {
        return new AssertionError("the walk does not know how to look into "
                + type.getTypeName() + ", at " + place + ": teach it how to reach every text "
                + "inside, or that there is none");
    }

    private static List<Step> with(List<Step> steps, Step next) {
        return Stream.concat(steps.stream(), Stream.of(next)).toList();
    }

    /** One step from a value into a part of it, on the way from an exchange to one of its texts. */
    private sealed interface Step {

        /** Into one field of a record. */
        record Part(RecordField field) implements Step {
        }

        /** Into what an optional holds, or into an element of a list. */
        record Inside(Class<?> container) implements Step {
        }

        /** Only into a value of this one of the kinds a sealed type allows. */
        record OfKind(Class<?> kind) implements Step {
        }

        /** Into the names of the members of a JSON object. */
        record MemberNames() implements Step {
        }
    }

    /** One field of one record type: where a text sits, however many ways lead to it. */
    private record RecordField(Class<?> owner, String name) {

        /** Whether the record still has a field of this name. */
        boolean exists() {
            return owner.isRecord() && Arrays.stream(owner.getRecordComponents())
                    .anyMatch(field -> field.getName().equals(name));
        }

        @Override
        public String toString() {
            return nameOf(owner) + "." + name;
        }
    }

    /** A text left as it is, and why a key handed to a run cannot be in it. */
    private record LeftAlone(Class<?> owner, String name, String why) {

        RecordField field() {
            return new RecordField(owner, name);
        }
    }

    /**
     * One way from a value of the root type down to one text, and the type that holds the text,
     * written the way the code reads, such as
     * {@code Interaction.outcome(MalformedResponse).headers[].value}.
     */
    private record Place(Class<?> root, List<Step> steps, Class<?> textType) {

        /** The nearest record field on the way to the text, or the names of JSON members. */
        RecordField field() {
            if (steps.getLast() instanceof Step.MemberNames) {
                return MEMBER_NAMES;
            }
            for (Step step : steps.reversed()) {
                if (step instanceof Step.Part(RecordField field)) {
                    return field;
                }
            }
            throw new AssertionError(this + " is the exchange itself, not a part of it");
        }

        /**
         * The exchange with a text holding the key in this place, or nothing when the exchange does
         * not reach it. A JSON value gets the key as a string; the names of its members get it as
         * the name of a member. The same text suits every place today, since every constructor on
         * the way accepts any text that is not blank; a place whose constructor comes to want a
         * particular shape gets a text of that shape here.
         */
        Optional<Interaction> plantedIn(Interaction exchange) {
            Object planted;
            if (steps.getLast() instanceof Step.MemberNames) {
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
            return SecretsHideEveryTextTest.plantedIn(exchange, steps, planted)
                    .map(Interaction.class::cast);
        }

        @Override
        public String toString() {
            StringBuilder written = new StringBuilder(nameOf(root));
            for (Step step : steps) {
                switch (step) {
                    case Step.Part(RecordField field) -> written.append('.').append(field.name());
                    case Step.Inside(Class<?> container) ->
                            written.append(container == List.class ? "[]" : "");
                    case Step.OfKind(Class<?> kind) ->
                            written.append('(').append(kind.getSimpleName()).append(')');
                    case Step.MemberNames ignored -> written.append("{member names}");
                }
            }
            return written.toString();
        }
    }

    // --- planting the key and looking for it ----------------------------------------------------

    /**
     * The value with the planted text at the end of these steps, every record on the way built
     * again around it, or nothing when the value does not reach that far: an optional that is
     * empty, a list with no element that does, a value of another kind than the step allows.
     */
    private static Optional<Object> plantedIn(Object value, List<Step> steps, Object planted) {
        if (steps.isEmpty()) {
            return Optional.of(planted);
        }
        List<Step> rest = steps.subList(1, steps.size());
        return switch (steps.getFirst()) {
            case Step.Part(RecordField field) -> {
                Object[] parts = partsOf(value);
                int at = Arrays.stream(value.getClass().getRecordComponents())
                        .map(RecordComponent::getName).toList().indexOf(field.name());
                yield plantedIn(parts[at], rest, planted).map(part -> {
                    parts[at] = part;
                    return rebuilt(value.getClass(), parts);
                });
            }
            case Step.Inside inside when value instanceof Optional<?> optional ->
                    optional.flatMap(held -> plantedIn(held, rest, planted))
                            .<Object>map(Optional::of);
            case Step.Inside inside -> {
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
            case Step.OfKind(Class<?> kind) -> kind.isInstance(value)
                    ? plantedIn(value, rest, planted) : Optional.empty();
            // The JSON value is replaced whole by an object whose one member is named with the key.
            case Step.MemberNames ignored -> Optional.of(planted);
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

    /**
     * Every place in this value that still holds the key, or the part of it that cannot be mistaken
     * for anything else, however the key was written there.
     */
    private static List<String> whereTheKeyIs(Object value, String where) {
        return switch (value) {
            case String text -> text.contains(CORE) ? List.of(where) : List.of();
            case byte[] bytes -> new String(bytes, StandardCharsets.ISO_8859_1).contains(CORE)
                    ? List.of(where) : List.of();
            case JsonValue json -> JsonText.write(json).contains(CORE) ? List.of(where) : List.of();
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

    /** The name of a type as the code writes it, the types it is declared in included. */
    private static String nameOf(Class<?> type) {
        return type.getCanonicalName().substring(type.getPackageName().length() + 1);
    }

    // --- the exchanges ---------------------------------------------------------------------------

    private static List<Interaction> exchanges() {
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
        // A reply that broke off; a body taken from an earlier reply; a later step of a series.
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
