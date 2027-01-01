package dev.akinova.zero.data.database.internal;

import com.mongodb.MongoException;
import com.mongodb.client.ClientSession;
import dev.akinova.zero.kernel.data.DataStore;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;

/** A MongoDB multi-document transaction bound to its opening thread. */
final class MongoTransaction implements DataStore.Transaction {

    private enum State {
        ACTIVE,
        COMMITTED,
        ENDED
    }

    private final MongoStore store;
    private final ClientSession session;
    private final Thread owner;
    private State state = State.ACTIVE;

    MongoTransaction(MongoStore store, ClientSession session) {
        this.store = store;
        this.session = session;
        this.owner = Thread.currentThread();
    }

    boolean ownedByCurrentThread() {
        return owner == Thread.currentThread();
    }

    ClientSession session() {
        return session;
    }

    @Override
    public synchronized void commit() {
        requireActive();
        requireOwner();
        try {
            session.commitTransaction();
            state = State.COMMITTED;
        } catch (MongoException failure) {
            try {
                if (session.hasActiveTransaction()) {
                    session.abortTransaction();
                }
            } catch (MongoException abortFailure) {
                failure.addSuppressed(abortFailure);
            }
            state = State.ENDED;
            throw new ZeroException(
                    ErrorCode.DATABASE_FAILED,
                    "committing the MongoDB transaction failed; the commit outcome may be unknown."
                            + " Verify the data before retrying",
                    failure);
        } finally {
            finish();
        }
    }

    @Override
    public synchronized void rollback() {
        requireActive();
        requireOwner();
        try {
            if (session.hasActiveTransaction()) {
                session.abortTransaction();
            }
            state = State.ENDED;
        } catch (MongoException failure) {
            state = State.ENDED;
            throw MongoErrors.failure("Rolling back a MongoDB transaction", failure);
        } finally {
            finish();
        }
    }

    @Override
    public synchronized void close() {
        if (state != State.ACTIVE) {
            return;
        }
        requireOwner();
        try {
            if (session.hasActiveTransaction()) {
                session.abortTransaction();
            }
        } catch (MongoException failure) {
            throw MongoErrors.failure("Rolling back a MongoDB transaction", failure);
        } finally {
            state = State.ENDED;
            finish();
        }
    }

    synchronized void abortForClose() {
        if (state != State.ACTIVE) {
            return;
        }
        try {
            if (session.hasActiveTransaction()) {
                session.abortTransaction();
            }
        } catch (MongoException failure) {
            store.context()
                    .logger()
                    .warning("A MongoDB transaction could not be rolled back during close");
        } finally {
            state = State.ENDED;
            finish();
        }
    }

    private void finish() {
        try {
            session.close();
        } finally {
            store.ended(this);
        }
    }

    private void requireActive() {
        if (state != State.ACTIVE) {
            throw new IllegalStateException("this transaction has already finished");
        }
    }

    private void requireOwner() {
        if (!ownedByCurrentThread()) {
            throw new IllegalStateException(
                    "the transaction is bound to the thread that opened it");
        }
    }
}
