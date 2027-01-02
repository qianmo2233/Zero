package dev.akinova.zero.api.runtime.scope.internal;

import dev.akinova.zero.api.runtime.Scheduler;
import dev.akinova.zero.api.runtime.scope.ZeroScope;
import dev.akinova.zero.api.runtime.signal.SignalScope;
import dev.akinova.zero.api.runtime.spi.ListenerRegistrar;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.logging.Logger;

/**
 * The scope support of one {@code Zero} instance: creates top-level scopes, owns them until their
 * close and supplies the collaborators used by every scope in the tree.
 *
 * <p>The composition root creates one instance, injects the platform capabilities and closes the
 * remaining top-level scopes during shutdown. Structural operations run on the global thread;
 * scheduled tasks are registered concurrently through the scope's resource list.
 *
 * <p>Implementation package. It is public so the composition root can create it; it is not part of
 * the public contract.
 */
public final class ScopeRuntime {

    private final BooleanSupplier globalThread;
    private final Logger logger;
    private final Scheduler scheduler;
    private final Supplier<ListenerRegistrar> listenerRegistrar;
    private final Supplier<SignalScope> rootSignals;
    private final Function<Object, Runnable> commands;
    private final AtomicLong rootSequence = new AtomicLong();
    private final List<ScopeImpl> roots = new ArrayList<>();
    private boolean closed;

    /**
     * Creates the scope support for one runtime.
     *
     * @param globalThread answers whether the calling thread is the server global thread
     * @param logger the plugin logger used for cleanup failures
     * @param scheduler the scheduler wrapped by scope-owned scheduler views
     * @param listenerRegistrar supplies the platform listener port on first listener registration
     * @param rootSignals supplies the root signal scope on first signal use
     * @param commands binds an annotated command instance when a scope registers one and returns
     *     its idempotent removal action
     */
    public ScopeRuntime(
            BooleanSupplier globalThread,
            Logger logger,
            Scheduler scheduler,
            Supplier<ListenerRegistrar> listenerRegistrar,
            Supplier<SignalScope> rootSignals,
            Function<Object, Runnable> commands) {
        this.globalThread = Objects.requireNonNull(globalThread, "globalThread");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.listenerRegistrar = Objects.requireNonNull(listenerRegistrar, "listenerRegistrar");
        this.rootSignals = Objects.requireNonNull(rootSignals, "rootSignals");
        this.commands = Objects.requireNonNull(commands, "commands");
    }

    public boolean owns(ZeroScope scope) {
        return scope instanceof ScopeImpl s && s.ownedBy(this);
    }

    /**
     * Opens an unnamed top-level scope.
     *
     * @return the new scope
     */
    public ZeroScope open() {
        return open(null);
    }

    /**
     * Opens a top-level scope owned by this runtime.
     *
     * <p>Thread affinity: the server global thread.
     *
     * @param name an optional diagnostic label
     * @return the new scope
     */
    public synchronized ZeroScope open(String name) {
        requireGlobal("open a scope");
        if (closed) {
            throw new ZeroException(
                    ErrorCode.LIFECYCLE_CLOSED, "scopes cannot be opened after Zero has closed");
        }
        String label;
        if (name == null) {
            label = "scope-" + rootSequence.incrementAndGet();
        } else {
            label = label(name);
        }
        ScopeImpl scope = new ScopeImpl(this, null, label);
        roots.add(scope);
        return scope;
    }

    /**
     * Closes every outstanding top-level scope in reverse creation order and returns the cleanup
     * failures without logging them. Further opens are rejected.
     *
     * <p>Thread affinity: the server global thread.
     *
     * @return the collected cleanup failures
     */
    public List<ZeroScope.Failure> closeAll() {
        requireGlobal("close scopes");
        List<ScopeImpl> snapshot;
        synchronized (this) {
            if (closed) {
                return List.of();
            }
            closed = true;
            snapshot = new ArrayList<>(roots);
            roots.clear();
        }
        List<ZeroScope.Failure> failures = new ArrayList<>();
        for (int index = snapshot.size() - 1; index >= 0; index--) {
            ScopeImpl scope = snapshot.get(index);
            try {
                failures.addAll(scope.closeWithFailures());
            } catch (RuntimeException | Error failure) {
                failures.add(new ZeroScope.Failure(scope.path(), "scope close", failure));
            }
        }
        return List.copyOf(failures);
    }

    synchronized void removeRoot(ScopeImpl scope) {
        roots.remove(scope);
    }

    boolean isGlobalThread() {
        return globalThread.getAsBoolean();
    }

    Logger logger() {
        return logger;
    }

    Scheduler scheduler() {
        return scheduler;
    }

    ListenerRegistrar listenerRegistrar() {
        ListenerRegistrar registrar = listenerRegistrar.get();
        if (registrar == null) {
            throw new ZeroException(
                    ErrorCode.DECLARATION_FAILED, "the platform returned no listener registrar");
        }
        return registrar;
    }

    SignalScope rootSignals() {
        SignalScope signals = rootSignals.get();
        if (signals == null) {
            throw new ZeroException(
                    ErrorCode.DECLARATION_FAILED, "the runtime returned no root signal scope");
        }
        return signals;
    }

    Runnable bindCommand(Object commandInstance) {
        Runnable removal = commands.apply(commandInstance);
        if (removal == null) {
            throw new ZeroException(
                    ErrorCode.DECLARATION_FAILED, "the command binder returned no removal action");
        }
        return removal;
    }

    void requireGlobal(String action) {
        if (!isGlobalThread()) {
            throw new ZeroException(
                    ErrorCode.LIFECYCLE_OFF_THREAD,
                    action + " must run on the server global thread");
        }
    }

    static String label(String name) {
        Objects.requireNonNull(name, "name");
        String label = name.trim();
        if (label.isEmpty()) {
            throw new IllegalArgumentException("a scope label must not be blank");
        }
        return label;
    }
}
