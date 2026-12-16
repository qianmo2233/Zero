package dev.akinova.zero.data.database.internal;

import dev.akinova.zero.kernel.data.DataStore;
import java.sql.Connection;
import java.sql.SQLException;

/** A JDBC transaction whose connection is visible only to the opening thread. */
final class JdbcTransaction implements DataStore.Transaction {

    private enum State {
        ACTIVE,
        COMMITTED,
        ROLLED_BACK
    }

    private final JdbcStore store;
    private final Connection connection;
    private final Thread owner;
    private State state = State.ACTIVE;

    JdbcTransaction(JdbcStore store, Connection connection) {
        this.store = store;
        this.connection = connection;
        this.owner = Thread.currentThread();
    }

    boolean ownedByCurrentThread() {
        return owner == Thread.currentThread();
    }

    <R> R apply(String operation, JdbcStore.SqlWork<R> work) {
        requireActive();
        if (!ownedByCurrentThread()) {
            throw new IllegalStateException(
                    "the transaction is bound to the thread that opened it");
        }
        try {
            return work.apply(connection);
        } catch (SQLException failure) {
            throw SqlErrors.failure(operation, failure);
        }
    }

    @Override
    public synchronized void commit() {
        requireActive();
        if (!ownedByCurrentThread()) {
            throw new IllegalStateException(
                    "the transaction is bound to the thread that opened it");
        }
        try {
            connection.commit();
            state = State.COMMITTED;
        } catch (SQLException failure) {
            try {
                connection.rollback();
            } catch (SQLException rollbackFailure) {
                failure.addSuppressed(rollbackFailure);
            }
            state = State.ROLLED_BACK;
            throw SqlErrors.failure("Committing a database transaction", failure);
        } finally {
            closeConnection();
            store.ended(this);
        }
    }

    @Override
    public synchronized void rollback() {
        requireActive();
        if (!ownedByCurrentThread()) {
            throw new IllegalStateException(
                    "the transaction is bound to the thread that opened it");
        }
        try {
            connection.rollback();
            state = State.ROLLED_BACK;
        } catch (SQLException failure) {
            state = State.ROLLED_BACK;
            throw SqlErrors.failure("Rolling back a database transaction", failure);
        } finally {
            closeConnection();
            store.ended(this);
        }
    }

    @Override
    public synchronized void close() {
        if (state != State.ACTIVE) {
            return;
        }
        if (!ownedByCurrentThread()) {
            throw new IllegalStateException(
                    "the transaction is bound to the thread that opened it");
        }
        try {
            connection.rollback();
        } catch (SQLException failure) {
            throw SqlErrors.failure("Rolling back a database transaction", failure);
        } finally {
            state = State.ROLLED_BACK;
            closeConnection();
            store.ended(this);
        }
    }

    /** Called by store shutdown, which may run on a different thread. */
    synchronized void abortForClose() {
        if (state != State.ACTIVE) {
            return;
        }
        try {
            connection.rollback();
            state = State.ROLLED_BACK;
        } catch (SQLException failure) {
            state = State.ROLLED_BACK;
            store.context()
                    .logger()
                    .warning("A database transaction could not be rolled back during close");
        } finally {
            closeConnection();
        }
    }

    private void requireActive() {
        if (state != State.ACTIVE) {
            throw new IllegalStateException("this transaction has already finished");
        }
    }

    private void closeConnection() {
        try {
            connection.setAutoCommit(true);
        } catch (SQLException failure) {
            store.context()
                    .logger()
                    .warning("A database connection could not be reset after a transaction");
        }
        try {
            connection.close();
        } catch (SQLException failure) {
            store.context()
                    .logger()
                    .warning("A database connection could not be closed after a transaction");
        }
    }
}
