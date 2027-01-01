package dev.akinova.zero.api.runtime.signal.internal;

import dev.akinova.zero.api.runtime.Scheduler;
import dev.akinova.zero.api.runtime.signal.AsyncSignal;
import dev.akinova.zero.api.runtime.signal.ReadOnlySignal;
import dev.akinova.zero.api.runtime.signal.Ref;
import dev.akinova.zero.api.runtime.signal.Signal;
import dev.akinova.zero.api.runtime.signal.SignalScope;
import dev.akinova.zero.api.runtime.signal.SignalScope.Failure;
import dev.akinova.zero.api.runtime.signal.Subscription;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * A scope in the signal tree. It owns its nodes and its lifetime; the evaluation machinery,
 * batching and effect dispatch live in the {@link SignalEngine} shared with the parent scope.
 *
 * <p>A child scope may read a state or computed value of an ancestor scope. The reverse direction
 * is rejected: the parent would outlive the child and could keep a dangling dependency. Sibling
 * scopes are independent.
 *
 * <p>Closing marks the scope closed immediately, so new nodes and writes fail. The node disposal is
 * deferred until the engine is idle when the close originates from an evaluation, a batch or effect
 * dispatch; this is what lets an effect or a cleanup callback close its own scope. While the
 * deferred disposal runs, cleanups may release sibling resources and reset state signals of the
 * closing scope.
 */
public final class SignalScopeImpl implements SignalScope {

    private final SignalEngine engine;
    private final SignalScopeImpl parent;
    private final String name;
    private final List<SignalScopeImpl> children = new ArrayList<>();
    private final Set<GraphNode> nodes = new LinkedHashSet<>();
    private final List<CloseHook> closeHooks = new ArrayList<>();
    private long sequence;
    private volatile boolean closed;
    private boolean disposing;
    private boolean disposalDone;

    public SignalScopeImpl(BooleanSupplier isGlobalThread, Consumer<Throwable> failureHandler) {
        this.engine = new SignalEngine(isGlobalThread, failureHandler);
        this.parent = null;
        this.name = "root";
    }

    private SignalScopeImpl(SignalScopeImpl parent, String name) {
        this.engine = parent.engine;
        this.parent = parent;
        this.name = name;
    }

    @Override
    public <T> Signal<T> state(T initial) {
        return state(initial, (left, right) -> Objects.equals(left, right));
    }

    @Override
    public <T> Signal<T> state(T initial, BiPredicate<T, T> equality) {
        Objects.requireNonNull(initial, "initial");
        Objects.requireNonNull(equality, "equality");
        checkCreationContext("create a state signal");
        StateNode<T> node = new StateNode<>(this, nextId(), initial, equality);
        nodes.add(node);
        return node;
    }

    @Override
    public <T> ReadOnlySignal<T> computed(Function<Ref, T> computation) {
        Objects.requireNonNull(computation, "computation");
        checkCreationContext("create a computed signal");
        ComputedNode<T> node = new ComputedNode<>(this, nextId(), computation);
        nodes.add(node);
        return node;
    }

    @Override
    public Subscription effect(Consumer<Ref> body) {
        Objects.requireNonNull(body, "body");
        checkCreationContext("create an effect");
        EffectNode node = new EffectNode(this, nextId(), body);
        nodes.add(node);
        try {
            node.runFirst();
        } catch (RuntimeException failure) {
            node.disposeInternal(
                    cleanup -> reportFailure(SignalErrors.effectFailed(node.describe(), cleanup)));
            engine.maybeFlush();
            throw SignalErrors.effectFailed(node.describe(), failure);
        } catch (Error failure) {
            node.disposeInternal(
                    cleanup -> reportFailure(SignalErrors.effectFailed(node.describe(), cleanup)));
            engine.maybeFlush();
            throw failure;
        }
        engine.maybeFlush();
        return node;
    }

    @Override
    public <T> AsyncSignal<T> async(Scheduler scheduler, Supplier<T> loader) {
        Objects.requireNonNull(scheduler, "scheduler");
        Objects.requireNonNull(loader, "loader");
        checkCreationContext("create an async signal");
        AsyncSignalImpl<T> signal = new AsyncSignalImpl<>(this, scheduler, loader);
        signal.start();
        return signal;
    }

    @Override
    public SignalScope fork() {
        return fork("#" + nextId());
    }

    @Override
    public SignalScope fork(String name) {
        Objects.requireNonNull(name, "name");
        if (name.isBlank()) {
            throw new IllegalArgumentException("a child scope name must not be blank");
        }
        checkCreationContext("fork a signal scope");
        SignalScopeImpl child = new SignalScopeImpl(this, name.trim());
        children.add(child);
        return child;
    }

    String path() {
        return parent == null ? name : parent.path() + "/" + name;
    }

    @Override
    public void batch(Runnable action) {
        Objects.requireNonNull(action, "action");
        checkCreationContext("run a batch");
        engine.batch(action);
    }

    @Override
    public Subscription onClose(Runnable action) {
        Objects.requireNonNull(action, "action");
        checkCreationContext("register a close callback");
        CloseHook hook = new CloseHook(this, action, "close callback #" + nextId());
        closeHooks.add(hook);
        return hook;
    }

    @Override
    public List<Failure> closeWithFailures() {
        engine.checkGlobal("close a signal scope");
        if (closed) {
            return List.of();
        }
        closed = true;
        if (engine.isBusy()) {
            engine.deferDisposal(this);
            return List.of();
        }
        return disposeTree();
    }

    /** Disposes a scope whose close was deferred while the engine was busy. */
    void completeDeferredClose() {
        if (disposalDone) {
            return;
        }
        closed = true;
        disposeTree();
    }

    @Override
    public boolean isClosed() {
        return closed;
    }

    SignalEngine engine() {
        return engine;
    }

    boolean isAncestorOrSelf(SignalScopeImpl other) {
        for (SignalScopeImpl current = other; current != null; current = current.parent) {
            if (current == this) {
                return true;
            }
        }
        return false;
    }

    boolean isGlobalThread() {
        return engine.isGlobalThread();
    }

    boolean isEvaluating() {
        return engine.isEvaluating();
    }

    Evaluation currentEvaluation() {
        return engine.currentEvaluation();
    }

    Evaluation beginEvaluation(GraphNode owner, boolean writable) {
        return engine.beginEvaluation(owner, writable);
    }

    void endEvaluation(Evaluation evaluation, boolean commitDependencies) {
        engine.endEvaluation(evaluation, commitDependencies);
    }

    boolean isOnStack(GraphNode node) {
        return engine.isOnStack(node);
    }

    void checkGlobal(String operation) {
        engine.checkGlobal(operation);
    }

    /**
     * Allows writes while the deferred/synchronous disposal runs, rejects them before and after.
     */
    void checkOpen() {
        if (closed && !disposing) {
            throw SignalErrors.closed();
        }
        engine.checkOpen();
    }

    void checkNoEvaluation(String operation) {
        engine.checkNoEvaluation(operation);
    }

    void checkWritable() {
        engine.checkWritable();
    }

    void propagate(GraphNode origin) {
        engine.propagate(origin);
    }

    void maybeFlush() {
        engine.maybeFlush();
    }

    void reportFailure(Throwable failure) {
        engine.reportFailure(failure);
    }

    void disposeHook(CloseHook hook) {
        engine.checkGlobal("dispose a close callback");
        if (hook.isDisposed()) {
            return;
        }
        if (closed && !disposing) {
            throw SignalErrors.closed();
        }
        engine.checkNoEvaluation("dispose a close callback");
        hook.markRun();
        closeHooks.remove(hook);
    }

    CloseHook addCloseHook(Runnable action, String description) {
        CloseHook hook = new CloseHook(this, action, description);
        closeHooks.add(hook);
        return hook;
    }

    void removeNode(GraphNode node) {
        nodes.remove(node);
    }

    private List<Failure> disposeTree() {
        disposing = true;
        List<Failure> failures = new ArrayList<>();
        try {
            for (SignalScopeImpl child : List.copyOf(children)) {
                if (child.closed) {
                    continue;
                }
                child.closed = true;
                failures.addAll(child.disposeTree());
            }
            children.clear();
            List<GraphNode> snapshot = new ArrayList<>(nodes);
            for (int index = snapshot.size() - 1; index >= 0; index--) {
                GraphNode node = snapshot.get(index);
                if (node.isDisposed()) {
                    continue;
                }
                node.disposeNode(failure -> recordFailure(failures, node.describe(), failure));
            }
            nodes.clear();
            for (int index = closeHooks.size() - 1; index >= 0; index--) {
                CloseHook hook = closeHooks.get(index);
                if (hook.isDisposed()) {
                    continue;
                }
                hook.markRun();
                try {
                    hook.action().run();
                } catch (RuntimeException | Error failure) {
                    recordFailure(failures, hook.description(), failure);
                }
            }
            closeHooks.clear();
        } finally {
            disposing = false;
            disposalDone = true;
        }
        if (parent == null) {
            engine.closeEngine();
        } else {
            parent.children.remove(this);
        }
        return failures;
    }

    private void checkCreationContext(String operation) {
        checkGlobal(operation);
        if (closed) {
            throw SignalErrors.closed();
        }
        engine.checkOpen();
        engine.checkNoEvaluation(operation);
    }

    private void recordFailure(List<Failure> failures, String location, Throwable cause) {
        failures.add(new Failure(location, cause));
        engine.reportFailure(SignalErrors.disposeFailed(location, cause));
    }

    private long nextId() {
        return sequence++;
    }
}
