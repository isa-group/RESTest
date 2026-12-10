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
package io.restest.core.json;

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
import io.restest.core.model.HttpMethod;
import io.restest.core.model.OperationId;
import io.restest.core.model.ParameterLocation;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Checks that the words a stored run holds for the fixed choices an exchange records never change:
 * where a value went, which method a request used, which statement of the document a value was
 * read from, what a test case expected, and what was being waited for when time ran out.
 *
 * <p>A run kept on disk is read again later, by a later version of RESTest too. If the word written
 * for one of these choices changed, every run kept before would stop reading, or read back as
 * something else. Each table here gives every choice, by the name it has in the code, the word
 * stored runs hold for it; each row is written into an exchange by {@link InteractionDocument},
 * which must give exactly that word, and read back, which must give the same choice. A choice
 * renamed in the code, or added without a word here, fails, naming the choice and the word.
 */
class StoredWordsTest {

    private static final Pinned<ParameterLocation> LOCATIONS = pinned(ParameterLocation.class,
            "PATH", "PATH",
            "QUERY", "QUERY",
            "HEADER", "HEADER",
            "COOKIE", "COOKIE",
            "BODY", "BODY");

    private static final Pinned<HttpMethod> METHODS = pinned(HttpMethod.class,
            "GET", "GET",
            "PUT", "PUT",
            "POST", "POST",
            "DELETE", "DELETE",
            "OPTIONS", "OPTIONS",
            "HEAD", "HEAD",
            "PATCH", "PATCH",
            "TRACE", "TRACE",
            "QUERY", "QUERY");

    private static final Pinned<ValueOrigin.Declared.Statement> STATEMENTS = pinned(
            ValueOrigin.Declared.Statement.class,
            "DEFAULT", "default",
            "ENUMERATION", "enumeration",
            "EXAMPLE", "example");

    private static final Pinned<Intent> INTENTS = pinned(Intent.class,
            "ACCEPTABLE", "acceptable",
            "REFUSAL_EXPECTED", "refusalExpected",
            "UNKNOWN", "unknown",
            "PUSHING", "pushing");

    private static final Pinned<InteractionOutcome.TransportFailure.Wait> WAITS = pinned(
            InteractionOutcome.TransportFailure.Wait.class,
            "CONNECTION", "connection",
            "REPLY", "reply");

    private static final OperationId OPERATION = OperationId.of("GET /pets");

    @ParameterizedTest(name = "{0}")
    @MethodSource("tables")
    @DisplayName("every choice of each kind has the word stored runs hold for it, and no word is "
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
        ParameterLocation location = LOCATIONS.constant(name);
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
        HttpMethod method = METHODS.constant(name);
        JsonValue document = InteractionDocument.of(Interaction.answered(TestCase.of(OPERATION,
                List.of()), HttpRequestRecord.of(method, "https://api.example/pets"),
                HttpResponseRecord.of(200), Instant.EPOCH, Duration.ofMillis(5)));

        assertThat(at(document, "request", "method")).isEqualTo(JsonValue.of(word));
        assertThat(InteractionDocument.toInteraction(document).request().method())
                .isEqualTo(method);
    }

    @ParameterizedTest(name = "{0} as \"{1}\"")
    @MethodSource("statements")
    @DisplayName("which statement of the document a value was read from is stored as its word")
    void a_statement_is_stored_as_its_word(String name, String word) {
        ValueOrigin.Declared.Statement statement = STATEMENTS.constant(name);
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
        Intent intent = INTENTS.constant(name);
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
    @MethodSource("waits")
    @DisplayName("what was being waited for when time ran out is stored as its word")
    void a_wait_is_stored_as_its_word(String name, String word) {
        InteractionOutcome.TransportFailure.Wait wait = WAITS.constant(name);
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
        return Stream.of(LOCATIONS, METHODS, STATEMENTS, INTENTS, WAITS);
    }

    static Stream<Arguments> locations() {
        return LOCATIONS.rows();
    }

    static Stream<Arguments> methods() {
        return METHODS.rows();
    }

    static Stream<Arguments> statements() {
        return STATEMENTS.rows();
    }

    static Stream<Arguments> intents() {
        return INTENTS.rows();
    }

    static Stream<Arguments> waits() {
        return WAITS.rows();
    }

    /**
     * Every choice of one kind, by the name it has in the code, with the word a stored run holds
     * for it. Keyed by the name rather than by the choice itself, so that a choice renamed in the
     * code fails here, saying which word it must still be written as, rather than being renamed in
     * this table along with everything else.
     */
    record Pinned<E extends Enum<E>>(Class<E> type, Map<String, String> words) {

        /** The choice of this name, or a failure naming it and the word stored runs hold for it. */
        E constant(String name) {
            return Arrays.stream(type.getEnumConstants())
                    .filter(constant -> constant.name().equals(name))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError(kind() + "." + name + " is no longer a "
                            + "choice in the code, and stored runs hold it as '" + words.get(name)
                            + "': whatever stands for it now must still be written and read as '"
                            + words.get(name) + "'"));
        }

        /** The choices in the code with no word here. */
        List<String> withoutAWord() {
            return Arrays.stream(type.getEnumConstants())
                    .map(Enum::name)
                    .filter(name -> !words.containsKey(name))
                    .map(name -> kind() + "." + name)
                    .toList();
        }

        /** The words here whose choice is no longer in the code, each with its choice. */
        List<String> gone() {
            List<String> inTheCode = Arrays.stream(type.getEnumConstants()).map(Enum::name)
                    .toList();
            return words.entrySet().stream()
                    .filter(row -> !inTheCode.contains(row.getKey()))
                    .map(row -> kind() + "." + row.getKey() + ", stored as '" + row.getValue()
                            + "'")
                    .toList();
        }

        Stream<Arguments> rows() {
            return words.entrySet().stream()
                    .map(row -> Arguments.of(row.getKey(), row.getValue()));
        }

        /** The name of the kind as the code writes it, enclosing types included. */
        String kind() {
            return type.getCanonicalName().substring(type.getPackageName().length() + 1);
        }

        @Override
        public String toString() {
            return kind();
        }
    }

    /** A table from pairs: the name of a choice in the code, then the word stored for it. */
    private static <E extends Enum<E>> Pinned<E> pinned(Class<E> type, String... pairs) {
        Map<String, String> words = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            words.put(pairs[i], pairs[i + 1]);
        }
        return new Pinned<>(type, words);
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
