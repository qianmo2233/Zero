package dev.akinova.zero.data.database;

import com.mongodb.client.MongoClient;
import dev.akinova.zero.data.database.internal.MongoMigrationRunner;
import dev.akinova.zero.data.database.internal.MongoStore;
import dev.akinova.zero.kernel.data.DataStore;
import dev.akinova.zero.kernel.data.spi.DataBackend;
import dev.akinova.zero.kernel.data.spi.DataBackendContext;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Optional MongoDB backend. Pass one instance to {@code ZeroBuilder.dataBackend(...)}. The plugin
 * supplies and owns the {@link MongoClient} and the MongoDB driver; Zero Database does not create a
 * client, read a connection string, close the client or bundle the driver.
 *
 * <p>Collections and indexes are created only by explicit migrations. A repository refuses to read
 * or write a collection that a migration has not created, because MongoDB would otherwise create it
 * silently on the first insert. String identifiers are generated UUIDs; long identifiers use the
 * framework-owned {@code zero_counters} collection. Transactions require a replica set or sharded
 * cluster and are rejected on standalone deployments.
 *
 * <p>Audience: plugin authors using MongoDB.
 *
 * <p>Lifecycle: the store is opened on first data access and closed with Zero; the client remains
 * owned by the caller.
 *
 * <p>Thread affinity: database reads, writes, transactions and migrations reject the server main
 * thread with {@code ZERO-3107}.
 *
 * <p>API status: experimental
 *
 * @since 0.10.0
 */
public final class MongoZeroDatabase implements DataBackend {

    private static final Pattern NAMESPACE = Pattern.compile("[a-z0-9_]{1,96}");

    private final String namespace;
    private final MongoClient client;
    private final String databaseName;
    private final ClassLoader classLoader;
    private final MongoMigrationRunner runner;
    private final MongoMigrationManager migrations;
    private volatile DataBackendContext context;

    private MongoZeroDatabase(
            String namespace, MongoClient client, String databaseName, ClassLoader classLoader) {
        if (!NAMESPACE.matcher(namespace).matches()) {
            throw new IllegalArgumentException(
                    "The migration namespace must match [a-z0-9_]{1,96}: " + namespace);
        }
        if (databaseName == null || databaseName.isBlank()) {
            throw new IllegalArgumentException("The MongoDB database name must not be blank");
        }
        this.namespace = namespace;
        this.client = client;
        this.databaseName = databaseName;
        this.classLoader = classLoader;
        this.runner =
                new MongoMigrationRunner(
                        namespace, client, databaseName, classLoader, () -> context);
        this.migrations = new MongoMigrationManager(runner);
    }

    /**
     * Creates a MongoDB backend using the thread context class loader for migration scanning.
     *
     * @param namespace a stable lowercase identifier scoping framework data and migration history
     * @param client the caller-owned MongoDB client
     * @param databaseName the target database
     * @return the backend
     */
    public static MongoZeroDatabase mongo(
            String namespace, MongoClient client, String databaseName) {
        Objects.requireNonNull(namespace, "namespace");
        Objects.requireNonNull(client, "client");
        Objects.requireNonNull(databaseName, "databaseName");
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        if (loader == null) {
            loader = MongoZeroDatabase.class.getClassLoader();
        }
        return new MongoZeroDatabase(namespace, client, databaseName, loader);
    }

    /**
     * Creates a MongoDB backend with an explicit class loader for migration package scans.
     *
     * @param namespace a stable lowercase identifier scoping framework data and migration history
     * @param client the caller-owned MongoDB client
     * @param databaseName the target database
     * @param classLoader the plugin class loader that can see its migration classes
     * @return the backend
     */
    public static MongoZeroDatabase mongo(
            String namespace, MongoClient client, String databaseName, ClassLoader classLoader) {
        Objects.requireNonNull(namespace, "namespace");
        Objects.requireNonNull(client, "client");
        Objects.requireNonNull(databaseName, "databaseName");
        Objects.requireNonNull(classLoader, "classLoader");
        return new MongoZeroDatabase(namespace, client, databaseName, classLoader);
    }

    /** The explicit migration manager for this database. */
    public MongoMigrationManager migrations() {
        return migrations;
    }

    @Override
    public void attach(DataBackendContext context) {
        this.context = Objects.requireNonNull(context, "context");
    }

    @Override
    public DataStore open(DataBackendContext context) {
        this.context = Objects.requireNonNull(context, "context");
        return new MongoStore(context, client, databaseName, namespace);
    }

    @Override
    public String toString() {
        return "MongoZeroDatabase[database=" + databaseName + ", namespace=" + namespace + "]";
    }
}
