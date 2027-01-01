package dev.akinova.zero.data.database.internal;

import dev.akinova.zero.data.database.DatabaseKind;
import dev.akinova.zero.data.database.Migration;
import dev.akinova.zero.data.database.SqlMigration;
import dev.akinova.zero.kernel.data.spi.DataBackendContext;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javax.sql.DataSource;

/** Applies explicitly scanned SQL migrations using the history table as an atomic claim lock. */
public final class JdbcMigrationRunner {

    private static final long WAIT_NANOS = TimeUnit.SECONDS.toNanos(30);
    private static final long POLL_MILLIS = 100;
    private static final String APPLIED = "APPLIED";
    private static final String RUNNING = "RUNNING";
    private static final String FAILED = "FAILED";
    private static final String REVERTING = "REVERTING";
    private static final String REVERT_FAILED = "REVERT_FAILED";

    private final String namespace;
    private final DatabaseKind kind;
    private final DataSource dataSource;
    private final JdbcDialect dialect;
    private final ClassLoader classLoader;
    private final Supplier<DataBackendContext> context;

    public JdbcMigrationRunner(
            String namespace,
            DatabaseKind kind,
            DataSource dataSource,
            ClassLoader classLoader,
            Supplier<DataBackendContext> context) {
        this.namespace = Objects.requireNonNull(namespace, "namespace");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
        this.dialect = JdbcDialect.of(kind);
        this.classLoader = Objects.requireNonNull(classLoader, "classLoader");
        this.context = Objects.requireNonNull(context, "context");
    }

    public int run(List<String> packagePrefixes) {
        guard("Running database migrations");
        List<Registered> registered = registered(packagePrefixes);
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(true);
            ensureHistory(connection);
            List<HistoryRow> history = settle(connection);
            validatePrefix(registered, history);
            int applied = 0;
            int index = history.size();
            while (index < registered.size()) {
                Registered migration = registered.get(index);
                if (claim(connection, migration.id(), RUNNING)) {
                    apply(connection, migration);
                    applied++;
                    index++;
                    continue;
                }
                history = settle(connection);
                validatePrefix(registered, history);
                if (history.size() > index
                        && history.get(index).id().equals(migration.id())
                        && APPLIED.equals(history.get(index).status())) {
                    index = history.size();
                }
            }
            return applied;
        } catch (SQLException failure) {
            throw SqlErrors.failure("Running database migrations", failure);
        }
    }

    public boolean revertLast(List<String> packagePrefixes) {
        guard("Reverting a database migration");
        List<Registered> registered = registered(packagePrefixes);
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(true);
            ensureHistory(connection);
            List<HistoryRow> history = settle(connection);
            validatePrefix(registered, history);
            if (history.isEmpty()) {
                return false;
            }
            HistoryRow last = history.get(history.size() - 1);
            Registered migration = registered.get(history.size() - 1);
            int updated = setStatus(connection, migration.id(), REVERTING, APPLIED);
            if (updated != 1) {
                history = settle(connection);
                validatePrefix(registered, history);
                if (history.size() < registered.size()
                        && history.stream().noneMatch(row -> row.id().equals(migration.id()))) {
                    return false;
                }
                throw failure(
                        migration.id(),
                        "revert",
                        new IllegalStateException("migration history changed concurrently"));
            }
            revert(connection, migration);
            return true;
        } catch (SQLException failure) {
            throw SqlErrors.failure("Reverting a database migration", failure);
        }
    }

    private void apply(Connection connection, Registered migration) {
        try {
            connection.setAutoCommit(false);
            migration.migration().up(new SqlMigrationContextImpl(connection));
            connection.commit();
            connection.setAutoCommit(true);
            if (setStatus(connection, migration.id(), APPLIED, RUNNING) != 1) {
                throw new IllegalStateException("migration history was changed concurrently");
            }
        } catch (SQLException | RuntimeException failure) {
            rollback(connection, failure);
            markFailure(connection, migration.id(), RUNNING, FAILED);
            throw failure(migration.id(), "apply", failure);
        }
    }

    private void revert(Connection connection, Registered migration) {
        try {
            connection.setAutoCommit(false);
            migration.migration().down(new SqlMigrationContextImpl(connection));
            connection.commit();
            connection.setAutoCommit(true);
            if (deleteHistory(connection, migration.id(), REVERTING) != 1) {
                throw new IllegalStateException("migration history was changed concurrently");
            }
        } catch (SQLException | RuntimeException failure) {
            rollback(connection, failure);
            markFailure(connection, migration.id(), REVERTING, REVERT_FAILED);
            throw failure(migration.id(), "revert", failure);
        }
    }

    private void markFailure(Connection connection, String id, String expected, String newStatus) {
        try {
            connection.setAutoCommit(true);
            setStatus(connection, id, newStatus, expected);
        } catch (SQLException markFailure) {
            DataBackendContext current = context.get();
            if (current != null) {
                current.logger()
                        .warning("A failed database migration could not be marked " + newStatus);
            }
        }
    }

    private static void rollback(Connection connection, Throwable failure) {
        try {
            if (!connection.getAutoCommit()) {
                connection.rollback();
            }
        } catch (SQLException rollbackFailure) {
            failure.addSuppressed(rollbackFailure);
        }
    }

    private boolean claim(Connection connection, String id, String status) throws SQLException {
        String sql =
                "INSERT INTO "
                        + dialect.quote(JdbcDialect.HISTORY_TABLE)
                        + " ("
                        + dialect.quote("namespace")
                        + ", "
                        + dialect.quote("target")
                        + ", "
                        + dialect.quote("migration_id")
                        + ", "
                        + dialect.quote("status")
                        + ", "
                        + dialect.quote("updated_at")
                        + ") VALUES (?, ?, ?, ?, ?)";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, namespace);
            statement.setString(2, kind.name());
            statement.setString(3, id);
            statement.setString(4, status);
            statement.setLong(5, System.currentTimeMillis());
            statement.executeUpdate();
            return true;
        } catch (SQLException failure) {
            if (isUniqueViolation(failure)) {
                return false;
            }
            throw failure;
        }
    }

    private int setStatus(Connection connection, String id, String newStatus, String expectedStatus)
            throws SQLException {
        String sql =
                "UPDATE "
                        + dialect.quote(JdbcDialect.HISTORY_TABLE)
                        + " SET "
                        + dialect.quote("status")
                        + " = ?, "
                        + dialect.quote("updated_at")
                        + " = ? WHERE "
                        + dialect.quote("namespace")
                        + " = ? AND "
                        + dialect.quote("target")
                        + " = ? AND "
                        + dialect.quote("migration_id")
                        + " = ? AND "
                        + dialect.quote("status")
                        + " = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, newStatus);
            statement.setLong(2, System.currentTimeMillis());
            statement.setString(3, namespace);
            statement.setString(4, kind.name());
            statement.setString(5, id);
            statement.setString(6, expectedStatus);
            return statement.executeUpdate();
        }
    }

    private int deleteHistory(Connection connection, String id, String expectedStatus)
            throws SQLException {
        String sql =
                "DELETE FROM "
                        + dialect.quote(JdbcDialect.HISTORY_TABLE)
                        + " WHERE "
                        + dialect.quote("namespace")
                        + " = ? AND "
                        + dialect.quote("target")
                        + " = ? AND "
                        + dialect.quote("migration_id")
                        + " = ? AND "
                        + dialect.quote("status")
                        + " = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, namespace);
            statement.setString(2, kind.name());
            statement.setString(3, id);
            statement.setString(4, expectedStatus);
            return statement.executeUpdate();
        }
    }

    private List<HistoryRow> settle(Connection connection) throws SQLException {
        long deadline = System.nanoTime() + WAIT_NANOS;
        while (true) {
            List<HistoryRow> rows = history(connection);
            boolean waiting = false;
            for (HistoryRow row : rows) {
                if (APPLIED.equals(row.status())) {
                    continue;
                }
                if (RUNNING.equals(row.status()) || REVERTING.equals(row.status())) {
                    if (System.nanoTime() < deadline) {
                        waiting = true;
                        continue;
                    }
                }
                throw new ZeroException(
                        ErrorCode.DATABASE_MIGRATION_FAILED,
                        "migration '"
                                + row.id()
                                + "' is in state "
                                + row.status()
                                + "; repair the schema and migration history before continuing");
            }
            if (!waiting) {
                return rows;
            }
            try {
                TimeUnit.MILLISECONDS.sleep(POLL_MILLIS);
            } catch (InterruptedException failure) {
                Thread.currentThread().interrupt();
                throw new ZeroException(
                        ErrorCode.DATABASE_MIGRATION_FAILED,
                        "interrupted while waiting for another migration to finish",
                        failure);
            }
        }
    }

    private List<HistoryRow> history(Connection connection) throws SQLException {
        String sql =
                "SELECT "
                        + dialect.quote("migration_id")
                        + ", "
                        + dialect.quote("status")
                        + " FROM "
                        + dialect.quote(JdbcDialect.HISTORY_TABLE)
                        + " WHERE "
                        + dialect.quote("namespace")
                        + " = ? AND "
                        + dialect.quote("target")
                        + " = ? ORDER BY "
                        + dialect.quote("migration_id")
                        + " ASC";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, namespace);
            statement.setString(2, kind.name());
            try (ResultSet result = statement.executeQuery()) {
                List<HistoryRow> rows = new ArrayList<>();
                while (result.next()) {
                    rows.add(new HistoryRow(result.getString(1), result.getString(2)));
                }
                return rows;
            }
        }
    }

    private void ensureHistory(Connection connection) throws SQLException {
        if (historyExists(connection)) {
            return;
        }
        SQLException failure = null;
        for (int attempt = 0; attempt < 5; attempt++) {
            try (PreparedStatement statement =
                    connection.prepareStatement(dialect.createHistoryTableSql())) {
                statement.execute();
                return;
            } catch (SQLException createFailure) {
                failure = createFailure;
                if (historyExists(connection)) {
                    return;
                }
                try {
                    TimeUnit.MILLISECONDS.sleep(POLL_MILLIS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw createFailure;
                }
            }
        }
        throw failure;
    }

    private boolean historyExists(Connection connection) {
        String probe = "SELECT 1 FROM " + dialect.quote(JdbcDialect.HISTORY_TABLE) + " WHERE 1 = 0";
        try (Statement statement = connection.createStatement();
                ResultSet ignored = statement.executeQuery(probe)) {
            return true;
        } catch (SQLException missing) {
            return false;
        }
    }

    private List<Registered> registered(List<String> prefixes) {
        List<Class<?>> classes =
                MigrationScanner.scan(classLoader, prefixes, kind, SqlMigration.class);
        Map<String, Registered> byId = new TreeMap<>();
        for (Class<?> type : classes) {
            Migration annotation = type.getAnnotation(Migration.class);
            String id = annotation.value();
            if (byId.containsKey(id)) {
                throw new ZeroException(
                        ErrorCode.DATABASE_MIGRATION_FAILED,
                        "duplicate migration identifier '"
                                + id
                                + "' in "
                                + byId.get(id).type().getName()
                                + " and "
                                + type.getName());
            }
            byId.put(id, new Registered(id, type, instantiate(type)));
        }
        return List.copyOf(byId.values());
    }

    private static SqlMigration instantiate(Class<?> type) {
        try {
            Constructor<?> constructor = type.getDeclaredConstructor();
            return (SqlMigration) constructor.newInstance();
        } catch (NoSuchMethodException
                | InstantiationException
                | IllegalAccessException
                | InvocationTargetException failure) {
            throw new ZeroException(
                    ErrorCode.DATABASE_MIGRATION_FAILED,
                    "cannot instantiate migration " + type.getName(),
                    failure);
        }
    }

    private static void validatePrefix(List<Registered> registered, List<HistoryRow> history) {
        if (history.size() > registered.size()) {
            throw new ZeroException(
                    ErrorCode.DATABASE_MIGRATION_FAILED,
                    "migration history contains an applied migration that is no longer"
                            + " registered; restore the migration class before running");
        }
        for (int index = 0; index < history.size(); index++) {
            String applied = history.get(index).id();
            String expected = registered.get(index).id();
            if (!applied.equals(expected)) {
                throw new ZeroException(
                        ErrorCode.DATABASE_MIGRATION_FAILED,
                        "migration history is not a prefix of the registered migrations: expected"
                                + " '"
                                + expected
                                + "' at position "
                                + index
                                + " but found '"
                                + applied
                                + "'");
            }
        }
    }

    private void guard(String operation) {
        DataBackendContext current = context.get();
        if (current != null) {
            current.requireOffServerThread(operation);
        }
    }

    private static boolean isUniqueViolation(SQLException failure) {
        String state = failure.getSQLState();
        int vendor = failure.getErrorCode();
        return (state != null && state.startsWith("23"))
                || vendor == 19
                || vendor == 1062
                || vendor == 23505;
    }

    private static ZeroException failure(String id, String phase, Throwable cause) {
        return new ZeroException(
                ErrorCode.DATABASE_MIGRATION_FAILED,
                "migration '"
                        + id
                        + "' "
                        + phase
                        + " failed; repair the schema and migration history before continuing",
                cause);
    }

    private record Registered(String id, Class<?> type, SqlMigration migration) {}

    private record HistoryRow(String id, String status) {}
}
