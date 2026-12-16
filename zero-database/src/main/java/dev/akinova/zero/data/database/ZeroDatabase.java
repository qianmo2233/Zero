package dev.akinova.zero.data.database;

import dev.akinova.zero.data.database.internal.JdbcMigrationRunner;
import dev.akinova.zero.data.database.internal.JdbcStore;
import dev.akinova.zero.kernel.data.DataStore;
import dev.akinova.zero.kernel.data.spi.DataBackend;
import dev.akinova.zero.kernel.data.spi.DataBackendContext;
import java.util.Objects;
import java.util.regex.Pattern;
import javax.sql.DataSource;

/**
 * Optional JDBC storage backend for MySQL, PostgreSQL and SQLite. Pass one instance to {@code
 * ZeroBuilder.dataBackend(...)}; the plugin supplies the JDBC driver and the {@link DataSource}
 * (including its connection pool). This class never loads a driver, parses a JDBC URL or closes the
 * caller's data source.
 *
 * <p>Schema is never derived from entity classes. Create tables and columns with explicit
 * migrations through {@link #migrations()}, or with an external migration tool; the entity
 * annotations only describe the runtime mapping. Migrations created for one database kind are
 * ignored by another kind and must use that product's native SQL.
 *
 * <p>Audience: plugin authors using MySQL, PostgreSQL or SQLite.
 *
 * <p>Lifecycle: one instance is passed to one {@code ZeroBuilder}. The store is opened on the first
 * data access and closed with Zero. Use {@link #jdbc(String, DatabaseKind, DataSource,
 * ClassLoader)} when the plugin's class loader is not the thread context class loader, so package
 * scans can see migration classes.
 *
 * <p>Thread affinity: creation is caller-safe. Database reads, writes, transactions and migrations
 * reject the server main thread with {@code ZERO-3107}.
 *
 * <p>API status: experimental
 *
 * @since 0.10.0
 */
public final class ZeroDatabase implements DataBackend {

    private static final Pattern NAMESPACE = Pattern.compile("[a-z0-9_]{1,96}");

    private final String namespace;
    private final DatabaseKind database;
    private final DataSource dataSource;
    private final ClassLoader classLoader;
    private final JdbcMigrationRunner runner;
    private final MigrationManager migrations;
    private volatile DataBackendContext context;

    private ZeroDatabase(
            String namespace,
            DatabaseKind database,
            DataSource dataSource,
            ClassLoader classLoader) {
        if (!NAMESPACE.matcher(namespace).matches()) {
            throw new IllegalArgumentException(
                    "The migration namespace must match [a-z0-9_]{1,96}: " + namespace);
        }
        if (database == null || !database.isSql()) {
            throw new IllegalArgumentException(
                    "ZeroDatabase.jdbc supports MYSQL, POSTGRESQL or SQLITE");
        }
        this.namespace = namespace;
        this.database = database;
        this.dataSource = dataSource;
        this.classLoader = classLoader;
        this.runner =
                new JdbcMigrationRunner(
                        namespace, database, dataSource, classLoader, () -> context);
        this.migrations = new MigrationManager(runner);
    }

    /**
     * Creates a JDBC backend using the thread context class loader for migration package scans.
     *
     * @param namespace a stable lowercase identifier that scopes migration history for this plugin
     * @param database the SQL product
     * @param dataSource the caller-owned data source
     * @return the backend
     */
    public static ZeroDatabase jdbc(
            String namespace, DatabaseKind database, DataSource dataSource) {
        Objects.requireNonNull(namespace, "namespace");
        Objects.requireNonNull(database, "database");
        Objects.requireNonNull(dataSource, "dataSource");
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        if (loader == null) {
            loader = ZeroDatabase.class.getClassLoader();
        }
        return new ZeroDatabase(namespace, database, dataSource, loader);
    }

    /**
     * Creates a JDBC backend with an explicit class loader for migration discovery.
     *
     * @param namespace a stable lowercase identifier that scopes migration history for this plugin
     * @param database the SQL product
     * @param dataSource the caller-owned data source
     * @param classLoader the plugin class loader that can see its migration classes
     * @return the backend
     */
    public static ZeroDatabase jdbc(
            String namespace,
            DatabaseKind database,
            DataSource dataSource,
            ClassLoader classLoader) {
        Objects.requireNonNull(namespace, "namespace");
        Objects.requireNonNull(database, "database");
        Objects.requireNonNull(dataSource, "dataSource");
        Objects.requireNonNull(classLoader, "classLoader");
        return new ZeroDatabase(namespace, database, dataSource, classLoader);
    }

    /** The explicit migration manager for this database. */
    public MigrationManager migrations() {
        return migrations;
    }

    @Override
    public void attach(DataBackendContext context) {
        this.context = Objects.requireNonNull(context, "context");
    }

    @Override
    public DataStore open(DataBackendContext context) {
        this.context = Objects.requireNonNull(context, "context");
        return new JdbcStore(context, dataSource, database);
    }

    @Override
    public String toString() {
        return "ZeroDatabase[" + database + ", namespace=" + namespace + "]";
    }
}
