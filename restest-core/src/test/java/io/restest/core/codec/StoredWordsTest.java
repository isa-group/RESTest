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

import static org.assertj.core.api.Assertions.assertThat;

import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.HttpResponseRecord;
import io.restest.core.execution.Intent;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.InteractionId;
import io.restest.core.execution.InteractionOutcome;
import io.restest.core.execution.Mutation;
import io.restest.core.execution.ParameterValue;
import io.restest.core.execution.TestCase;
import io.restest.core.execution.ValueOrigin;
import io.restest.core.json.JsonValue;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.OperationId;
import io.restest.core.model.ParameterLocation;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Checks that the words a stored run holds for the fixed choices an exchange records never change:
 * where a value went, which method a request used, where a value came from and which statement of
 * the document it was read from, what a test case expected, how an attempt ended, and what was
 * being waited for when time ran out.
 *
 * <p>A run kept on disk is read again later, by a later version of RESTest too. If the word written
 * for one of these choices changed, every run kept before would stop reading, or read back as
 * something else. Each table here gives every choice, by the name it has in the code, the word
 * stored runs hold for it; each row is written into an exchange by {@link InteractionDocument},
 * which must give exactly that word, and read back, which must give the same choice. A choice
 * renamed in the code, or added without a word here, fails, naming the choice and the word.
 */
class StoredWordsTest {

    // Each line of a table: the name of a choice in the code, then the word stored runs hold.

    private static final Pinned<ParameterLocation> LOCATIONS = constants(ParameterLocation.class,
            "PATH", "PATH",
            "QUERY", "QUERY",
            "HEADER", "HEADER",
            "COOKIE", "COOKIE",
            "BODY", "BODY");

    private static final Pinned<HttpMethod> METHODS = constants(HttpMethod.class,
            "GET", "GET",
            "PUT", "PUT",
            "POST", "POST",
            "DELETE", "DELETE",
            "OPTIONS", "OPTIONS",
            "HEAD", "HEAD",
            "PATCH", "PATCH",
            "TRACE", "TRACE",
            "QUERY", "QUERY");

    private static final Pinned<Class<?>> ORIGINS = variants(ValueOrigin.class,
            "Declared", "declared",
            "Generated", "generated",
            "Derived", "derived");

    private static final Pinned<ValueOrigin.Declared.Statement> STATEMENTS = constants(
            ValueOrigin.Declared.Statement.class,
            "DEFAULT", "default",
            "ENUMERATION", "enumeration",
            "EXAMPLE", "example");

    private static final Pinned<Intent> INTENTS = constants(Intent.class,
            "ACCEPTABLE", "acceptable",
            "REFUSAL_EXPECTED", "refusalExpected",
            "UNKNOWN", "unknown",
            "PUSHING", "pushing");

    private static final Pinned<Class<?>> OUTCOMES = variants(InteractionOutcome.class,
            "Answered", "answered",
            "MalformedResponse", "malformed",
            "TransportFailure", "failed");

    private static final Pinned<InteractionOutcome.TransportFailure.Wait> WAITS = constants(
            InteractionOutcome.TransportFailure.Wait.class,
            "CONNECTION", "connection",
            "REPLY", "reply");

    /** A value of each variant of where a value came from, to write into a stored run. */
    private static final Map<Class<?>, ValueOrigin> ORIGIN_OF_EACH_VARIANT = Map.of(
            ValueOrigin.Declared.class, ValueOrigin.DECLARED,
            ValueOrigin.Generated.class, new ValueOrigin.Generated("random"),
            ValueOrigin.Derived.class, new ValueOrigin.Derived(InteractionId.of("earlier"),
                    "the id of the pet just created"));

    /** An attempt that ended in each way, to write into a stored run. */
    private static final Map<Class<?>, InteractionOutcome> OUTCOME_OF_EACH_VARIANT = Map.of(
            InteractionOutcome.Answered.class,
            new InteractionOutcome.Answered(HttpResponseRecord.of(200)),
            InteractionOutcome.MalformedResponse.class,
            new InteractionOutcome.MalformedResponse("the reply stopped after 9 bytes",
                    Optional.empty(), List.of(), Optional.empty()),
            InteractionOutcome.TransportFailure.class,
            new InteractionOutcome.TransportFailure("the connection was refused",
                    Optional.empty()));

    private static final OperationId OPERATION = OperationId.of("GET /pets");

    @ParameterizedTest(name = "{0}")
    @MethodSource("tables")
    @DisplayName("every choice of each type has the word stored runs hold for it, and no word is "
            + "left over from a choice that is gone")
    void every_choice_has_its_word(Pinned<?> table) {
        // Both said at once: a rename is one choice gone and another without a word.
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(table.withoutAWord())
                    .describedAs("a choice added with no word pinned here: add the word stored "
                            + "runs will hold for it, and have InteractionDocument write and read "
                            + "exactly that word")
                    .isEmpty();
            softly.assertThat(table.gone())
                    .describedAs("a choice renamed or removed in the code, while runs already "
                            + "stored hold its word: whatever stands for it now must still be "
                            + "written and read as that word")
                    .isEmpty();
        });
    }

    @ParameterizedTest(name = "{0} as \"{1}\"")
    @MethodSource("locations")
    @DisplayName("where a value went is stored as its word, for a parameter and for a change")
    void a_location_is_stored_as_its_word(String name, String word) {
        ParameterLocation location = LOCATIONS.choice(name);
        // A parameter value never stands for the body, whose value is kept apart, and its
        // constructor refuses to: only a change made to the body writes that word.
        if (location != ParameterLocation.BODY) {
            JsonValue document = InteractionDocument.of(answered(TestCase.of(OPERATION,
                    List.of(ParameterValue.of("petId", location, JsonValue.of(7),
                            ValueOrigin.DECLARED)))));

            assertThat(at(document, "testCase", "parameters", 0, "in"))
                    .isEqualTo(JsonValue.of(word));
            assertThat(InteractionDocument.toInteraction(document).testCase().parameterValues()
                    .getFirst().location()).isEqualTo(location);
        }
        Mutation change = new Mutation(InteractionId.of("earlier"), "dropRequired", location,
                "petId", "left out the required value 'petId'");
        JsonValue changed = InteractionDocument.of(answered(TestCase.changed(OPERATION, List.of(),
                Optional.empty(), Intent.REFUSAL_EXPECTED, change)));

        assertThat(at(changed, "testCase", "mutation", "in")).isEqualTo(JsonValue.of(word));
        assertThat(InteractionDocument.toInteraction(changed).testCase().mutation().orElseThrow()
                .location()).isEqualTo(location);
    }

    @ParameterizedTest(name = "{0} as \"{1}\"")
    @MethodSource("methods")
    @DisplayName("the method a request used is stored as its word")
    void a_method_is_stored_as_its_word(String name, String word) {
        HttpMethod method = METHODS.choice(name);
        JsonValue document = InteractionDocument.of(Interaction.answered(TestCase.of(OPERATION,
                List.of()), HttpRequestRecord.of(method, "https://api.example/pets"),
                HttpResponseRecord.of(200), Instant.EPOCH, Duration.ofMillis(5)));

        assertThat(at(document, "request", "method")).isEqualTo(JsonValue.of(word));
        assertThat(InteractionDocument.toInteraction(document).request().method())
                .isEqualTo(method);
    }

    @ParameterizedTest(name = "{0} as \"{1}\"")
    @MethodSource("origins")
    @DisplayName("the kind of place a value came from is stored as its word")
    void an_origin_is_stored_as_its_word(String name, String word) {
        Class<?> variant = ORIGINS.choice(name);
        JsonValue document = InteractionDocument.of(answered(TestCase.of(OPERATION,
                List.of(ParameterValue.of("petId", ParameterLocation.PATH, JsonValue.of(7),
                        example(ORIGIN_OF_EACH_VARIANT, variant))))));

        assertThat(at(document, "testCase", "parameters", 0, "origin", "kind"))
                .isEqualTo(JsonValue.of(word));
        assertThat(InteractionDocument.toInteraction(document).testCase().parameterValues()
                .getFirst().origin()).isExactlyInstanceOf(variant);
    }

    @ParameterizedTest(name = "{0} as \"{1}\"")
    @MethodSource("statements")
    @DisplayName("which statement of the document a value was read from is stored as its word")
    void a_statement_is_stored_as_its_word(String name, String word) {
        ValueOrigin.Declared.Statement statement = STATEMENTS.choice(name);
        JsonValue document = InteractionDocument.of(answered(TestCase.of(OPERATION,
                List.of(ParameterValue.of("status", ParameterLocation.QUERY, JsonValue.of("sold"),
                        ValueOrigin.declared(statement))))));

        assertThat(at(document, "testCase", "parameters", 0, "origin", "stated"))
                .isEqualTo(JsonValue.of(word));
        assertThat(InteractionDocument.toInteraction(document).testCase().parameterValues()
                .getFirst().origin()).isEqualTo(ValueOrigin.declared(statement));
    }

    @ParameterizedTest(name = "{0} as \"{1}\"")
    @MethodSource("intents")
    @DisplayName("what a test case expected is stored as its word")
    void an_intent_is_stored_as_its_word(String name, String word) {
        Intent intent = INTENTS.choice(name);
        // A test case that expects to be refused says what it broke to earn the refusal.
        TestCase testCase = intent == Intent.REFUSAL_EXPECTED
                ? TestCase.changed(OPERATION, List.of(), Optional.empty(), intent,
                        new Mutation(InteractionId.of("earlier"), "dropRequired",
                                ParameterLocation.QUERY, "limit", "left out 'limit'"))
                : TestCase.of(OPERATION, List.of(), Optional.empty(), intent);
        JsonValue document = InteractionDocument.of(answered(testCase));

        assertThat(at(document, "testCase", "intent")).isEqualTo(JsonValue.of(word));
        assertThat(InteractionDocument.toInteraction(document).testCase().intent())
                .isEqualTo(intent);
    }

    @ParameterizedTest(name = "{0} as \"{1}\"")
    @MethodSource("outcomes")
    @DisplayName("how an attempt ended is stored as its word")
    void an_outcome_is_stored_as_its_word(String name, String word) {
        Class<?> variant = OUTCOMES.choice(name);
        JsonValue document = InteractionDocument.of(new Interaction(InteractionId.generate(),
                TestCase.of(OPERATION, List.of()),
                HttpRequestRecord.of(HttpMethod.GET, "https://api.example/pets"),
                example(OUTCOME_OF_EACH_VARIANT, variant), Instant.EPOCH, Duration.ofMillis(5)));

        assertThat(at(document, "outcome", "kind")).isEqualTo(JsonValue.of(word));
        assertThat(InteractionDocument.toInteraction(document).outcome())
                .isExactlyInstanceOf(variant);
    }

    @ParameterizedTest(name = "{0} as \"{1}\"")
    @MethodSource("waits")
    @DisplayName("what was being waited for when time ran out is stored as its word")
    void a_wait_is_stored_as_its_word(String name, String word) {
        InteractionOutcome.TransportFailure.Wait wait = WAITS.choice(name);
        JsonValue document = InteractionDocument.of(Interaction.transportFailure(
                TestCase.of(OPERATION, List.of()),
                HttpRequestRecord.of(HttpMethod.GET, "https://api.example/pets"),
                "SocketTimeoutException: timeout", Optional.of(wait), Instant.EPOCH,
                Duration.ofSeconds(30)));

        assertThat(at(document, "outcome", "timedOutWaitingFor")).isEqualTo(JsonValue.of(word));
        assertThat(((InteractionOutcome.TransportFailure) InteractionDocument
                .toInteraction(document).outcome()).timedOutWaitingFor()).contains(wait);
    }

    static Stream<Pinned<?>> tables() {
        return Stream.of(LOCATIONS, METHODS, ORIGINS, STATEMENTS, INTENTS, OUTCOMES, WAITS);
    }

    static Stream<Arguments> locations() {
        return LOCATIONS.rows();
    }

    static Stream<Arguments> methods() {
        return METHODS.rows();
    }

    static Stream<Arguments> origins() {
        return ORIGINS.rows();
    }

    static Stream<Arguments> statements() {
        return STATEMENTS.rows();
    }

    static Stream<Arguments> intents() {
        return INTENTS.rows();
    }

    static Stream<Arguments> outcomes() {
        return OUTCOMES.rows();
    }

    static Stream<Arguments> waits() {
        return WAITS.rows();
    }

    /**
     * Every choice of one type, by the name it has in the code, with the word a stored run holds
     * for it. Keyed by the name rather than by the choice itself, so that a choice renamed in the
     * code fails here, saying which word it must still be written as, rather than being renamed in
     * this table along with everything else.
     *
     * @param type the type the choices belong to: an enum, or a sealed type whose variants are
     *     the choices
     * @param choices every choice the code has today
     * @param nameInTheCode the name a choice has in the code
     * @param words the word stored runs hold, by the name of the choice
     */
    record Pinned<T>(Class<?> type, List<T> choices, Function<T, String> nameInTheCode,
            Map<String, String> words) {

        /** The choice of this name, or a failure naming it and the word stored runs hold for it. */
        T choice(String name) {
            return choices.stream()
                    .filter(choice -> nameInTheCode.apply(choice).equals(name))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError(typeName() + "." + name + " is no "
                            + "longer a choice in the code, and stored runs hold it as '"
                            + words.get(name)
                            + "': whatever stands for it now must still be written and read as '"
                            + words.get(name) + "'"));
        }

        /** The choices in the code with no word here. */
        List<String> withoutAWord() {
            return choices.stream()
                    .map(nameInTheCode)
                    .filter(name -> !words.containsKey(name))
                    .map(name -> typeName() + "." + name)
                    .toList();
        }

        /** The words here whose choice is no longer in the code, each with its choice. */
        List<String> gone() {
            List<String> inTheCode = choices.stream().map(nameInTheCode).toList();
            return words.entrySet().stream()
                    .filter(row -> !inTheCode.contains(row.getKey()))
                    .map(row -> typeName() + "." + row.getKey() + ", stored as '" + row.getValue()
                            + "'")
                    .toList();
        }

        Stream<Arguments> rows() {
            return words.entrySet().stream()
                    .map(row -> Arguments.of(row.getKey(), row.getValue()));
        }

        String typeName() {
            return nameOf(type);
        }

        @Override
        public String toString() {
            return typeName();
        }
    }

    /** A table of the constants of an enum, from pairs: a name in the code, then its word. */
    private static <E extends Enum<E>> Pinned<E> constants(Class<E> type, String... nameThenWord) {
        return new Pinned<>(type, List.of(type.getEnumConstants()), Enum::name,
                words(type, nameThenWord));
    }

    /**
     * A table of the variants of a sealed type, from pairs: the name of a variant in the code, then
     * its word.
     */
    private static Pinned<Class<?>> variants(Class<?> type, String... nameThenWord) {
        return new Pinned<>(type, List.of(type.getPermittedSubclasses()), Class::getSimpleName,
                words(type, nameThenWord));
    }

    /** The pairs as a table, refusing a name without a word, or a name given twice. */
    private static Map<String, String> words(Class<?> type, String... nameThenWord) {
        if (nameThenWord.length % 2 != 0) {
            throw new IllegalArgumentException("the table of " + nameOf(type)
                    + " ends with a name and no word");
        }
        Map<String, String> words = new LinkedHashMap<>();
        for (int i = 0; i < nameThenWord.length; i += 2) {
            if (words.put(nameThenWord[i], nameThenWord[i + 1]) != null) {
                throw new IllegalArgumentException("the table of " + nameOf(type) + " gives "
                        + nameThenWord[i] + " twice");
            }
        }
        return words;
    }

    /** The example of this variant, or a failure asking for one. */
    private static <T> T example(Map<Class<?>, T> ofEachVariant, Class<?> variant) {
        T example = ofEachVariant.get(variant);
        if (example == null) {
            throw new AssertionError("no example of " + nameOf(variant) + " here: add one, so that "
                    + "the word it is stored as is checked");
        }
        return example;
    }

    /** The name of a type as the code writes it, enclosing types included. */
    private static String nameOf(Class<?> type) {
        return type.getCanonicalName().substring(type.getPackageName().length() + 1);
    }

    private static Interaction answered(TestCase testCase) {
        return Interaction.answered(testCase,
                HttpRequestRecord.of(HttpMethod.GET, "https://api.example/pets"),
                HttpResponseRecord.of(200), Instant.EPOCH, Duration.ofMillis(5));
    }

    /** The part of a stored document reached by these member names and list positions. */
    private static JsonValue at(JsonValue document, Object... steps) {
        JsonValue here = document;
        for (Object step : steps) {
            here = step instanceof Integer index
                    ? ((JsonValue.JsonArray) here).elements().get(index)
                    : ((JsonValue.JsonObject) here).member((String) step).orElseThrow(
                            () -> new AssertionError("the stored document has no '" + step + "'"));
        }
        return here;
    }
}
