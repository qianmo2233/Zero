package dev.akinova.zero.data.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import dev.akinova.zero.data.database.fixtures.Home;
import dev.akinova.zero.kernel.data.Column;
import dev.akinova.zero.kernel.data.DataStore;
import dev.akinova.zero.kernel.data.Entity;
import dev.akinova.zero.kernel.data.Repository;
import dev.akinova.zero.kernel.data.Table;
import dev.akinova.zero.kernel.data.spi.DataBackendContext;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;

class MongoBackendTest {

    private static final Logger LOGGER = Logger.getLogger("zero-mongo-backend-test");
    private static final String DUPLICATE =
            "dev.akinova.zero.data.database.fixtures.mongo.duplicate";
    private static final String MISMATCH = "dev.akinova.zero.data.database.fixtures.mongomismatch";

    @TempDir Path directory;

    @Test
    void factoryValidatesAndOpensWithoutContactingTheServer() {
        try (MongoClient client = MongoClients.create("mongodb://127.0.0.1:1")) {
            assertThatThrownBy(() -> MongoZeroDatabase.mongo("Bad", client, "db"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("namespace");
            assertThatThrownBy(() -> MongoZeroDatabase.mongo("valid_namespace", client, " "))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("database name");

            ZeroDatabase sql = sqlDatabase();
            assertThatThrownBy(() -> ZeroDatabase.jdbc("Bad", DatabaseKind.SQLITE, sqlSource()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("namespace");
            assertThatThrownBy(
                            () ->
                                    ZeroDatabase.jdbc(
                                            "valid_namespace", DatabaseKind.MONGODB, sqlSource()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("MYSQL");

            MongoZeroDatabase database =
                    MongoZeroDatabase.mongo(
                            "mongo_plugin", client, "test_db", getClass().getClassLoader());
            assertThat(database.toString()).contains("test_db").contains("mongo_plugin");
            assertThat(sql.toString()).contains("SQLITE").contains("test_plugin");
            assertThat(database.migrations()).isNotNull();
            assertThat(database.migrations().scan("valid.packages"))
                    .isSameAs(database.migrations());
            assertThatThrownBy(() -> database.migrations().scan("bad prefix"))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> sql.migrations().scan("bad prefix"))
                    .isInstanceOf(IllegalArgumentException.class);

            DataBackendContext context =
                    new DataBackendContext(directory, LOGGER, Duration.ofSeconds(2), () -> false);
            DataStore store = database.open(context);
            Repository<Home, String> homes = store.repository(Home.class);
            assertThat(store.repository(Home.class)).isSameAs(homes);
            assertThatThrownBy(() -> store.repository(SecondHome.class))
                    .isInstanceOf(ZeroException.class)
                    .extracting(failure -> ((ZeroException) failure).code())
                    .isEqualTo(ErrorCode.DATA_INVALID_TABLE);
            store.flush();
            store.close();
            store.close();
            assertThatThrownBy(homes::count)
                    .isInstanceOf(ZeroException.class)
                    .extracting(failure -> ((ZeroException) failure).code())
                    .isEqualTo(ErrorCode.LIFECYCLE_CLOSED);

            assertThatThrownBy(() -> database.migrations().scan(DUPLICATE).run())
                    .isInstanceOf(ZeroException.class)
                    .extracting(failure -> ((ZeroException) failure).code())
                    .isEqualTo(ErrorCode.DATABASE_MIGRATION_FAILED);
            assertThatThrownBy(() -> database.migrations().scan(MISMATCH).run())
                    .isInstanceOf(ZeroException.class)
                    .hasMessageContaining("does not implement MongoMigration");

            MongoZeroDatabase guarded =
                    MongoZeroDatabase.mongo(
                            "guarded_plugin", client, "test_db", getClass().getClassLoader());
            DataStore guardedStore =
                    guarded.open(
                            new DataBackendContext(
                                    directory, LOGGER, Duration.ofSeconds(2), () -> true));
            try {
                assertThatThrownBy(() -> guarded.migrations().scan("valid.packages").run())
                        .isInstanceOf(ZeroException.class)
                        .extracting(failure -> ((ZeroException) failure).code())
                        .isEqualTo(ErrorCode.DATA_OFF_THREAD);
            } finally {
                guardedStore.close();
            }
        }
    }

    private ZeroDatabase sqlDatabase() {
        return ZeroDatabase.jdbc(
                "test_plugin", DatabaseKind.SQLITE, sqlSource(), getClass().getClassLoader());
    }

    private SQLiteDataSource sqlSource() {
        return SqliteTestSource.create(directory.resolve("source.db"));
    }

    @Table("homes")
    public static final class SecondHome extends Entity<String> {

        @Column("name")
        private String name;

        public SecondHome() {}
    }
}
