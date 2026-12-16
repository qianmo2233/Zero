package dev.akinova.zero.data.database.internal;

import com.mongodb.MongoException;
import com.mongodb.client.ClientSession;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.Filters;
import com.mongodb.connection.ClusterType;
import dev.akinova.zero.kernel.data.DataStore;
import dev.akinova.zero.kernel.data.Entity;
import dev.akinova.zero.kernel.data.Repository;
import dev.akinova.zero.kernel.data.spi.DataBackendContext;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.bson.Document;

/** MongoDB data store with thread-bound sessions, explicit collections and no implicit schema. */
public final class MongoStore implements DataStore {

    private final DataBackendContext context;
    private final MongoClient client;
    private final MongoDatabase database;
    private final String namespace;
    private final Object lock = new Object();
    private final Map<Class<?>, MongoRepository<?, ?>> repositories = new LinkedHashMap<>();
    private final Map<String, Class<?>> collections = new LinkedHashMap<>();
    private final Set<String> verifiedCollections = new HashSet<>();
    private final Set<String> internalCollections = new HashSet<>();
    private volatile MongoTransaction activeTransaction;
    private volatile boolean closed;

    public MongoStore(
            DataBackendContext context, MongoClient client, String databaseName, String namespace) {
        this.context = Objects.requireNonNull(context, "context");
        this.client = Objects.requireNonNull(client, "client");
        this.database = client.getDatabase(Objects.requireNonNull(databaseName, "databaseName"));
        this.namespace = Objects.requireNonNull(namespace, "namespace");
    }

    DataBackendContext context() {
        return context;
    }

    MongoDatabase database() {
        return database;
    }

    String namespace() {
        return namespace;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends Entity<ID>, ID> Repository<T, ID> repository(Class<T> type) {
        Objects.requireNonNull(type, "type");
        MongoRepository<?, ?> existing = repositories.get(type);
        if (existing != null) {
            ensureOpen();
            return (Repository<T, ID>) existing;
        }
        synchronized (lock) {
            ensureOpen();
            existing = repositories.get(type);
            if (existing != null) {
                return (Repository<T, ID>) existing;
            }
            MongoEntity<T, ID> entity = MongoEntity.of(type);
            if (collections.putIfAbsent(entity.collection(), type) != null) {
                throw new ZeroException(
                        ErrorCode.DATA_INVALID_TABLE,
                        "duplicate collection '" + entity.collection() + "' for " + type.getName());
            }
            MongoRepository<T, ID> created =
                    new MongoRepository<>(this, entity, new MongoQueryCompiler(entity));
            repositories.put(type, created);
            return created;
        }
    }

    void ensureOpen() {
        if (closed) {
            throw new ZeroException(ErrorCode.LIFECYCLE_CLOSED, "the database store is closed");
        }
    }

    void checkThread(String operation) {
        context.requireOffServerThread(operation);
    }

    /**
     * Verifies that a migration-created collection exists. A missing collection is never created by
     * a repository operation, because MongoDB would otherwise create it on the first insert.
     */
    void ensureCollection(String collection) {
        synchronized (lock) {
            if (verifiedCollections.contains(collection)) {
                return;
            }
        }
        Document found;
        try {
            found = database.listCollections().filter(Filters.eq("name", collection)).first();
        } catch (MongoException failure) {
            throw MongoErrors.failure("Inspecting collection '" + collection + "'", failure);
        }
        if (found == null) {
            throw new ZeroException(
                    ErrorCode.DATABASE_SCHEMA_MISMATCH,
                    "collection '"
                            + collection
                            + "' does not exist; create it with an explicit migration");
        }
        synchronized (lock) {
            verifiedCollections.add(collection);
        }
    }

    /** Creates framework-owned scratch collections; entity collections are never created here. */
    MongoCollection<Document> internalCollection(String name) {
        synchronized (lock) {
            if (internalCollections.contains(name)) {
                return database.getCollection(name);
            }
        }
        try {
            database.createCollection(name);
        } catch (MongoException failure) {
            if (failure.getCode() != 48) {
                throw MongoErrors.failure("Creating internal collection '" + name + "'", failure);
            }
        }
        synchronized (lock) {
            internalCollections.add(name);
        }
        return database.getCollection(name);
    }

    ClientSession sessionForOperation() {
        MongoTransaction transaction = activeTransaction;
        if (transaction == null) {
            return null;
        }
        if (!transaction.ownedByCurrentThread()) {
            throw new ZeroException(
                    ErrorCode.DATABASE_FAILED,
                    "a MongoDB transaction is active on another thread; transactions are bound to"
                            + " the thread that opened them");
        }
        return transaction.session();
    }

    @Override
    public Transaction transaction() {
        context.requireOffServerThread("Opening a MongoDB transaction");
        synchronized (lock) {
            ensureOpen();
            if (activeTransaction != null) {
                throw new IllegalStateException("transactions cannot be nested");
            }
            ClusterType type = client.getClusterDescription().getType();
            if (type == ClusterType.STANDALONE) {
                throw unsupportedTransactions();
            }
            if (type == ClusterType.UNKNOWN) {
                verifyTransactionDeployment();
            }
            ClientSession session = null;
            try {
                session = client.startSession();
                session.startTransaction();
            } catch (MongoException failure) {
                if (failure.getCode() == 20) {
                    throw MongoErrors.transactionUnsupported(failure);
                }
                if (session != null) {
                    session.close();
                }
                throw MongoErrors.failure("Opening a MongoDB transaction", failure);
            }
            MongoTransaction transaction = new MongoTransaction(this, session);
            activeTransaction = transaction;
            return transaction;
        }
    }

    private void verifyTransactionDeployment() {
        Document hello;
        try {
            hello = database.runCommand(new Document("hello", 1));
        } catch (MongoException failure) {
            throw MongoErrors.failure("Inspecting the MongoDB deployment", failure);
        }
        boolean replicaSet = hello.containsKey("setName");
        boolean sharded = "isdbgrid".equals(hello.getString("msg"));
        if (!replicaSet && !sharded) {
            throw unsupportedTransactions();
        }
    }

    private static ZeroException unsupportedTransactions() {
        return new ZeroException(
                ErrorCode.DATABASE_TRANSACTION_UNSUPPORTED,
                "MongoDB transactions require a replica set or sharded cluster; this deployment"
                        + " does not support them");
    }

    void ended(MongoTransaction transaction) {
        synchronized (lock) {
            if (activeTransaction == transaction) {
                activeTransaction = null;
            }
        }
    }

    @Override
    public void flush() {
        ensureOpen();
        // Every write is acknowledged according to the client's write concern; transactions
        // become durable only at commit.
    }

    @Override
    public void close() {
        MongoTransaction open;
        synchronized (lock) {
            if (closed) {
                return;
            }
            closed = true;
            open = activeTransaction;
            activeTransaction = null;
        }
        if (open != null) {
            open.abortForClose();
        }
        repositories.clear();
        collections.clear();
        verifiedCollections.clear();
        internalCollections.clear();
    }
}
