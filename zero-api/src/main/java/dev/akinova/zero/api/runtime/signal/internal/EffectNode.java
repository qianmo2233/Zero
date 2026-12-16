package dev.akinova.zero.api.runtime.signal.internal;

import dev.akinova.zero.api.runtime.signal.Ref;
import dev.akinova.zero.api.runtime.signal.Subscription;
import java.util.Objects;
import java.util.function.Consumer;

/** A reactive side effect. It runs immediately and again after any dependency changed. */
final class EffectNode extends GraphNode implements Subscription {

    private final Consumer<Ref> body;
    private Evaluation lastEvaluation;
    private boolean running;

    EffectNode(SignalScopeImpl scope, long id, Consumer<Ref> body) {
        super(scope, id);
        this.body = Objects.requireNonNull(body, "body");
    }

    @Override
    public void dispose() {
        scope.checkGlobal("dispose an effect");
        if (isDisposed()) {
            // Disposing twice is a no-op, including after the owning scope closed.
            return;
        }
        scope.checkOpen();
        scope.checkNoEvaluation("dispose an effect");
        disposeInternal(
                failure -> scope.reportFailure(SignalErrors.effectFailed(describe(), failure)));
    }

    void runFirst() {
        run(true);
    }

    void runFromFlush() {
        if (isDisposed()) {
            return;
        }
        run(false);
    }

    private void run(boolean first) {
        if (isDisposed()) {
            return;
        }
        if (running) {
            throw SignalErrors.illegalOperation("the effect is already running: " + describe());
        }
        if (lastEvaluation != null) {
            lastEvaluation.runCleanups(
                    failure -> scope.reportFailure(SignalErrors.effectFailed(describe(), failure)));
        }
        running = true;
        boolean committed = false;
        Evaluation evaluation = scope.beginEvaluation(this, true);
        try {
            body.accept(evaluation);
            committed = true;
        } catch (RuntimeException | Error failure) {
            if (first) {
                throw failure;
            }
            scope.reportFailure(SignalErrors.effectFailed(describe(), failure));
        } finally {
            running = false;
            if (committed) {
                // Set the reference before ending the evaluation: ending it may drain a deferred
                // scope close that disposes this node and runs the current cleanups.
                lastEvaluation = evaluation;
            }
            scope.endEvaluation(evaluation, committed);
            if (!committed) {
                evaluation.runCleanups(
                        failure ->
                                scope.reportFailure(
                                        SignalErrors.effectFailed(describe(), failure)));
            }
        }
    }

    void disposeInternal(Consumer<Throwable> failureSink) {
        if (isDisposed()) {
            return;
        }
        markDisposed();
        if (lastEvaluation != null) {
            lastEvaluation.runCleanups(failureSink);
        }
        detach();
        scope.removeNode(this);
    }

    @Override
    String describe() {
        return scope.path() + " effect #" + id();
    }

    @Override
    void disposeNode(Consumer<Throwable> failureSink) {
        disposeInternal(failureSink);
    }
}
