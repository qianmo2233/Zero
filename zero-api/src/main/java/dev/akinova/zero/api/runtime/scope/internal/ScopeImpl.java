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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.logging.Level;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;

/**
 * One scope in the resource tree. All structural operations and cleanup run on the global thread;
 * only task scheduling and individual resource handles may touch the tree from other threads. The
 * resource list serializes the latter with close.
 */
final class ScopeImpl implements ZeroScope {

    private static final String PREFIX = "[Zero] ";

    private final ScopeRuntime runtime;
    private final ScopeImpl parent;
    private final String label;
    private final String path;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicLong childSequence = new AtomicLong();
    private final List<ScopeImpl> children = new ArrayList<>();
    private final ScopeResources resources;
    private SignalScope signalScope;
    private long callbackSequence;

    ScopeImpl(ScopeRuntime runtime, ScopeImpl parent, String label) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        this.parent = parent;
        this.label = Objects.requireNonNull(label, "label");
        this.path = parent == null ? label : parent.path + "/" + label;
        this.resources = new ScopeResources(() -> !closed.get());
    }

    boolean ownedBy(ScopeRuntime owner) {
        return runtime == owner;
    }

    String path() {
        return path;
    }

    @Override
    public ZeroScope child() {
        runtime.requireGlobal("create a child scope");
        requireOpen("create a child scope");
        ScopeImpl child = new ScopeImpl(runtime, this, "#" + childSequence.incrementAndGet());
        children.add(child);
        return child;
    }

    @Override
    public ZeroScope child(String name) {
        Objects.requireNonNull(name, "name");
        String childLabel = ScopeRuntime.label(name);
        runtime.requireGlobal("create a child scope");
        requireOpen("create a child scope");
        ScopeImpl child = new ScopeImpl(runtime, this, childLabel);
        children.add(child);
        return child;
    }

    @Override
    public boolean isClosed() {
        return closed.get();
    }

    @Override
    public SignalScope signals() {
        runtime.requireGlobal("open the scope signal graph");
        requireOpen("open the scope signal graph");
        return ensureSignalScope();
    }

    @Override
    public Scheduler scheduler() {
        if (closed.get()) {
            throw new ZeroException(ErrorCode.LIFECYCLE_CLOSED, "the scope " + path + " is closed");
        }
        return new ScopeScheduler(runtime.scheduler(), resources);
    }

    @Override
    public <E extends Event> Registration listen(Class<E> eventType, Consumer<? super E> handler) {
        return listen(eventType, EventPriority.NORMAL, false, handler);
    }

    @Override
    public <E extends Event> Registration listen(
            Class<E> eventType,
            EventPriority priority,
            boolean ignoreCancelled,
            Consumer<? super E> handler) {
        Objects.requireNonNull(eventType, "eventType");
        Objects.requireNonNull(priority, "priority");
        Objects.requireNonNull(handler, "handler");
        if (!Event.class.isAssignableFrom(eventType)) {
            throw new IllegalArgumentException(
                    eventType.getName() + " is not a server event class");
        }
        runtime.requireGlobal("register a scoped listener");
        requireOpen("register a scoped listener");
        ListenerRegistrar.Registration registration =
                runtime.listenerRegistrar()
                        .register(
                                eventType,
                                priority,
                                ignoreCancelled,
                                event -> dispatchListener(eventType, handler, event));
        ScopeResources.Once resource =
                new ScopeResources.Once(resources, "listener " + eventType.getName()) {
                    @Override
                    protected void release() {
                        registration.unregister();
                    }
                };
        try {
            return resources.add(resource);
        } catch (RuntimeException | Error failure) {
            try {
                registration.unregister();
            } catch (RuntimeException | Error rollbackFailure) {
                failure.addSuppressed(rollbackFailure);
            }
            throw failure;
        }
    }

    @Override
    public Registration command(Object commandInstance) {
        Objects.requireNonNull(commandInstance, "commandInstance");
        runtime.requireGlobal("register a scoped command");
        requireOpen("register a scoped command");
        Runnable removal = runtime.bindCommand(commandInstance);
        ScopeResources.Once resource =
                new ScopeResources.Once(
                        resources, "command " + commandInstance.getClass().getName()) {
                    @Override
                    public void verifyClosable() {
                        if (!isClosed()) {
                            runtime.requireGlobal("close a scoped command");
                        }
                    }

                    @Override
                    protected void release() {
                        removal.run();
                    }
                };
        try {
            return resources.add(resource);
        } catch (RuntimeException | Error failure) {
            try {
                removal.run();
            } catch (RuntimeException | Error rollbackFailure) {
                failure.addSuppressed(rollbackFailure);
            }
            throw failure;
        }
    }

    @Override
    public Registration own(AutoCloseable resource) {
        Objects.requireNonNull(resource, "resource");
        runtime.requireGlobal("own a resource");
        requireOpen("own a resource");
        String description = "owned " + resource.getClass().getName();
        ScopeResources.Once entry =
                new ScopeResources.Once(resources, description) {
                    @Override
                    protected void release() {
                        try {
                            resource.close();
                        } catch (Exception failure) {
                            if (failure instanceof RuntimeException runtimeFailure) {
                                throw runtimeFailure;
                            }
                            throw new ZeroException(
                                    ErrorCode.SCOPE_CLEANUP_FAILED,
                                    "closing " + description + " failed",
                                    failure);
                        }
                    }
                };
        return resources.add(entry);
    }

    @Override
    public <T> Registration own(T resource, Consumer<? super T> release) {
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(release, "release");
        runtime.requireGlobal("own a resource");
        requireOpen("own a resource");
        String description = "owned " + resource.getClass().getName();
        ScopeResources.Once entry =
                new ScopeResources.Once(resources, description) {
                    @Override
                    protected void release() {
                        release.accept(resource);
                    }
                };
        return resources.add(entry);
    }

    @Override
    public Registration onClose(Runnable action) {
        Objects.requireNonNull(action, "action");
        runtime.requireGlobal("register a close callback");
        requireOpen("register a close callback");
        String description = "close callback #" + ++callbackSequence;
        ScopeResources.Once entry =
                new ScopeResources.Once(resources, description) {
                    @Override
                    protected void release() {
                        action.run();
                    }
                };
        return resources.add(entry);
    }

    @Override
    public void close() {
        List<Failure> failures = closeWithFailures();
        for (Failure failure : failures) {
            runtime.logger()
                    .log(
                            Level.WARNING,
                            PREFIX
                                    + ErrorCode.SCOPE_CLEANUP_FAILED.code()
                                    + " scope cleanup failed in "
                                    + failure.scope()
                                    + ": "
                                    + failure.action(),
                            failure.cause());
        }
    }

    @Override
    public List<Failure> closeWithFailures() {
        runtime.requireGlobal("close a scope");
        if (!closed.compareAndSet(false, true)) {
            return List.of();
        }
        markChildrenClosed();
        List<Failure> failures = new ArrayList<>();
        closeTree(failures);
        return List.copyOf(failures);
    }

    private void markChildrenClosed() {
        for (ScopeImpl child : children) {
            child.markTreeClosed();
        }
    }

    private void markTreeClosed() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        markChildrenClosed();
    }

    private void closeTree(List<Failure> failures) {
        List<ScopeImpl> snapshot = new ArrayList<>(children);
        for (int index = snapshot.size() - 1; index >= 0; index--) {
            snapshot.get(index).closeTree(failures);
        }
        children.clear();
        failures.addAll(resources.closeAll(path));
        closeSignals(failures);
        detach();
    }

    private void closeSignals(List<Failure> failures) {
        SignalScope current = signalScope;
        signalScope = null;
        if (current == null) {
            return;
        }
        try {
            for (SignalScope.Failure failure : current.closeWithFailures()) {
                failures.add(
                        new Failure(path, "signal scope: " + failure.location(), failure.cause()));
            }
        } catch (RuntimeException | Error failure) {
            failures.add(new Failure(path, "signal scope", failure));
        }
    }

    private void detach() {
        if (parent != null) {
            parent.children.remove(this);
        } else {
            runtime.removeRoot(this);
        }
    }

    private SignalScope ensureSignalScope() {
        if (signalScope == null) {
            SignalScope parentSignals =
                    parent == null ? runtime.rootSignals() : parent.ensureSignalScope();
            signalScope = parentSignals.fork(label);
        }
        return signalScope;
    }

    private <E extends Event> void dispatchListener(
            Class<E> eventType, Consumer<? super E> handler, Event event) {
        if (closed.get()) {
            return;
        }
        E typed;
        try {
            typed = eventType.cast(event);
        } catch (ClassCastException mismatch) {
            return;
        }
        try {
            handler.accept(typed);
        } catch (RuntimeException failure) {
            runtime.logger()
                    .log(
                            Level.WARNING,
                            PREFIX + "scoped listener handler failed for " + eventType.getName(),
                            failure);
        }
    }

    private void requireOpen(String action) {
        if (closed.get()) {
            throw new ZeroException(
                    ErrorCode.LIFECYCLE_CLOSED,
                    "cannot " + action + ": the scope " + path + " is closed");
        }
    }
}
