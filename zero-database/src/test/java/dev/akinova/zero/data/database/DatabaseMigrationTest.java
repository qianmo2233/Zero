package dev.akinova.zero.data.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.akinova.zero.kernel.data.DataStore;
import dev.akinova.zero.kernel.data.spi.DataBackendContext;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;

class DatabaseMigrationTest {

    private static final Logger LOGGER = Logger.getLogger("zero-migration-test");
    private static final String APP = "dev.akinova.zero.data.database.fixtures.app";
    private static final String OTHER = "dev.akinova.zero.data.database.fixtures.other";
    private static final String DUPLICATE = "dev.akinova.zero.data.database.fixtures.duplicate";
    private static final String LATE = "dev.akinova.zero.data.database.fixtures.late";
    private static final String FAILING = "dev.akinova.zero.data.database.fixtures.failing";
    private static final String MISMATCH = "dev.akinova.zero.data.database.fixtures.mismatch";
    private static final String SLOW = "dev.akinova.zero.data.database.fixtures.slow";

    @TempDir Path directory;

    @Test
    void explicitScanRunIsOrderedIdempotentAndScoped() throws SQLException {
        SQLiteDataSource source = source("migrate.db");
        ZeroDatabase database = database(source, "migrate_plugin");
        MigrationManager migrations = database.migrations().scan(APP);
        assertThat(migrations.run()).isEqualTo(3);
        assertThat(migrations.run()).isZero();
        assertThat(historyStatus(source, "001_create_homes")).isEqualTo("APPLIED");
        assertThat(historyStatus(source, "003_create_counters")).isEqualTo("APPLIED");
        assertThat(tableExists(source, "homes")).isTrue();
        assertThat(tableExists(source, "other_items")).isFalse();

        assertThat(database.migrations().scan(OTHER).run()).isEqualTo(1);
        assertThat(tableExists(source, "other_items")).isTrue();
        assertThat(database.migrations().run()).isZero();

        SQLiteDataSource isolated = source("isolated.db");
        ZeroDatabase otherOnly = database(isolated, "isolated_plugin");
        assertThat(otherOnly.migrations().scan(OTHER).run()).isEqualTo(1);
        assertThat(tableExists(isolated, "other_items")).isTrue();
        assertThat(tableExists(isolated, "homes")).isFalse();
    }

    @Test
    void revertRunsDownExplicitlyAndRunReappliesIt() throws SQLException {
        SQLiteDataSource source = source("revert.db");
        ZeroDatabase database = database(source, "revert_plugin");
        MigrationManager migrations = database.migrations().scan(APP);
        assertThat(migrations.run()).isEqualTo(3);

        assertThat(migrations.revertLast()).isTrue();
        assertThat(tableExists(source, "counters_long")).isFalse();
        assertThat(historyStatus(source, "003_create_counters")).isNull();
        assertThat(migrations.run()).isEqualTo(1);
        assertThat(tableExists(source, "counters_long")).isTrue();

        assertThat(migrations.revertLast()).isTrue();
        assertThat(migrations.revertLast()).isTrue();
        assertThat(columnExists(source, "homes", "note")).isFalse();
        assertThat(migrations.run()).isEqualTo(2);
        assertThat(columnExists(source, "homes", "note")).isTrue();

        SQLiteDataSource empty = source("empty.db");
        ZeroDatabase emptyDatabase = database(empty, "empty_plugin");
        assertThat(emptyDatabase.migrations().scan(APP).revertLast()).isFalse();
    }

    @Test
    void rejectsDuplicateMismatchedAndOutOfOrderMigrationsBeforeApplying() {
        SQLiteDataSource duplicate = source("duplicate.db");
        ZeroDatabase duplicateDatabase = database(duplicate, "duplicate_plugin");
        assertThatThrownBy(() -> duplicateDatabase.migrations().scan(DUPLICATE).run())
                .isInstanceOf(ZeroException.class)
                .extracting(failure -> ((ZeroException) failure).code())
                .isEqualTo(ErrorCode.DATABASE_MIGRATION_FAILED);

        SQLiteDataSource mismatch = source("mismatch.db");
        ZeroDatabase mismatchDatabase = database(mismatch, "mismatch_plugin");
        assertThatThrownBy(() -> mismatchDatabase.migrations().scan(MISMATCH).run())
                .isInstanceOf(ZeroException.class)
                .extracting(failure -> ((ZeroException) failure).code())
                .isEqualTo(ErrorCode.DATABASE_MIGRATION_FAILED);

        SQLiteDataSource late = source("late.db");
        ZeroDatabase lateDatabase = database(late, "late_plugin");
        assertThat(lateDatabase.migrations().scan(APP).run()).isEqualTo(3);
        assertThatThrownBy(() -> lateDatabase.migrations().scan(LATE).run())
                .isInstanceOf(ZeroException.class)
                .extracting(failure -> ((ZeroException) failure).code())
                .isEqualTo(ErrorCode.DATABASE_MIGRATION_FAILED);
    }

    @Test
    void failedMigrationLeavesDirtyHistoryAndBlocksLaterRuns() throws SQLException {
        SQLiteDataSource source = source("failure.db");
        ZeroDatabase database = database(source, "failure_plugin");
        MigrationManager migrations = database.migrations().scan(FAILING);
        assertThatThrownBy(migrations::run)
                .isInstanceOf(ZeroException.class)
                .extracting(failure -> ((ZeroException) failure).code())
                .isEqualTo(ErrorCode.DATABASE_MIGRATION_FAILED);
        assertThat(historyStatus(source, "001_failing")).isEqualTo("FAILED");
        assertThat(tableExists(source, "partial_change")).isFalse();
        assertThatThrownBy(migrations::run)
                .isInstanceOf(ZeroException.class)
                .hasMessageContaining("FAILED");
    }

    @Test
    void concurrentRunnersApplyEachMigrationOnce() throws Exception {
        SQLiteDataSource firstSource = source("concurrent.db");
        SQLiteDataSource secondSource = source("concurrent.db");
        ZeroDatabase first = database(firstSource, "concurrent_plugin");
        ZeroDatabase second = database(secondSource, "concurrent_plugin");
        CyclicBarrier barrier = new CyclicBarrier(2);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> firstRun =
                    executor.submit(
                            () -> {
                                barrier.await();
                                return first.migrations().scan(SLOW).run();
                            });
            Future<Integer> secondRun =
                    executor.submit(
                            () -> {
                                barrier.await();
                                return second.migrations().scan(SLOW).run();
                            });
            int total = firstRun.get() + secondRun.get();
            assertThat(total).isEqualTo(1);
            assertThat(historyStatus(firstSource, "001_slow")).isEqualTo("APPLIED");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void migrationsRejectTheServerThreadOnceTheStoreIsOpen() {
        SQLiteDataSource source = source("guard.db");
        ZeroDatabase database = database(source, "guard_plugin");
        DataStore store =
                database.open(
                        new DataBackendContext(
                                directory, LOGGER, Duration.ofSeconds(2), () -> true));
        try {
            assertThatThrownBy(() -> database.migrations().scan(APP).run())
                    .isInstanceOf(ZeroException.class)
                    .extracting(failure -> ((ZeroException) failure).code())
                    .isEqualTo(ErrorCode.DATA_OFF_THREAD);
        } finally {
            store.close();
        }
    }

    @Test
    void migrationsRejectTheServerThreadAsSoonAsTheBackendIsAttached() {
        ZeroDatabase database = database(source("attached-guard.db"), "attached_plugin");
        database.attach(
                new DataBackendContext(directory, LOGGER, Duration.ofSeconds(2), () -> true));
        assertThatThrownBy(() -> database.migrations().scan(APP).run())
                .isInstanceOf(ZeroException.class)
                .extracting(failure -> ((ZeroException) failure).code())
                .isEqualTo(ErrorCode.DATA_OFF_THREAD);
    }

    private ZeroDatabase database(SQLiteDataSource source, String namespace) {
        return ZeroDatabase.jdbc(
                namespace, DatabaseKind.SQLITE, source, getClass().getClassLoader());
    }

    private SQLiteDataSource source(String file) {
        return SqliteTestSource.create(directory.resolve(file));
    }

    private String historyStatus(SQLiteDataSource source, String id) throws SQLException {
        try (Connection connection = source.getConnection();
                PreparedStatement statement =
                        connection.prepareStatement(
                                "SELECT status FROM zero_migrations WHERE migration_id = ?")) {
            statement.setString(1, id);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? result.getString(1) : null;
            }
        }
    }

    private boolean tableExists(SQLiteDataSource source, String table) throws SQLException {
        try (Connection connection = source.getConnection();
                PreparedStatement statement =
                        connection.prepareStatement(
                                "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?")) {
            statement.setString(1, table);
            try (ResultSet result = statement.executeQuery()) {
                return result.next();
            }
        }
    }

    private boolean columnExists(SQLiteDataSource source, String table, String column)
            throws SQLException {
        try (Connection connection = source.getConnection();
                PreparedStatement statement =
                        connection.prepareStatement("PRAGMA table_info(" + table + ")")) {
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    if (column.equals(result.getString("name"))) {
                        return true;
                    }
                }
                return false;
            }
        }
    }
}
