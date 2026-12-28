package io.restest.store;

import static io.restest.store.SqliteInteractionStore.MAX_BATCH_AGE;
import static io.restest.store.SqliteInteractionStore.MAX_BATCH_SIZE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import io.restest.core.codec.InteractionDocument;
import io.restest.core.execution.HttpRequestRecord;
import io.restest.core.execution.HttpResponseRecord;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.InteractionId;
import io.restest.core.execution.InteractionOutcome;
import io.restest.core.execution.Payload;
import io.restest.core.execution.StatusLine;
import io.restest.core.execution.ValueOrigin;
import io.restest.core.json.JsonText;
import io.restest.core.model.HttpMethod;
import io.restest.core.model.OperationId;
import io.restest.core.store.InteractionQuery;
import io.restest.core.store.InteractionStoreException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.sqlite.SQLiteDataSource;

class SqliteInteractionStoreTest {

    @TempDir
    Path directory;

    private SqliteInteractionStore store;

    @BeforeEach
    void openAStore() {
        store = SqliteInteractionStore.inMemory();
    }

    @AfterEach
    void closeTheStore() {
        store.close();
    }

    @ParameterizedTest
    @MethodSource("interactionsWithDifferentBodies")
    void a_recorded_interaction_comes_back_equal(Interaction stored) {
        store.record(stored);

        assertThat(store.find(InteractionQuery.all())).containsExactly(stored);
    }

    static Stream<Arguments> interactionsWithDifferentBodies() {
        Interaction withDeclaredLength = Interaction.answered(
                Interactions.testCase("GET /widgets"),
                HttpRequestRecord.of(HttpMethod.GET, "http://localhost:8080/widgets"),
                new HttpResponseRecord(StatusLine.of(200), List.of(),
                        Optional.of(new Payload("12345".getBytes(StandardCharsets.UTF_8),
                                "text/plain", Optional.of(5L)))),
                Interactions.NOON, Duration.ofMillis(3));
        return Stream.of(
                argumentSet("an elaborate interaction", Interactions.elaborate()),
                argumentSet("a binary body", Interactions.withBinaryReply()),
                argumentSet("a body that declares its length, not truncated", withDeclaredLength));
    }

    @Test
    void a_sequence_step_survives_the_round_trip() {
        Interaction stored = Interactions.aSequenceStep();

        store.record(stored);

        assertThat(store.find(InteractionQuery.all())).containsExactly(stored);
        assertThat(store.find(InteractionQuery.all()).get(0).testCase().sequence())
                .isEqualTo(stored.testCase().sequence());
    }

    @Test
    void repeated_headers_come_back_in_their_order() {
        store.record(Interactions.elaborate());

        Interaction read = store.find(InteractionQuery.all()).get(0);

        assertThat(read.response().orElseThrow().headerValues("Set-Cookie"))
                .containsExactly("a=1", "b=2");
        assertThat(read.request().headerValues("Accept"))
                .containsExactly("application/json", "text/plain");
    }

    @Test
    void a_truncated_body_keeps_its_delivered_length() {
        store.record(Interactions.elaborate());

        Payload body = store.find(InteractionQuery.all()).get(0)
                .response().orElseThrow().body().orElseThrow();

        assertThat(body.truncated()).isTrue();
        assertThat(body.deliveredLength()).isEqualTo(4096);
        assertThat(new String(body.content(), StandardCharsets.UTF_8)).isEqualTo("{\"id\":\"w-1\"");
    }

    @Test
    void the_origin_of_every_value_survives() {
        store.record(Interactions.elaborate());

        Interaction read = store.find(InteractionQuery.all()).get(0);

        assertThat(read.testCase().parameterValues()).hasSize(3);
        assertThat(read.testCase().parameterValues().get(2).origin())
                .isInstanceOf(ValueOrigin.Derived.class);
        assertThat(read.testCase().body()).isPresent();
        assertThat(read.testCase()).isEqualTo(Interactions.elaborate().testCase());
    }

    @Test
    void a_transport_failure_survives_the_round_trip() {
        Interaction failed = Interactions.failed("GET /widgets");

        store.record(failed);

        Interaction read = store.find(InteractionQuery.all()).get(0);
        assertThat(read).isEqualTo(failed);
        assertThat(read.outcome()).isInstanceOf(InteractionOutcome.TransportFailure.class);
    }

    @Test
    void a_malformed_response_survives_the_round_trip() {
        Interaction malformed = Interactions.malformed("GET /widgets", 200);

        store.record(malformed);

        Interaction read = store.find(InteractionQuery.all()).get(0);
        assertThat(read).isEqualTo(malformed);
        InteractionOutcome.MalformedResponse outcome =
                (InteractionOutcome.MalformedResponse) read.outcome();
        assertThat(outcome.statusLine().orElseThrow().statusCode()).isEqualTo(200);
        assertThat(outcome.partial().orElseThrow().deliveredLength()).isEqualTo(100);
    }

    @Test
    void interactions_come_back_in_the_order_they_were_sent() {
        Interaction later = Interactions.answered("GET /b", 200,
                Interactions.NOON.plus(Duration.ofSeconds(10)));
        Interaction earlier = Interactions.answered("GET /a", 200, Interactions.NOON);

        store.record(later);
        store.record(earlier);

        assertThat(store.find(InteractionQuery.all()))
                .containsExactly(earlier, later);
    }

    @Test
    void the_order_holds_for_requests_a_fraction_of_a_second_apart() {
        // A real clock produces instants that print with however many decimals they need, and
        // comparing those as written text puts them in an order that has nothing to do with time.
        Interaction first = Interactions.answered("GET /first", 200, Interactions.NOON);
        Interaction second = Interactions.answered("GET /second", 200,
                Interactions.NOON.plusMillis(500));
        Interaction third = Interactions.answered("GET /third", 200,
                Interactions.NOON.plusNanos(700_123_456));

        store.record(third);
        store.record(first);
        store.record(second);

        assertThat(store.find(InteractionQuery.all()))
                .extracting(interaction -> interaction.testCase().operation().value())
                .containsExactly("GET /first", "GET /second", "GET /third");
    }

    @Test
    void a_file_written_by_a_newer_version_is_refused() throws Exception {
        Path file = directory.resolve("from-the-future.sqlite");
        try (SqliteInteractionStore writing = SqliteInteractionStore.at(file)) {
            writing.record(Interactions.answered("GET /widgets", 200));
        }
        execute(file, "PRAGMA user_version = 99");

        assertThatExceptionOfType(InteractionStoreException.class)
                .isThrownBy(() -> SqliteInteractionStore.at(file))
                .withMessageContaining("newer version");
    }

    @Test
    void reading_a_damaged_interaction_throws_the_store_exception() throws Exception {
        Path file = directory.resolve("damaged.sqlite");
        Interaction stored = Interactions.answered("GET /widgets", 200);
        try (SqliteInteractionStore writing = SqliteInteractionStore.at(file)) {
            writing.record(stored);
        }
        execute(file, "UPDATE interaction SET document = "
                + "json_set(document, '$.sentAt', 'not a time')");

        try (SqliteInteractionStore reading = SqliteInteractionStore.at(file)) {
            assertThatExceptionOfType(InteractionStoreException.class)
                    .describedAs("the interface promises this is the only exception it throws")
                    .isThrownBy(() -> reading.find(InteractionQuery.all()))
                    .withMessageContaining("could not be read back");
        }
    }

    @Test
    void a_large_body_can_be_read_back() {
        String large = "x".repeat(2_000_000);
        Interaction stored = Interaction.answered(
                Interactions.testCase("GET /large"),
                HttpRequestRecord.of(HttpMethod.GET, "http://localhost:8080/large"),
                new HttpResponseRecord(StatusLine.of(200), List.of(),
                        Optional.of(Payload.text(large, "text/plain"))),
                Interactions.NOON, Duration.ofSeconds(1));

        store.record(stored);

        assertThat(store.find(InteractionQuery.all()).get(0)
                .response().orElseThrow().body().orElseThrow().size()).isEqualTo(2_000_000);
    }

    @Test
    void an_interaction_is_written_with_its_fields_in_a_fixed_order() {
        Interaction stored = Interactions.elaborate();

        String once = JsonText.write(InteractionDocument.of(stored));
        String again = JsonText.write(InteractionDocument.of(stored));

        assertThat(once)
                .describedAs("field order comes from the code, not from how a particular run of "
                        + "the program happened to lay out a map")
                .isEqualTo(again)
                .contains("{\"name\":\"Accept\",\"value\":\"application/json\"}")
                .contains("\"mediaType\":\"application/json\",\"value\":");
    }

    @Test
    void a_status_code_is_written_without_an_exponent() {
        Interaction stored = Interactions.answered("GET /widgets", 500);

        String document = JsonText.write(InteractionDocument.of(stored));

        assertThat(document)
                .describedAs("a stored run is meant to be readable by anything that reads JSON, "
                        + "and 5E+2 is not what anybody expects a status code to look like")
                .contains("\"status\":500")
                .doesNotContain("E+");
    }

    @Test
    void each_query_counts_the_interactions_it_selects() {
        store.record(Interactions.answered("GET /widgets", 200));
        store.record(Interactions.answered("GET /widgets", 500));
        store.record(Interactions.answered("POST /widgets", 201));
        store.record(Interactions.answered("POST /widgets", 503));
        store.record(Interactions.failed("GET /gone"));
        store.record(Interactions.malformed("GET /half", 200));

        assertThat(store.count(InteractionQuery.all())).isEqualTo(6);
        assertThat(store.count(InteractionQuery.forOperation(OperationId.of("GET /widgets"))))
                .isEqualTo(2);
        assertThat(store.count(InteractionQuery.withStatus(503))).isEqualTo(1);
        assertThat(store.count(InteractionQuery.serverErrors()))
                .describedAs("500 and 503, and nothing that merely failed to connect")
                .isEqualTo(2);
        assertThat(store.count(InteractionQuery.neverAnswered())).isEqualTo(1);
        assertThat(store.count(InteractionQuery.all()
                .andOutcome(InteractionQuery.Outcome.MALFORMED))).isEqualTo(1);
        assertThat(store.count(InteractionQuery.forOperation(OperationId.of("POST /widgets"))
                .andStatusClass(5))).isEqualTo(1);
        assertThat(store.count(InteractionQuery.forOperation(OperationId.of("GET /nothing"))))
                .isZero();
    }

    @Test
    void a_limit_caps_find_but_not_count() {
        IntStream.range(0, 10).forEach(i -> store.record(Interactions.answered("GET /widgets", 200,
                Interactions.NOON.plusSeconds(i))));

        assertThat(store.find(InteractionQuery.all().limitedTo(3))).hasSize(3);
        assertThat(store.count(InteractionQuery.all().limitedTo(3))).isEqualTo(10);
    }

    @Test
    void an_interaction_can_be_found_by_id() {
        Interaction stored = Interactions.elaborate();
        store.record(stored);

        assertThat(store.byId(stored.id())).contains(stored);
        assertThat(store.byId(InteractionId.of("never-happened"))).isEmpty();
    }

    @Test
    void recording_the_same_interaction_twice_keeps_one() {
        Interaction stored = Interactions.elaborate();

        store.record(stored);
        store.record(stored);

        assertThat(store.count(InteractionQuery.all())).isEqualTo(1);
    }

    @Test
    void a_reopened_file_holds_what_was_recorded() {
        Path file = directory.resolve("run.sqlite");
        Interaction stored = Interactions.elaborate();

        try (SqliteInteractionStore writing = SqliteInteractionStore.at(file)) {
            writing.record(stored);
            writing.record(Interactions.failed("GET /gone"));
        }

        try (SqliteInteractionStore reading = SqliteInteractionStore.at(file)) {
            assertThat(reading.count(InteractionQuery.all())).isEqualTo(2);
            assertThat(reading.byId(stored.id())).contains(stored);
        }
    }

    @Test
    void two_stores_do_not_share_interactions() {
        try (SqliteInteractionStore other = SqliteInteractionStore.at(directory.resolve("b.db"))) {
            store.record(Interactions.answered("GET /a", 200));
            other.record(Interactions.answered("GET /b", 200));
            other.record(Interactions.answered("GET /c", 200));

            assertThat(store.count(InteractionQuery.all())).isEqualTo(1);
            assertThat(other.count(InteractionQuery.all())).isEqualTo(2);
        }
    }

    @Test
    void recording_from_many_threads_loses_nothing() throws InterruptedException {
        int writers = 8;
        int each = 25;
        CountDownLatch done = new CountDownLatch(writers);

        for (int writer = 0; writer < writers; writer++) {
            Thread.ofVirtual().start(() -> {
                try {
                    for (int i = 0; i < each; i++) {
                        store.record(Interactions.answered("GET /widgets", 200));
                    }
                } finally {
                    done.countDown();
                }
            });
        }

        assertThat(done.await(30, TimeUnit.SECONDS)).isTrue();
        assertThat(store.count(InteractionQuery.all())).isEqualTo((long) writers * each);
    }

    @Test
    void a_closed_store_can_be_closed_again_and_refuses_queries() {
        SqliteInteractionStore closed = SqliteInteractionStore.at(directory.resolve("closed.db"));
        closed.close();
        closed.close();

        assertThatExceptionOfType(InteractionStoreException.class)
                .isThrownBy(() -> closed.count(InteractionQuery.all()))
                .withMessageContaining("closed");
    }

    @Test
    void an_unusable_path_is_named_in_the_exception() {
        Path insideAFile = directory.resolve("not-a-directory").resolve("run.db");

        assertThatExceptionOfType(InteractionStoreException.class)
                .isThrownBy(() -> SqliteInteractionStore.at(insideAFile))
                .withMessageContaining("run.db");
    }

    @Test
    void the_file_is_a_sqlite_database_of_json_documents() throws Exception {
        Path file = directory.resolve("run.sqlite");
        try (SqliteInteractionStore writing = SqliteInteractionStore.at(file)) {
            writing.record(Interactions.elaborate());
        }

        assertThat(Files.readAllBytes(file))
                .describedAs("every SQLite file starts by saying so")
                .startsWith("SQLite format 3".getBytes(StandardCharsets.US_ASCII));

        List<String> documents = readColumn(file, "SELECT document FROM interaction");
        assertThat(documents).hasSize(1);
        assertThat(documents.get(0))
                .describedAs("the interaction is stored as JSON, which is what makes a run "
                        + "readable by tools that never heard of RESTest")
                .contains("\"operation\":\"POST /widgets\"")
                .contains("\"status\":201")
                .contains("\"name\":\"a widget\"");
        assertThat(readColumn(file, "SELECT operation FROM interaction"))
                .describedAs("the facts people filter on are plain columns, so SQL can be used "
                        + "directly against a stored run")
                .containsExactly("POST /widgets");
    }

    @ParameterizedTest
    @CsvSource({"page_size, 16384", "journal_mode, wal"})
    void a_new_file_keeps_the_page_size_and_journal_mode_the_store_sets(String pragma, String value) throws Exception {
        Path file = directory.resolve("run.sqlite");
        try (SqliteInteractionStore writing = SqliteInteractionStore.at(file)) {
            writing.record(Interactions.answered("GET /pets", 200));
        }

        assertThat(readColumn(file, "PRAGMA " + pragma)).containsExactly(value);
    }

    @Test
    void an_older_file_keeps_its_page_size() throws Exception {
        Path file = directory.resolve("run.sqlite");
        execute(file, "PRAGMA page_size = 4096", "CREATE TABLE made_earlier (a)");

        try (SqliteInteractionStore writing = SqliteInteractionStore.at(file)) {
            writing.record(Interactions.answered("GET /pets", 200));
        }

        assertThat(readColumn(file, "PRAGMA page_size"))
                .describedAs("how big a block a file is written in is settled when it is created, so "
                        + "a run somebody started last month goes on being added to rather than "
                        + "failing because this version would have chosen differently")
                .containsExactly("4096");
        assertThat(readColumn(file, "SELECT operation FROM interaction"))
                .containsExactly("GET /pets");
    }

    @Test
    void a_record_after_max_batch_age_commits_the_batch() throws Exception {
        Path file = directory.resolve("run.sqlite");
        try (SqliteInteractionStore writing = SqliteInteractionStore.at(file)) {
            writing.record(Interactions.answered("GET /pets", 200));
            // The store reads System.nanoTime() and takes no clock, so the test waits past
            // MAX_BATCH_AGE. The second record is what commits the first; nothing is closed.
            Thread.sleep(MAX_BATCH_AGE.plusMillis(100).toMillis());
            writing.record(Interactions.answered("GET /shelters", 200));

            assertThat(readColumn(file, "SELECT operation FROM interaction"))
                    .describedAs("a handful of interactions must not sit invisible for minutes "
                            + "because the API under test went quiet")
                    .contains("GET /pets");
        }
    }

    @Test
    void a_full_batch_is_committed_before_close() throws Exception {
        Path file = directory.resolve("run.sqlite");
        try (SqliteInteractionStore writing = SqliteInteractionStore.at(file)) {
            for (int i = 0; i < 2 * MAX_BATCH_SIZE; i++) {
                writing.record(Interactions.answered("GET /pets", 200));
            }

            assertThat(rowsIn(file))
                    .describedAs("what is waiting is held in memory, so a run of a hundred thousand "
                            + "requests must not be one batch of a hundred thousand")
                    .isGreaterThanOrEqualTo(MAX_BATCH_SIZE);
        }
    }

    @Test
    void a_query_commits_the_uncommitted_rows_first() throws Exception {
        Path file = directory.resolve("run.sqlite");
        try (SqliteInteractionStore writing = SqliteInteractionStore.at(file)) {
            writing.record(Interactions.answered("GET /pets", 200));

            assertThat(writing.count(InteractionQuery.all())).isEqualTo(1);
            assertThat(rowsIn(file))
                    .describedAs("a run whose own report says one thing while the file beside it "
                            + "says another is worse than either answer on its own")
                    .isEqualTo(1);
        }
    }

    @Test
    void rows_recorded_after_a_query_are_committed() {
        Path file = directory.resolve("run.sqlite");
        try (SqliteInteractionStore writing = SqliteInteractionStore.at(file)) {
            writing.record(Interactions.answered("GET /pets", 200));
            writing.count(InteractionQuery.all());
            writing.record(Interactions.answered("GET /shelters", 200));
        }

        try (SqliteInteractionStore reading = SqliteInteractionStore.at(file)) {
            assertThat(reading.count(InteractionQuery.all()))
                    .describedAs("asking a run a question in the middle of it must not cost the "
                            + "interactions that come after the question")
                    .isEqualTo(2);
        }
    }

    @Test
    void a_transport_failure_keeps_no_status_code_of_the_interaction_before() {
        store.record(Interactions.answered("GET /pets", 200));
        store.record(Interactions.failed("GET /gone"));

        assertThat(store.count(InteractionQuery.withStatus(200)))
                .describedAs("the same statement writes every interaction, so a value not set for "
                        + "one of them would silently keep what the one before it left there")
                .isEqualTo(1);
        assertThat(store.count(InteractionQuery.neverAnswered())).isEqualTo(1);
    }

    @Test
    void closing_commits_the_uncommitted_rows() {
        Path file = directory.resolve("run.sqlite");
        try (SqliteInteractionStore writing = SqliteInteractionStore.at(file)) {
            writing.record(Interactions.answered("GET /pets", 200));
            writing.record(Interactions.answered("GET /shelters", 200));
            writing.record(Interactions.answered("GET /vets", 200));
        }

        try (SqliteInteractionStore reading = SqliteInteractionStore.at(file)) {
            assertThat(reading.count(InteractionQuery.all()))
                    .describedAs("far fewer than a whole batch, so these three are only in the file "
                            + "if closing the store put them there")
                    .isEqualTo(3);
        }
    }

    private static void execute(Path file, String... sql) throws Exception {
        SQLiteDataSource source = new SQLiteDataSource();
        source.setUrl("jdbc:sqlite:" + file.toAbsolutePath());
        try (var connection = source.getConnection(); var statement = connection.createStatement()) {
            for (String one : sql) {
                statement.execute(one);
            }
        }
    }

    private static long rowsIn(Path file) throws Exception {
        return Long.parseLong(readColumn(file, "SELECT COUNT(*) FROM interaction").get(0));
    }

    private static List<String> readColumn(Path file, String sql) throws Exception {
        SQLiteDataSource source = new SQLiteDataSource();
        source.setUrl("jdbc:sqlite:" + file.toAbsolutePath());
        try (var connection = source.getConnection();
                var statement = connection.createStatement();
                var rows = statement.executeQuery(sql)) {
            List<String> values = new ArrayList<>();
            while (rows.next()) {
                values.add(rows.getString(1));
            }
            return values;
        }
    }
}
