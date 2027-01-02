package dev.akinova.zero.kernel.runtime.internal;

import dev.akinova.zero.kernel.runtime.spi.TaskHandle;

/** A task may finish or be cancelled before the scheduling call returns its handle. */
public final class TrackedTask implements TaskHandle {
    private enum State {
        ACTIVE,
        FINISHED,
        CANCELLED
    }

    private final TaskRegistry owner;
    private final Runnable onCancel;
    private volatile State state = State.ACTIVE;
    private volatile TaskHandle delegate;

    TrackedTask(TaskRegistry owner, Runnable onCancel) {
        this.owner = owner;
        this.onCancel = onCancel;
    }

    public void attach(TaskHandle task) {
        if (task == null) return;
        synchronized (this) {
            if (state == State.ACTIVE) {
                delegate = task;
                return;
            }
        }
        cancelQuietly(task);
    }

    /** Normal completion must never trigger an execution's cancellation callback. */
    public void finish() {
        terminate(State.FINISHED);
    }

    @Override
    public void cancel() {
        terminate(State.CANCELLED);
    }

    private void terminate(State terminal) {
        TaskHandle task;
        synchronized (this) {
            if (state != State.ACTIVE) return;
            state = terminal;
            task = delegate;
        }
        owner.release(this);
        if (terminal == State.CANCELLED) {
            if (task != null) cancelQuietly(task);
            if (onCancel != null) {
                try {
                    onCancel.run();
                } catch (RuntimeException ignored) {
                    // A completion hook must not stop other cancellations during close.
                }
            }
        }
    }

    @Override
    public boolean isCancelled() {
        if (state == State.CANCELLED) return true;
        TaskHandle task = delegate;
        try {
            return task != null && task.isCancelled();
        } catch (RuntimeException unsupported) {
            // Platform shims may not implement task state.
            return false;
        }
    }

    private static void cancelQuietly(TaskHandle task) {
        try {
            task.cancel();
        } catch (RuntimeException unsupported) {
            // The local cancellation gate still prevents a queued action from running.
        }
    }
}
