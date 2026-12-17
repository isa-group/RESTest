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
package io.restest.store;

import io.restest.core.codec.InteractionDocument;
import io.restest.core.execution.Interaction;
import io.restest.core.execution.InteractionId;
import io.restest.core.execution.InteractionOutcome;
import io.restest.core.json.JsonException;
import io.restest.core.json.JsonText;
import io.restest.core.store.InteractionQuery;
import io.restest.core.store.InteractionStore;
import io.restest.core.store.InteractionStoreException;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import org.sqlite.SQLiteDataSource;

/**
 * Stores the interactions of a run in SQLite, one row each: the interaction as a JSON document,
 * with indexed columns for its operation, status code and outcome.
 *
 * <p>A file store uses write-ahead logging, so other programs can read it during a run without
 * blocking its writes. Rows are committed in batches: when an interaction arrives, the batch is
 * committed if it has reached a maximum size or its first row a maximum age. Nothing else checks
 * the age. {@link #find}, {@link #count}, {@link #byId} and {@link #close} commit first. A killed
 * process loses the uncommitted rows. A failed commit attempts to roll them back and throws
 * {@link InteractionStoreException}.
 *
 * <p>SQLite may keep files ending in {@code -wal} and {@code -shm} beside the database file.
 * Committed rows can be in the {@code -wal} file and not yet in the database file.
 */
public final class SqliteInteractionStore implements InteractionStore {

    // Raise it when the table changes: a store refuses a file with a higher version.
    private static final int LAYOUT_VERSION = 1;

    // Four times the SQLite default. SQLite applies it only to an empty file.
    private static final int PAGE_SIZE = 16_384;

    static final int MAX_BATCH_SIZE = 256;

    static final Duration MAX_BATCH_AGE = Duration.ofMillis(250);

    private static final List<String> SCHEMA = List.of(
            """
            CREATE TABLE IF NOT EXISTS interaction (
                id            TEXT PRIMARY KEY,
                test_case     TEXT    NOT NULL,
                operation     TEXT    NOT NULL,
                method        TEXT    NOT NULL,
                url           TEXT    NOT NULL,
                status_code   INTEGER,
                outcome       TEXT    NOT NULL,
                sent_at       TEXT    NOT NULL,
                sent_at_nanos INTEGER NOT NULL,
                elapsed_nanos INTEGER NOT NULL,
                document      TEXT    NOT NULL
            )""",
            "CREATE INDEX IF NOT EXISTS interaction_by_operation ON interaction (operation)",
            "CREATE INDEX IF NOT EXISTS interaction_by_status ON interaction (status_code)",
            "CREATE INDEX IF NOT EXISTS interaction_by_outcome ON interaction (outcome)",
            "CREATE INDEX IF NOT EXISTS interaction_in_order ON interaction (sent_at_nanos)");

    private static final String INSERT = """
            INSERT OR REPLACE INTO interaction
                (id, test_case, operation, method, url, status_code, outcome, sent_at,
                 sent_at_nanos, elapsed_nanos, document)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    // By sent_at_nanos, not sent_at: Instant.toString prints a varying number of decimals, so the
    // text does not sort by time.
    private static final String ORDER = " ORDER BY sent_at_nanos, rowid";

    private final ReentrantLock lock = new ReentrantLock();
    private final String location;

    // Guarded by lock.
    private final Connection connection;
    private final PreparedStatement insert;
    private int uncommittedRows;
    private long commitDueAt;
    private boolean closed;

    private SqliteInteractionStore(String url, String location) {
        this.location = location;
        SQLiteDataSource source = new SQLiteDataSource();
        source.setUrl(url);
        Connection opened = null;
        try {
            opened = source.getConnection();
            configure(opened);
            initializeSchema(opened, location);
            // Opens a transaction, so it comes after configure: SQLite refuses journal_mode and
            // synchronous inside one.
            opened.setAutoCommit(false);
            this.insert = opened.prepareStatement(INSERT);
            this.connection = opened;
        } catch (SQLException | RuntimeException e) {
            closeQuietly(opened);
            if (e instanceof InteractionStoreException already) {
                throw already;
            }
            throw new InteractionStoreException("The run's evidence could not be opened at "
                    + location + ": " + e.getMessage(), e);
        }
    }

    // page_size first: once journal_mode = WAL has written to an empty file, its page size stays.
    // Not set through SQLiteConfig, which applies pragmas in the order of a hash table.
    private static void configure(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA page_size = " + PAGE_SIZE);
            statement.execute("PRAGMA journal_mode = WAL");
            statement.execute("PRAGMA synchronous = NORMAL");
        }
    }

    private static void initializeSchema(Connection connection, String location)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            int written;
            try (ResultSet rows = statement.executeQuery("PRAGMA user_version")) {
                written = rows.next() ? rows.getInt(1) : 0;
            }
            if (written > LAYOUT_VERSION) {
                throw new InteractionStoreException("The run at " + location + " was written by "
                        + "a newer version of RESTest (its layout is " + written + ", this version "
                        + "knows " + LAYOUT_VERSION + "), so it cannot be read here");
            }
            for (String schema : SCHEMA) {
                statement.execute(schema);
            }
            statement.execute("PRAGMA user_version = " + LAYOUT_VERSION);
        }
    }

    private static void closeQuietly(Connection connection) {
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException beyondHelp) {
                // Already failing; the original failure is the one worth reporting.
            }
        }
    }

    // Clamped rather than refused, so an interaction with an instant out of range is still stored.
    private static long epochNanos(Instant instant) {
        try {
            return Math.addExact(
                    Math.multiplyExact(instant.getEpochSecond(), 1_000_000_000L), instant.getNano());
        } catch (ArithmeticException outOfRange) {
            return instant.isAfter(Instant.EPOCH) ? Long.MAX_VALUE : Long.MIN_VALUE;
        }
    }

    /**
     * Opens a store in {@code file}, creating it if absent and adding to it if present.
     *
     * @throws InteractionStoreException if the file cannot be opened, for example because its
     *     directory does not exist, or if its schema version is newer than this class supports
     */
    public static SqliteInteractionStore at(Path file) {
        Objects.requireNonNull(file, "file");
        return new SqliteInteractionStore("jdbc:sqlite:" + file.toAbsolutePath(), file.toString());
    }

    /** Opens a store held in memory and discarded on close. */
    public static SqliteInteractionStore inMemory() {
        return new SqliteInteractionStore("jdbc:sqlite::memory:", "memory");
    }

    @Override
    public void record(Interaction interaction) {
        Objects.requireNonNull(interaction, "interaction");
        String document = JsonText.write(InteractionDocument.of(interaction));
        lock.lock();
        try {
            ensureOpen();
            // The reused statement keeps its values, so every parameter is set, null included.
            insert.setString(1, interaction.id().value());
            insert.setString(2, interaction.testCase().id().value());
            insert.setString(3, interaction.testCase().operation().value());
            insert.setString(4, interaction.request().method().name());
            insert.setString(5, interaction.request().url());
            Optional<Integer> status = interaction.statusCode();
            if (status.isPresent()) {
                insert.setInt(6, status.get());
            } else {
                insert.setNull(6, Types.INTEGER);
            }
            insert.setString(7, outcomeOf(interaction));
            insert.setString(8, interaction.sentAt().toString());
            insert.setLong(9, epochNanos(interaction.sentAt()));
            insert.setLong(10, interaction.elapsed().toNanos());
            insert.setString(11, document);
            insert.executeUpdate();
            uncommittedRows++;
            if (uncommittedRows == 1) {
                commitDueAt = System.nanoTime() + MAX_BATCH_AGE.toNanos();
            }
            // Subtracted, not compared, as System.nanoTime asks: its values may overflow.
            if (uncommittedRows >= MAX_BATCH_SIZE || System.nanoTime() - commitDueAt >= 0) {
                commit();
            }
        } catch (SQLException e) {
            throw failure("write an interaction to", e);
        } finally {
            lock.unlock();
        }
    }

    // Commits even with no uncommitted rows: that ends the read transaction a query leaves open.
    private void commit() {
        int lost = uncommittedRows;
        // Reset first, so the rows of a failed commit do not count toward the next batch.
        uncommittedRows = 0;
        try {
            connection.commit();
        } catch (SQLException commitFailure) {
            rollbackQuietly();
            throw new InteractionStoreException("Could not save " + lost + " interaction(s) to the "
                    + "run's evidence at " + location + ": " + commitFailure.getMessage(),
                    commitFailure);
        }
    }

    private void rollbackQuietly() {
        try {
            connection.rollback();
        } catch (SQLException beyondHelp) {
            // Already failing; the original failure is the one worth reporting.
        }
    }

    private void ensureOpen() {
        if (closed) {
            throw new InteractionStoreException(
                    "This store is closed, so " + location + " can no longer be used");
        }
    }

    @Override
    public List<Interaction> find(InteractionQuery query) {
        Objects.requireNonNull(query, "query");
        List<Object> values = new ArrayList<>();
        String sql = "SELECT id, document FROM interaction" + where(query, values) + ORDER
                + query.limit().map(limit -> " LIMIT " + limit).orElse("");
        // Only the JSON parsing runs after the lock is released, so record does not wait for it.
        List<String[]> rowsRead = new ArrayList<>();
        lock.lock();
        try (PreparedStatement select = prepareQuery(sql)) {
            bind(select, values);
            try (ResultSet rows = select.executeQuery()) {
                while (rows.next()) {
                    rowsRead.add(new String[] {rows.getString(1), rows.getString(2)});
                }
            }
        } catch (SQLException e) {
            throw failure("read interactions from", e);
        } finally {
            lock.unlock();
        }
        return rowsRead.stream().map(row -> read(row[0], row[1])).toList();
    }

    private static Interaction read(String id, String document) {
        try {
            return InteractionDocument.toInteraction(JsonText.read(document));
        } catch (JsonException e) {
            throw new InteractionStoreException(
                    "The interaction recorded as " + id + " could not be read back: "
                            + e.getMessage(), e);
        }
    }

    /**
     * {@inheritDoc}
     *
     * <p>Ignores the limit of the query.
     */
    @Override
    public long count(InteractionQuery query) {
        Objects.requireNonNull(query, "query");
        List<Object> values = new ArrayList<>();
        String sql = "SELECT COUNT(*) FROM interaction" + where(query, values);
        lock.lock();
        try (PreparedStatement select = prepareQuery(sql)) {
            bind(select, values);
            try (ResultSet rows = select.executeQuery()) {
                return rows.next() ? rows.getLong(1) : 0;
            }
        } catch (SQLException e) {
            throw failure("count interactions in", e);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public Optional<Interaction> byId(InteractionId id) {
        Objects.requireNonNull(id, "id");
        lock.lock();
        try (PreparedStatement select =
                prepareQuery("SELECT document FROM interaction WHERE id = ?")) {
            select.setString(1, id.value());
            try (ResultSet rows = select.executeQuery()) {
                return rows.next()
                        ? Optional.of(read(id.value(), rows.getString(1)))
                        : Optional.empty();
            }
        } catch (SQLException e) {
            throw failure("read an interaction from", e);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void close() {
        lock.lock();
        try {
            if (closed) {
                return;
            }
            closed = true;
            // Closing the connection with a transaction open would roll it back.
            commit();
            connection.close();
        } catch (SQLException e) {
            throw failure("close", e);
        } finally {
            closeQuietly(connection);
            lock.unlock();
        }
    }

    @Override
    public String toString() {
        return "SqliteInteractionStore[" + location + "]";
    }

    private String where(InteractionQuery query, List<Object> values) {
        List<String> conditions = new ArrayList<>();
        query.operation().ifPresent(operation -> {
            conditions.add("operation = ?");
            values.add(operation.value());
        });
        query.statusCode().ifPresent(status -> {
            conditions.add("status_code = ?");
            values.add(status);
        });
        query.statusClass().ifPresent(firstDigit -> {
            conditions.add("status_code >= ? AND status_code < ?");
            values.add(firstDigit * 100);
            values.add((firstDigit + 1) * 100);
        });
        query.outcome().ifPresent(outcome -> {
            conditions.add("outcome = ?");
            values.add(storedOutcome(outcome));
        });
        return conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions);
    }

    private static void bind(PreparedStatement statement, List<Object> values) throws SQLException {
        for (int i = 0; i < values.size(); i++) {
            statement.setObject(i + 1, values.get(i));
        }
    }

    // Commits first, so new read transactions of other connections can see pending rows and this
    // query starts a new snapshot, not the one a previous query left open.
    private PreparedStatement prepareQuery(String sql) throws SQLException {
        ensureOpen();
        commit();
        return connection.prepareStatement(sql);
    }

    private static String outcomeOf(Interaction interaction) {
        return switch (interaction.outcome()) {
            case InteractionOutcome.Answered ignored ->
                    storedOutcome(InteractionQuery.Outcome.ANSWERED);
            case InteractionOutcome.MalformedResponse ignored ->
                    storedOutcome(InteractionQuery.Outcome.MALFORMED);
            case InteractionOutcome.TransportFailure ignored ->
                    storedOutcome(InteractionQuery.Outcome.FAILED);
        };
    }

    private static String storedOutcome(InteractionQuery.Outcome outcome) {
        return outcome.name().toLowerCase(Locale.ROOT);
    }

    private InteractionStoreException failure(String what, SQLException cause) {
        return new InteractionStoreException(
                "Could not " + what + " the run's evidence at " + location + ": "
                        + cause.getMessage(), cause);
    }
}
