package dev.akinova.zero.data.database.internal;

import dev.akinova.zero.data.database.DatabaseKind;
import dev.akinova.zero.kernel.data.DataStore;
import dev.akinova.zero.kernel.data.Entity;
import dev.akinova.zero.kernel.data.Repository;
import dev.akinova.zero.kernel.data.spi.DataBackendContext;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import javax.sql.DataSource;

/**
 * JDBC data store: one repository per entity, explicit transactions bound to the opening thread,
 * and no implicit schema management. The DataSource belongs to the introducing plugin and is never
 * closed by this store.
 */
public final class JdbcStore implements DataStore {

    private final DataBackendContext context;
    private final DataSource dataSource;
    private final JdbcDialect dialect;
    private final Object lock = new Object();
    private final Map<Class<?>, JdbcRepository<?, ?>> repositories = new LinkedHashMap<>();
    private final Map<String, Class<?>> tables = new LinkedHashMap<>();
    private volatile JdbcTransaction activeTransaction;
    private volatile boolean closed;

    public JdbcStore(DataBackendContext context, DataSource dataSource, DatabaseKind database) {
        this.context = Objects.requireNonNull(context, "context");
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
        Objects.requireNonNull(database, "database");
        this.dialect = JdbcDialect.of(database);
    }

    DataBackendContext context() {
        return context;
    }

    DataSource dataSource() {
        return dataSource;
    }

    JdbcDialect dialect() {
        return dialect;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends Entity<ID>, ID> Repository<T, ID> repository(Class<T> type) {
        Objects.requireNonNull(type, "type");
        JdbcRepository<?, ?> existing = repositories.get(type);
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
            SqlEntity<T, ID> entity = SqlEntity.of(type);
            if (tables.putIfAbsent(entity.table(), type) != null) {
                throw new ZeroException(
                        ErrorCode.DATA_INVALID_TABLE,
                        "duplicate table '" + entity.table() + "' for " + type.getName());
            }
            JdbcRepository<T, ID> created =
                    new JdbcRepository<>(this, entity, new SqlQueryCompiler(entity, dialect));
            repositories.put(type, created);
            return created;
        }
    }

    void checkThread(String operation) {
        context.requireOffServerThread(operation);
    }

    void ensureOpen() {
        if (closed) {
            throw new ZeroException(ErrorCode.LIFECYCLE_CLOSED, "the database store is closed");
        }
    }

    @Override
    public Transaction transaction() {
        context.requireOffServerThread("Opening a database transaction");
        synchronized (lock) {
            ensureOpen();
            if (activeTransaction != null) {
                throw new IllegalStateException("transactions cannot be nested");
            }
            Connection connection;
            try {
                connection = dataSource.getConnection();
                connection.setAutoCommit(false);
            } catch (SQLException failure) {
                throw SqlErrors.failure("Opening a database transaction", failure);
            }
            JdbcTransaction transaction = new JdbcTransaction(this, connection);
            activeTransaction = transaction;
            return transaction;
        }
    }

    <R> R withConnection(String operation, SqlWork<R> work) {
        JdbcTransaction transaction = activeTransaction;
        if (transaction != null) {
            if (!transaction.ownedByCurrentThread()) {
                throw new ZeroException(
                        ErrorCode.DATABASE_FAILED,
                        "a database transaction is active on another thread; transactions are"
                                + " bound to the thread that opened them");
            }
            return transaction.apply(operation, work);
        }
        try (Connection connection = dataSource.getConnection()) {
            return work.apply(connection);
        } catch (SQLException failure) {
            throw SqlErrors.failure(operation, failure);
        }
    }

    void ended(JdbcTransaction transaction) {
        synchronized (lock) {
            if (activeTransaction == transaction) {
                activeTransaction = null;
            }
        }
    }

    @Override
    public void flush() {
        ensureOpen();
        // Every statement autocommits outside a transaction; a transaction is durable only at
        // commit. There is no deferred writer to drain.
    }

    @Override
    public void close() {
        JdbcTransaction open;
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
        tables.clear();
    }

    @FunctionalInterface
    interface SqlWork<R> {
        R apply(Connection connection) throws SQLException;
    }
}
