package dev.akinova.zero.api.runtime.signal.internal;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * The single-threaded machinery shared by one scope tree: the evaluation stack, the dependency
 * invalidation queue, batching, effect dispatch and deferred scope disposal.
 *
 * <p>One engine is created by the root scope and shared by every child scope. Sharing the stack is
 * what lets a child scope read an ancestor scope without ambient state; sharing the queue keeps a
 * write in one scope from dispatching half of its effects before the other half finishes.
 *
 * <p>Effect dispatch works in rounds: every effect that was pending when a round starts runs once
 * with the latest values, and effects invalidated by that round run in the next round. A round is
 * the bounded unit of the settling guard, so one write observed by hundreds of effects is a single
 * round instead of a failure. Rounds dispatch effects in creation order.
 *
 * <p>A signal scope cannot dispose its nodes while an evaluation, a batch or an effect dispatch is
 * on the stack. The close is marked immediately (writes and new work fail) and its disposal is
 * queued here until the engine is idle again, so a callback may close its own scope.
 */
final class SignalEngine {

    private static final int MAX_EFFECT_ROUNDS = 100;

    private final BooleanSupplier globalThread;
    private final Consumer<Throwable> failureHandler;
    private final Deque<Evaluation> evaluations = new ArrayDeque<>();
    private final Set<EffectNode> pendingEffects = new LinkedHashSet<>();
    private final Deque<EffectNode> pendingQueue = new ArrayDeque<>();
    private final Deque<SignalScopeImpl> deferredDisposals = new ArrayDeque<>();
    private Set<EffectNode> currentRound;
    private long creationSequence;
    private int batchDepth;
    private boolean flushing;
    private boolean draining;
    private boolean closed;

    SignalEngine(BooleanSupplier globalThread, Consumer<Throwable> failureHandler) {
        this.globalThread = Objects.requireNonNull(globalThread, "globalThread");
        this.failureHandler = Objects.requireNonNull(failureHandler, "failureHandler");
    }

    boolean isGlobalThread() {
        return globalThread.getAsBoolean();
    }

    void checkGlobal(String operation) {
        if (!isGlobalThread()) {
            throw SignalErrors.offThread(operation);
        }
    }

    boolean isEvaluating() {
        return !evaluations.isEmpty();
    }

    Evaluation currentEvaluation() {
        return evaluations.peek();
    }

    /** The next monotonic node creation order; effects from every scope share the sequence. */
    long nextCreationOrder() {
        return creationSequence++;
    }

    Evaluation beginEvaluation(GraphNode owner, boolean writable) {
        Evaluation evaluation = new Evaluation(owner.scope, owner, writable);
        evaluations.push(evaluation);
        return evaluation;
    }

    /**
     * Ends the evaluation. The dependency edges are only replaced after a successful evaluation, so
     * an effect that throws keeps its previous subscriptions and can recover later.
     */
    void endEvaluation(Evaluation evaluation, boolean commitDependencies) {
        if (evaluations.peek() != evaluation) {
            throw new IllegalStateException("the signal evaluation stack is unbalanced");
        }
        evaluations.pop();
        if (commitDependencies) {
            evaluation.commit();
        } else {
            evaluation.abandon();
        }
        if (evaluations.isEmpty() && !flushing && batchDepth == 0) {
            maybeFlush();
            drainDeferredDisposals();
        }
    }

    boolean isOnStack(GraphNode node) {
        for (Evaluation evaluation : evaluations) {
            if (evaluation.owner() == node) {
                return true;
            }
        }
        return false;
    }

    void checkNoEvaluation(String operation) {
        if (!evaluations.isEmpty()) {
            throw SignalErrors.illegalOperation(
                    operation + " is not allowed during a signal evaluation");
        }
    }

    void checkWritable() {
        Evaluation evaluation = evaluations.peek();
        if (evaluation != null && !evaluation.writable()) {
            throw SignalErrors.illegalOperation("a computed value must not write signals");
        }
    }

    void checkOpen() {
        if (closed) {
            throw SignalErrors.closed();
        }
    }

    boolean isBusy() {
        return batchDepth > 0 || !evaluations.isEmpty() || flushing;
    }

    void batch(Runnable action) {
        Objects.requireNonNull(action, "action");
        batchDepth++;
        try {
            action.run();
        } finally {
            batchDepth--;
            if (batchDepth == 0) {
                maybeFlush();
                drainDeferredDisposals();
            }
        }
    }

    void propagate(GraphNode origin) {
        Set<GraphNode> visited = new LinkedHashSet<>();
        Deque<GraphNode> queue = new ArrayDeque<>();
        queue.add(origin);
        while (!queue.isEmpty()) {
            GraphNode current = queue.poll();
            for (GraphNode dependent : current.dependents()) {
                if (dependent.isDisposed() || !visited.add(dependent)) {
                    continue;
                }
                dependent.invalidate();
                if (dependent instanceof EffectNode effect) {
                    enqueue(effect);
                } else {
                    queue.add(dependent);
                }
            }
        }
        maybeFlush();
    }

    void maybeFlush() {
        if (closed || flushing || batchDepth > 0 || !evaluations.isEmpty()) {
            return;
        }
        flush();
    }

    /** Queues a closed scope whose node disposal must wait until the engine is idle. */
    void deferDisposal(SignalScopeImpl scope) {
        Objects.requireNonNull(scope, "scope");
        deferredDisposals.add(scope);
        drainDeferredDisposals();
    }

    /** Disposes every queued scope, including scopes queued by a disposal cleanup. */
    private void drainDeferredDisposals() {
        if (closed || draining || flushing || batchDepth > 0 || !evaluations.isEmpty()) {
            return;
        }
        draining = true;
        try {
            while (!deferredDisposals.isEmpty()) {
                SignalScopeImpl scope = deferredDisposals.poll();
                if (scope != null) {
                    // Cleanups may write signals: propagate() flushes those effects, and that
                    // nested flush returns here because draining is set.
                    scope.completeDeferredClose();
                }
            }
        } finally {
            draining = false;
        }
    }

    void reportFailure(Throwable failure) {
        try {
            failureHandler.accept(failure);
        } catch (RuntimeException ignored) {
            // A failing failure handler must not break the graph.
        }
    }

    void closeEngine() {
        closed = true;
        pendingEffects.clear();
        pendingQueue.clear();
        currentRound = null;
        deferredDisposals.clear();
    }

    private void enqueue(EffectNode effect) {
        if (effect.isDisposed() || effect.scope.isClosed()) {
            return;
        }
        if (currentRound != null && currentRound.contains(effect)) {
            // It is already pending in this round and will observe the latest value when it runs.
            return;
        }
        if (pendingEffects.add(effect)) {
            pendingQueue.add(effect);
        }
    }

    private void flush() {
        flushing = true;
        try {
            int rounds = 0;
            while (!pendingQueue.isEmpty()) {
                if (++rounds > MAX_EFFECT_ROUNDS) {
                    pendingQueue.clear();
                    pendingEffects.clear();
                    currentRound = null;
                    reportFailure(SignalErrors.didNotSettle(MAX_EFFECT_ROUNDS));
                    return;
                }
                List<EffectNode> round = new ArrayList<>(pendingQueue);
                pendingQueue.clear();
                pendingEffects.clear();
                round.sort(Comparator.comparingLong(GraphNode::creationOrder));
                Set<EffectNode> current = new LinkedHashSet<>(round);
                currentRound = current;
                for (EffectNode effect : round) {
                    current.remove(effect);
                    if (effect.isDisposed() || effect.scope.isClosed()) {
                        continue;
                    }
                    try {
                        effect.runFromFlush();
                    } catch (RuntimeException failure) {
                        reportFailure(SignalErrors.effectFailed(effect.describe(), failure));
                    }
                }
                currentRound = null;
            }
        } finally {
            flushing = false;
            currentRound = null;
        }
        drainDeferredDisposals();
    }
}
