package dev.akinova.zero.data.internal;

import dev.akinova.zero.api.runtime.Scheduler;
import dev.akinova.zero.kernel.data.DataStore;
import dev.akinova.zero.kernel.data.Entity;
import dev.akinova.zero.kernel.data.Repository;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import dev.akinova.zero.kernel.runtime.spi.TaskHandle;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * JSON-backed data store: one lazy table per entity class, an in-memory equality index, and a
 * single writer that coalesces dirty tables.
 *
 * <p>Ordinary saves hand a coalesced batch to the {@link Scheduler} for asynchronous persistence.
 * {@link #flush()} does not wait for the scheduler heartbeat: it claims the queued batch (or takes
 * the current dirty set) and writes it on the calling thread. That keeps a main-thread {@code
 * flush()} or transaction commit from deadlocking on a scheduler task that the blocked main thread
 * has to dispatch itself, while the write lock still serialises every writer and a batch is never
 * written twice.
 */
public final class JsonDataStore implements DataStore {

    private static final String PREFIX = "[Zero] ";

    private final Path directory;
    private final Scheduler scheduler;
    private final Logger logger;
    private final Duration flushTimeout;
    private final Object lock = new Object();
    private final Object writeLock = new Object();
    private final Map<Class<?>, JsonRepository<?, ?>> repositories = new LinkedHashMap<>();
    private final Map<String, Class<?>> tables = new LinkedHashMap<>();
    private final Set<JsonRepository<?, ?>> dirty = new LinkedHashSet<>();
    private final Set<TaskHandle> tasks = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final FileChannel lockChannel;
    private final FileLock fileLock;

    private Drain queuedDrain;
    private Drain activeDrain;
    private boolean closed;
    private boolean closing;
    private volatile Throwable writeFailure;
    private TransactionImpl activeTransaction;

    public JsonDataStore(
            Path directory, Scheduler scheduler, Logger logger, Duration flushTimeout) {
        this.directory = Objects.requireNonNull(directory, "directory");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.flushTimeout = Objects.requireNonNull(flushTimeout, "flushTimeout");
        if (flushTimeout.isNegative() || flushTimeout.isZero()) {
            throw new IllegalArgumentException("flush timeout must be positive");
        }
        try {
            Files.createDirectories(directory);
            this.lockChannel =
                    FileChannel.open(
                            directory.resolve(".lock"),
                            StandardOpenOption.CREATE,
                            StandardOpenOption.WRITE);
            FileLock acquired;
            try {
                acquired = lockChannel.tryLock();
            } catch (OverlappingFileLockException failure) {
                acquired = null;
            }
            if (acquired == null) {
                lockChannel.close();
                throw new ZeroException(
                        ErrorCode.DATA_LOCKED, "data directory is already in use: " + directory);
            }
            this.fileLock = acquired;
        } catch (IOException failure) {
            throw new ZeroException(
                    ErrorCode.DATA_WRITE_FAILED,
                    "cannot open the data directory " + directory,
                    failure);
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends Entity<ID>, ID> Repository<T, ID> repository(Class<T> type) {
        Objects.requireNonNull(type, "type");
        synchronized (lock) {
            ensureOpen();
            JsonRepository<?, ?> existing = repositories.get(type);
            if (existing != null) {
                return (Repository<T, ID>) existing;
            }
            EntityMetadata<T, ID> metadata = EntityMetadata.of(type);
            if (tables.putIfAbsent(metadata.table(), type) != null) {
                throw new ZeroException(
                        ErrorCode.DATA_INVALID_TABLE,
                        "duplicate table '" + metadata.table() + "' for " + type.getName());
            }
            JsonRepository<T, ID> created;
            try {
                created = new JsonRepository<>(this, metadata, directory);
            } catch (RuntimeException | Error failure) {
                // Opening failed after the name was claimed (for example a failed quarantine):
                // roll the registration back so a retry is not reported as a duplicate table.
                tables.remove(metadata.table(), type);
                throw failure;
            }
            repositories.put(type, created);
            if (activeTransaction != null) {
                activeTransaction.snapshot(created);
            }
            return created;
        }
    }

    @Override
    public Transaction transaction() {
        synchronized (lock) {
            ensureOpen();
            if (activeTransaction != null) {
                throw new IllegalStateException("transactions cannot be nested");
            }
            activeTransaction = new TransactionImpl();
            return activeTransaction;
        }
    }

    @Override
    public void flush() {
        long deadline = System.nanoTime() + flushTimeout.toNanos();
        while (true) {
            Drain claimed;
            Drain waiting;
            synchronized (lock) {
                if (closed || closing) {
                    return;
                }
                claimed = claimDrainLocked();
                if (claimed == null && activeDrain == null && queuedDrain == null) {
                    Throwable failure = writeFailure;
                    if (failure != null) {
                        throw writeFailure(failure);
                    }
                    return;
                }
                waiting =
                        claimed == null ? (activeDrain != null ? activeDrain : queuedDrain) : null;
            }
            if (claimed != null) {
                runDrain(claimed);
                continue;
            }
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                throw timeout();
            }
            try {
                waiting.stage.get(remaining, TimeUnit.NANOSECONDS);
            } catch (TimeoutException failure) {
                throw timeout();
            } catch (ExecutionException failure) {
                Throwable cause = failure.getCause() == null ? failure : failure.getCause();
                throw new ZeroException(
                        ErrorCode.DATA_WRITE_FAILED,
                        "cannot flush the data store: " + cause.getMessage(),
                        cause);
            } catch (InterruptedException failure) {
                Thread.currentThread().interrupt();
                throw new ZeroException(
                        ErrorCode.DATA_WRITE_FAILED,
                        "interrupted while flushing the data store",
                        failure);
            }
        }
    }

    /** Claims the queued batch, or the current dirty set, for a synchronous drain. */
    private Drain claimDrainLocked() {
        Drain queued = queuedDrain;
        if (queued != null) {
            if (!queued.claimed.compareAndSet(false, true)) {
                return null;
            }
            queuedDrain = null;
            activeDrain = queued;
            return queued;
        }
        if (activeDrain != null || dirty.isEmpty()) {
            return null;
        }
        Drain drain = new Drain(new ArrayList<>(dirty));
        dirty.clear();
        drain.claimed.set(true);
        activeDrain = drain;
        return drain;
    }

    /**
     * Writes one claimed batch on the calling thread. The write lock serialises this writer with
     * every scheduled writer and with the shutdown flush.
     */
    private void runDrain(Drain drain) {
        Throwable failure = null;
        synchronized (writeLock) {
            for (JsonRepository<?, ?> repository : drain.batch) {
                try {
                    repository.writeNow();
                } catch (RuntimeException | Error exception) {
                    failure = exception;
                    break;
                }
            }
        }
        synchronized (lock) {
            activeDrain = null;
            if (failure == null) {
                writeFailure = null;
                drain.stage.complete(null);
            } else {
                writeFailure = failure;
                drain.stage.completeExceptionally(failure);
            }
            if (!closed) {
                scheduleDrainLocked();
            }
        }
    }

    private void flushSynchronously() {
        synchronized (writeLock) {
            for (JsonRepository<?, ?> repository : repositories.values()) {
                repository.writeNow();
            }
        }
        writeFailure = null;
        synchronized (lock) {
            dirty.clear();
            if (queuedDrain != null) {
                // A queued batch was just written by this flush; release any caller waiting on it.
                queuedDrain.stage.complete(null);
            }
            queuedDrain = null;
        }
    }

    private ZeroException writeFailure(Throwable failure) {
        return new ZeroException(
                ErrorCode.DATA_WRITE_FAILED,
                "cannot flush the data store: " + failure.getMessage(),
                failure);
    }

    private ZeroException timeout() {
        return new ZeroException(
                ErrorCode.DATA_TRANSACTION_TIMEOUT,
                "timed out after " + flushTimeout.toMillis() + " ms waiting for data writes");
    }

    @Override
    public void close() {
        synchronized (lock) {
            if (closed) {
                return;
            }
            if (closing) {
                return;
            }
            closing = true;
            rollbackActiveTransactionLocked();
        }
        RuntimeException failure = null;
        try {
            flushSynchronously();
        } catch (RuntimeException exception) {
            failure = exception;
        }
        synchronized (lock) {
            closed = true;
            closing = false;
            dirty.clear();
            queuedDrain = null;
            for (TaskHandle task : tasks) {
                task.cancel();
            }
            tasks.clear();
        }
        try {
            fileLock.release();
            lockChannel.close();
        } catch (IOException exception) {
            logger.log(Level.WARNING, PREFIX + "cannot release the data store lock", exception);
        }
        try {
            Files.deleteIfExists(directory.resolve(".lock"));
        } catch (IOException exception) {
            logger.log(Level.FINE, PREFIX + "cannot delete the data store lock file", exception);
        }
        if (failure != null) {
            throw failure;
        }
    }

    /**
     * Rolls back an unfinished transaction before the shutdown flush, so a shutdown never makes
     * uncommitted rows durable.
     */
    private void rollbackActiveTransactionLocked() {
        TransactionImpl transaction = activeTransaction;
        if (transaction == null) {
            return;
        }
        activeTransaction = null;
        transaction.finished = true;
        logger.warning(
                PREFIX
                        + "the data store is closing with an unfinished transaction; "
                        + "uncommitted rows were rolled back");
        for (Map.Entry<JsonRepository<?, ?>, List<Map<String, Object>>> snapshot :
                transaction.snapshots.entrySet()) {
            snapshot.getKey().restore(snapshot.getValue());
        }
    }

    void ensureOpen() {
        if (closed || closing) {
            throw new ZeroException(ErrorCode.LIFECYCLE_CLOSED, "the data store is closed");
        }
    }

    void markDirty(JsonRepository<?, ?> repository) {
        synchronized (lock) {
            ensureOpen();
            if (activeTransaction != null) {
                activeTransaction.touchLocked(repository);
                return;
            }
            dirty.add(repository);
            scheduleDrainLocked();
        }
    }

    private void scheduleDrainLocked() {
        if (closed || closing || queuedDrain != null || activeDrain != null || dirty.isEmpty()) {
            return;
        }
        Drain drain = new Drain(new ArrayList<>(dirty));
        dirty.clear();
        queuedDrain = drain;
        try {
            TaskHandle handle = scheduler.runAsync(() -> runScheduledDrain(drain));
            synchronized (lock) {
                if (!drain.stage.isDone()) {
                    drain.handle = handle;
                    tasks.add(handle);
                }
            }
        } catch (RuntimeException failure) {
            queuedDrain = null;
            dirty.addAll(drain.batch);
            throw failure;
        }
    }

    private void runScheduledDrain(Drain drain) {
        if (!drain.claimed.compareAndSet(false, true)) {
            releaseTask(drain);
            return;
        }
        synchronized (lock) {
            if (queuedDrain == drain) {
                queuedDrain = null;
            }
            if (closed || closing) {
                drain.stage.complete(null);
                releaseTask(drain);
                return;
            }
            activeDrain = drain;
        }
        runDrain(drain);
        releaseTask(drain);
    }

    private void releaseTask(Drain drain) {
        TaskHandle handle = drain.handle;
        if (handle != null) {
            tasks.remove(handle);
        }
    }

    boolean quarantine(Path file, Exception failure) {
        Path target =
                file.resolveSibling(JsonRepository.corruptName(file.getFileName().toString()));
        try {
            try {
                Files.move(
                        file,
                        target,
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(file, target, StandardCopyOption.REPLACE_EXISTING);
            }
            logger.log(
                    Level.WARNING,
                    PREFIX
                            + ErrorCode.DATA_CORRUPT
                            + " corrupt data file "
                            + file
                            + " was renamed to "
                            + target,
                    failure);
            return true;
        } catch (IOException moveFailure) {
            logger.log(
                    Level.SEVERE,
                    PREFIX
                            + ErrorCode.DATA_CORRUPT
                            + " cannot quarantine corrupt data file "
                            + file,
                    moveFailure);
            return false;
        }
    }

    /** One coalesced write batch and the future callers can wait on. */
    private static final class Drain {

        private final List<JsonRepository<?, ?>> batch;
        private final CompletableFuture<Void> stage = new CompletableFuture<>();
        private final AtomicBoolean claimed = new AtomicBoolean();
        private volatile TaskHandle handle;

        private Drain(List<JsonRepository<?, ?>> batch) {
            this.batch = List.copyOf(batch);
        }
    }

    private final class TransactionImpl implements Transaction {

        private final Map<JsonRepository<?, ?>, List<Map<String, Object>>> snapshots =
                new LinkedHashMap<>();
        private final Set<JsonRepository<?, ?>> touched = new LinkedHashSet<>();
        private boolean finished;

        private TransactionImpl() {
            for (JsonRepository<?, ?> repository : repositories.values()) {
                snapshot(repository);
            }
        }

        /** Adds a table opened after the transaction started to the rollback snapshot. */
        private void snapshot(JsonRepository<?, ?> repository) {
            snapshots.put(repository, repository.snapshot());
        }

        /** Records a table changed inside the transaction so only those tables are rewritten. */
        private void touchLocked(JsonRepository<?, ?> repository) {
            touched.add(repository);
        }

        @Override
        public void commit() {
            synchronized (lock) {
                ensureActive();
                ensureOpen();
                activeTransaction = null;
                finished = true;
                if (touched.isEmpty()) {
                    return;
                }
                dirty.addAll(touched);
            }
            flush();
        }

        @Override
        public void rollback() {
            synchronized (lock) {
                ensureActive();
                activeTransaction = null;
                finished = true;
                for (Map.Entry<JsonRepository<?, ?>, List<Map<String, Object>>> snapshot :
                        snapshots.entrySet()) {
                    snapshot.getKey().restore(snapshot.getValue());
                }
            }
        }

        @Override
        public void close() {
            if (!finished) {
                rollback();
            }
        }

        private void ensureActive() {
            if (finished) {
                throw new IllegalStateException("this transaction has already finished");
            }
        }
    }
}
