package dev.akinova.zero.data.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.akinova.zero.data.database.fixtures.CounterLong;
import dev.akinova.zero.data.database.fixtures.Home;
import dev.akinova.zero.data.database.fixtures.MissingEntity;
import dev.akinova.zero.kernel.data.DataStore;
import dev.akinova.zero.kernel.data.Page;
import dev.akinova.zero.kernel.data.Repository;
import dev.akinova.zero.kernel.data.spi.DataBackendContext;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;

class JdbcStoreTest {

    private static final Logger LOGGER = Logger.getLogger("zero-database-test");
    private static final String APP = "dev.akinova.zero.data.database.fixtures.app";
    private static final String OTHER = "dev.akinova.zero.data.database.fixtures.other";

    @TempDir Path directory;

    @Test
    void pagesStartInsideTheOrderedWindow() {
        ZeroDatabase db = database(source("pages.db"), false);
        try (DataStore store = open(db, false)) {
            db.migrations().scan(APP).run();
            var repository = store.repository(Home.class);
            for (int i = 1; i <= 5; i++) {
                Home entity = new Home("p" + i, "home" + i, i, 1.0, true);
                entity.id("id" + i);
                repository.save(entity);
            }
            var window = repository.query().orderBy("id").offset(2).limit(2);
            assertThat(window.count()).isEqualTo(5);
            assertThat(window.page(0, 2).total()).isEqualTo(2);
            assertThat(window.page(0, 2).content())
                    .extracting(Home::id)
                    .containsExactly("id3", "id4");
            assertThat(window.page(1, 1).content()).extracting(Home::id).containsExactly("id4");
            assertThat(window.page(1, 2).content()).isEmpty();
            assertThat(repository.query().orderBy("id").offset(2).page(1, 2).content())
                    .extracting(Home::id)
                    .containsExactly("id5");
        }
    }

    @Test
    void crudQueriesAndPushdownMatchTheSharedContract() throws Exception {
        SQLiteDataSource source = source("app.db");
        ZeroDatabase database = database(source, false);
        DataStore store = open(database, false);
        assertThat(database.migrations().scan(APP).run()).isEqualTo(3);

        Repository<Home, String> homes = store.repository(Home.class);
        Home alpha = new Home("p1", "Alpha", 20, 100.5, true);
        alpha.world("world");
        Home beta = new Home("p2", "Beta", 10, 50.0, false);
        Home gamma = new Home("p3", "Gamma", 20, 70.25, true);
        gamma.world("world_nether");
        homes.save(alpha);
        homes.save(beta);
        homes.save(gamma);

        Home loaded = homes.find(alpha.id()).orElseThrow();
        assertThat(loaded.name()).isEqualTo("Alpha");
        assertThat(loaded.level()).isEqualTo(20);
        assertThat(loaded.balance()).isEqualTo(100.5);
        assertThat(loaded.active()).isTrue();
        assertThat(loaded.note()).isNull();
        assertThat(homes.find("missing")).isEmpty();
        assertThat(homes.findAll()).hasSize(3);

        assertThat(
                        homes.query()
                                .where("level")
                                .gte(10)
                                .and("active")
                                .eq(true)
                                .orderBy("level")
                                .orderByDesc("name")
                                .list())
                .extracting(Home::name)
                .containsExactly("Gamma", "Alpha");
        assertThat(homes.query().where("world").isNull().list())
                .extracting(Home::name)
                .containsExactly("Beta");
        assertThat(homes.query().where("world").isNotNull().list())
                .extracting(Home::name)
                .containsExactlyInAnyOrder("Alpha", "Gamma");
        assertThat(homes.query().where("world").ne("world").list())
                .extracting(Home::name)
                .containsExactlyInAnyOrder("Beta", "Gamma");
        assertThat(homes.query().where("name").like("a%").list())
                .extracting(Home::name)
                .containsExactly("Alpha");
        assertThat(homes.query().where("name").like("_eta").list())
                .extracting(Home::name)
                .containsExactly("Beta");
        assertThat(homes.query().where("name").in(List.of("Alpha", "Gamma")).orderBy("name").list())
                .extracting(Home::name)
                .containsExactly("Alpha", "Gamma");
        assertThat(homes.query().where("level").gt(10).count()).isEqualTo(2);
        assertThat(
                        homes.query()
                                .where("level")
                                .lte(20)
                                .orderBy("level")
                                .orderBy("name")
                                .offset(1)
                                .limit(1)
                                .list())
                .extracting(Home::name)
                .containsExactly("Alpha");
        assertThat(homes.query().where("level").gte(10).limit(1).exists()).isTrue();
        assertThat(homes.query().where("level").gte(10).offset(99).exists()).isTrue();
        assertThat(homes.query().where("level").gte(10).count()).isEqualTo(3);
        assertThat(homes.query().orderBy("level").first())
                .get()
                .extracting(Home::level)
                .isEqualTo(10);

        Page<Home> page = homes.query().orderBy("name").offset(1).page(0, 1);
        assertThat(page.total()).isEqualTo(2);
        assertThat(page.content()).extracting(Home::name).containsExactly("Beta");
        assertThat(homes.page(0, 2).total()).isEqualTo(3);

        Home replacement = new Home("p1", "Alpha2", 25, 1.0, false);
        replacement.id(alpha.id());
        homes.save(replacement);
        assertThat(homes.find(alpha.id()).orElseThrow().name()).isEqualTo("Alpha2");
        assertThat(homes.count()).isEqualTo(3);

        Home duplicate = new Home("p9", "Beta", 1, 1.0, false);
        assertThatThrownBy(() -> homes.save(duplicate))
                .isInstanceOf(ZeroException.class)
                .extracting(failure -> ((ZeroException) failure).code())
                .isEqualTo(ErrorCode.DATA_CONSTRAINT_VIOLATION);

        assertThatThrownBy(() -> homes.query().where("missing").eq("x").list())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("unknown column");
        assertThat(homes.query().where("name").like("a%").delete()).isEqualTo(1);
        assertThat(homes.delete(beta.id())).isTrue();
        assertThat(homes.delete(beta.id())).isFalse();
        assertThat(homes.count()).isEqualTo(1);

        Repository<MissingEntity, String> missing = store.repository(MissingEntity.class);
        assertThatThrownBy(missing::count)
                .isInstanceOf(ZeroException.class)
                .extracting(failure -> ((ZeroException) failure).code())
                .isEqualTo(ErrorCode.DATABASE_SCHEMA_MISMATCH);

        store.close();
        store.close();
        try (var connection = source.getConnection()) {
            assertThat(connection).isNotNull();
        }
        assertThatThrownBy(() -> homes.find(alpha.id()))
                .isInstanceOf(ZeroException.class)
                .extracting(failure -> ((ZeroException) failure).code())
                .isEqualTo(ErrorCode.LIFECYCLE_CLOSED);
    }

    @Test
    void longIdsTransactionsAndReopenPersist() {
        SQLiteDataSource source = source("tx.db");
        ZeroDatabase database = database(source, false);
        DataStore store = open(database, false);
        database.migrations().scan(APP).run();
        Repository<CounterLong, Long> counters = store.repository(CounterLong.class);

        CounterLong first = counters.save(new CounterLong("first"));
        assertThat(first.id()).isEqualTo(1L);
        try (DataStore.Transaction transaction = store.transaction()) {
            counters.save(new CounterLong("rolled-back"));
            assertThatThrownBy(store::transaction)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("nested");
            transaction.rollback();
        }
        assertThat(counters.count()).isEqualTo(1);
        try (DataStore.Transaction transaction = store.transaction()) {
            counters.save(new CounterLong("committed"));
            transaction.commit();
            assertThatThrownBy(transaction::commit)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("finished");
        }
        try (DataStore.Transaction transaction = store.transaction()) {
            counters.save(new CounterLong("implicit-rollback"));
        }
        assertThat(counters.query().orderBy("id").list())
                .extracting(CounterLong::label)
                .containsExactly("first", "committed");
        store.close();

        DataStore reopened = open(database(newSource("tx.db"), false), false);
        assertThat(
                        reopened.repository(CounterLong.class)
                                .query()
                                .where("label")
                                .eq("committed")
                                .first())
                .get()
                .extracting(CounterLong::label)
                .isEqualTo("committed");
        reopened.close();

        ZeroDatabase guardedDatabase = database(newSource("guard.db"), true);
        DataStore guardSource = open(guardedDatabase, true);
        assertThatThrownBy(() -> guardedDatabase.migrations().scan(APP).run())
                .isInstanceOf(ZeroException.class)
                .extracting(failure -> ((ZeroException) failure).code())
                .isEqualTo(ErrorCode.DATA_OFF_THREAD);
        Repository<CounterLong, Long> guarded = guardSource.repository(CounterLong.class);
        assertThatThrownBy(guarded::count)
                .isInstanceOf(ZeroException.class)
                .extracting(failure -> ((ZeroException) failure).code())
                .isEqualTo(ErrorCode.DATA_OFF_THREAD);
        assertThatThrownBy(guardSource::transaction)
                .isInstanceOf(ZeroException.class)
                .extracting(failure -> ((ZeroException) failure).code())
                .isEqualTo(ErrorCode.DATA_OFF_THREAD);

        SQLiteDataSource closeSource = source("close.db");
        ZeroDatabase closeDatabase = database(closeSource, false);
        DataStore closing = open(closeDatabase, false);
        closeDatabase.migrations().scan(APP).run();
        Repository<CounterLong, Long> closingCounters = closing.repository(CounterLong.class);
        closingCounters.save(new CounterLong("open-transaction"));
        DataStore.Transaction open = closing.transaction();
        closingCounters.save(new CounterLong("uncommitted"));
        closing.close();
        open.close();
        DataStore afterClose = open(database(closeSource, false), false);
        assertThat(afterClose.repository(CounterLong.class).query().orderBy("label").list())
                .extracting(CounterLong::label)
                .containsExactly("open-transaction");
        afterClose.close();
    }

    @Test
    void transactionIsBoundToItsOpeningThread() throws Exception {
        SQLiteDataSource source = source("thread.db");
        ZeroDatabase database = database(source, false);
        DataStore store = open(database, false);
        database.migrations().scan(APP).run();
        Repository<CounterLong, Long> counters = store.repository(CounterLong.class);
        counters.save(new CounterLong("seed"));
        DataStore.Transaction transaction = store.transaction();
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Throwable failure =
                    executor.submit(
                                    () -> {
                                        try {
                                            counters.count();
                                            return null;
                                        } catch (Throwable thrown) {
                                            return thrown;
                                        }
                                    })
                            .get();
            assertThat(failure)
                    .isInstanceOf(ZeroException.class)
                    .extracting(error -> ((ZeroException) error).code())
                    .isEqualTo(ErrorCode.DATABASE_FAILED);
        } finally {
            transaction.rollback();
            executor.shutdownNow();
            store.close();
        }
    }

    private ZeroDatabase database(SQLiteDataSource source, boolean serverThread) {
        return ZeroDatabase.jdbc(
                "test_plugin", DatabaseKind.SQLITE, source, getClass().getClassLoader());
    }

    private DataStore open(ZeroDatabase database, boolean serverThread) {
        DataBackendContext context =
                new DataBackendContext(
                        directory, LOGGER, Duration.ofSeconds(2), () -> serverThread);
        return database.open(context);
    }

    private SQLiteDataSource source(String file) {
        return newSource(file);
    }

    private SQLiteDataSource newSource(String file) {
        return SqliteTestSource.create(directory.resolve(file));
    }
}
