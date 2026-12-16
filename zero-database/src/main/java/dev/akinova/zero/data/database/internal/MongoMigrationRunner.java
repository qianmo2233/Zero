package dev.akinova.zero.data.database.internal;

import com.mongodb.MongoException;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Sorts;
import com.mongodb.client.model.Updates;
import dev.akinova.zero.data.database.DatabaseKind;
import dev.akinova.zero.data.database.Migration;
import dev.akinova.zero.data.database.MongoMigration;
import dev.akinova.zero.kernel.data.spi.DataBackendContext;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.bson.Document;
import org.bson.conversions.Bson;

/** Applies explicitly scanned MongoDB migrations with an atomic history claim. */
public final class MongoMigrationRunner {

    private static final long WAIT_NANOS = TimeUnit.SECONDS.toNanos(30);
    private static final long POLL_MILLIS = 100;
    private static final String TARGET = DatabaseKind.MONGODB.name();
    private static final String HISTORY = "zero_migrations";
    private static final String APPLIED = "APPLIED";
    private static final String RUNNING = "RUNNING";
    private static final String FAILED = "FAILED";
    private static final String REVERTING = "REVERTING";
    private static final String REVERT_FAILED = "REVERT_FAILED";

    private final String namespace;
    private final MongoDatabase database;
    private final ClassLoader classLoader;
    private final Supplier<DataBackendContext> context;
    private final Object historyLock = new Object();
    private boolean historyReady;

    public MongoMigrationRunner(
            String namespace,
            MongoClient client,
            String databaseName,
            ClassLoader classLoader,
            Supplier<DataBackendContext> context) {
        this.namespace = Objects.requireNonNull(namespace, "namespace");
        Objects.requireNonNull(client, "client");
        this.database = client.getDatabase(Objects.requireNonNull(databaseName, "databaseName"));
        this.classLoader = Objects.requireNonNull(classLoader, "classLoader");
        this.context = Objects.requireNonNull(context, "context");
    }

    public int run(List<String> packagePrefixes) {
        guard("Running database migrations");
        List<Registered> registered = registered(packagePrefixes);
        try {
            MongoCollection<Document> history = history();
            List<HistoryRow> rows = settle(history);
            validatePrefix(registered, rows);
            int applied = 0;
            int index = rows.size();
            while (index < registered.size()) {
                Registered migration = registered.get(index);
                if (claim(history, migration.id(), RUNNING)) {
                    apply(history, migration);
                    applied++;
                    index++;
                    continue;
                }
                rows = settle(history);
                validatePrefix(registered, rows);
                if (rows.size() > index
                        && rows.get(index).id().equals(migration.id())
                        && APPLIED.equals(rows.get(index).status())) {
                    index = rows.size();
                }
            }
            return applied;
        } catch (MongoException failure) {
            throw MongoErrors.failure("Running MongoDB migrations", failure);
        }
    }

    public boolean revertLast(List<String> packagePrefixes) {
        guard("Reverting a database migration");
        List<Registered> registered = registered(packagePrefixes);
        try {
            MongoCollection<Document> history = history();
            List<HistoryRow> rows = settle(history);
            validatePrefix(registered, rows);
            if (rows.isEmpty()) {
                return false;
            }
            HistoryRow last = rows.get(rows.size() - 1);
            Registered migration = registered.get(rows.size() - 1);
            Bson claim =
                    Filters.and(
                            Filters.eq("_id", key(migration.id())), Filters.eq("status", APPLIED));
            long modified =
                    history.updateOne(
                                    claim,
                                    Updates.combine(
                                            Updates.set("status", REVERTING),
                                            Updates.set("updated_at", System.currentTimeMillis())))
                            .getModifiedCount();
            if (modified != 1) {
                List<HistoryRow> current = settle(history);
                validatePrefix(registered, current);
                return current.size() < rows.size() && current.size() == rows.size() - 1;
            }
            revert(history, migration);
            return true;
        } catch (MongoException failure) {
            throw MongoErrors.failure("Reverting a MongoDB migration", failure);
        }
    }

    private void apply(MongoCollection<Document> history, Registered migration) {
        try {
            migration.migration().up(new MongoMigrationContextImpl(database));
            setStatus(history, migration.id(), APPLIED, RUNNING);
        } catch (RuntimeException failure) {
            markFailure(history, migration.id(), RUNNING, FAILED);
            throw failure(migration.id(), "apply", failure);
        }
    }

    private void revert(MongoCollection<Document> history, Registered migration) {
        try {
            migration.migration().down(new MongoMigrationContextImpl(database));
            Bson filter =
                    Filters.and(
                            Filters.eq("_id", key(migration.id())),
                            Filters.eq("status", REVERTING));
            if (history.deleteOne(filter).getDeletedCount() != 1) {
                throw new IllegalStateException("migration history was changed concurrently");
            }
        } catch (RuntimeException failure) {
            markFailure(history, migration.id(), REVERTING, REVERT_FAILED);
            throw failure(migration.id(), "revert", failure);
        }
    }

    private void markFailure(
            MongoCollection<Document> history, String id, String expected, String newStatus) {
        try {
            setStatus(history, id, newStatus, expected);
        } catch (RuntimeException markFailure) {
            DataBackendContext current = context.get();
            if (current != null) {
                current.logger()
                        .warning("A failed MongoDB migration could not be marked " + newStatus);
            }
        }
    }

    private void setStatus(
            MongoCollection<Document> history, String id, String newStatus, String expected) {
        Bson filter = Filters.and(Filters.eq("_id", key(id)), Filters.eq("status", expected));
        long modified =
                history.updateOne(
                                filter,
                                Updates.combine(
                                        Updates.set("status", newStatus),
                                        Updates.set("updated_at", System.currentTimeMillis())))
                        .getModifiedCount();
        if (modified != 1) {
            throw new IllegalStateException(
                    "migration '"
                            + id
                            + "' history changed concurrently while marking "
                            + newStatus);
        }
    }

    private boolean claim(MongoCollection<Document> history, String id, String status) {
        Document document =
                new Document("_id", key(id))
                        .append("namespace", namespace)
                        .append("target", TARGET)
                        .append("migration_id", id)
                        .append("status", status)
                        .append("updated_at", System.currentTimeMillis());
        try {
            history.insertOne(document);
            return true;
        } catch (MongoException failure) {
            if (MongoErrors.isDuplicate(failure)) {
                return false;
            }
            throw failure;
        }
    }

    private List<HistoryRow> settle(MongoCollection<Document> history) {
        long deadline = System.nanoTime() + WAIT_NANOS;
        while (true) {
            List<HistoryRow> rows = history(history);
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
                                + "; repair the collections and migration history before continuing");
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

    private List<HistoryRow> history(MongoCollection<Document> history) {
        List<HistoryRow> rows = new ArrayList<>();
        for (Document document :
                history.find(Filters.eq("namespace", namespace))
                        .sort(Sorts.ascending("migration_id"))) {
            rows.add(
                    new HistoryRow(
                            document.getString("migration_id"), document.getString("status")));
        }
        return rows;
    }

    private MongoCollection<Document> history() {
        synchronized (historyLock) {
            if (!historyReady) {
                try {
                    database.createCollection(HISTORY);
                } catch (MongoException failure) {
                    if (failure.getCode() != 48) {
                        throw MongoErrors.failure("Creating migration history collection", failure);
                    }
                }
                historyReady = true;
            }
        }
        return database.getCollection(HISTORY);
    }

    private List<Registered> registered(List<String> prefixes) {
        List<Class<?>> classes =
                MigrationScanner.scan(
                        classLoader, prefixes, DatabaseKind.MONGODB, MongoMigration.class);
        Map<String, Registered> byId = new TreeMap<>();
        for (Class<?> type : classes) {
            String id = type.getAnnotation(Migration.class).value();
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

    private static MongoMigration instantiate(Class<?> type) {
        try {
            Constructor<?> constructor = type.getDeclaredConstructor();
            return (MongoMigration) constructor.newInstance();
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

    private String key(String id) {
        return namespace + "\u0000" + TARGET + "\u0000" + id;
    }

    private void guard(String operation) {
        DataBackendContext current = context.get();
        if (current != null) {
            current.requireOffServerThread(operation);
        }
    }

    private static ZeroException failure(String id, String phase, Throwable cause) {
        return new ZeroException(
                ErrorCode.DATABASE_MIGRATION_FAILED,
                "migration '"
                        + id
                        + "' "
                        + phase
                        + " failed; repair the collections and migration history before continuing",
                cause);
    }

    private record Registered(String id, Class<?> type, MongoMigration migration) {}

    private record HistoryRow(String id, String status) {}
}
