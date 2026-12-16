package dev.akinova.zero.bukkit.runtime.internal;

import dev.akinova.zero.kernel.runtime.spi.TaskHandle;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * A task handle owned by one scheduler or execution service. It is registered in the owner's
 * tracking set before the platform task exists, releases itself from that set on cancellation or
 * completion, and tolerates server shims whose {@link TaskHandle#cancel()} or {@link
 * TaskHandle#isCancelled()} is unimplemented.
 *
 * <p>The owner passes its untrack action as {@code onRelease}; an optional {@code onCancel} hook
 * completes a result future or retires an execution. Registration is linearisable with the owner's
 * close: a handle registered before the close is cancelled, a later registration is rejected by the
 * owner.
 *
 * <p>Implementation package. It is public so the Paper and Folia adapters can share it; it is not
 * part of the public contract.
 *
 * @since 0.10.0
 */
public final class TrackedTask implements TaskHandle {

    private final Consumer<TrackedTask> onRelease;
    private final Runnable onCancel;
    private volatile TaskHandle delegate;
    private volatile boolean cancelled;
    private volatile boolean finished;
    private volatile boolean released;

    /**
     * Creates an untracked handle.
     *
     * @param onRelease removes the handle from the owner's tracking set; called at most once
     */
    public TrackedTask(Consumer<TrackedTask> onRelease) {
        this(onRelease, null);
    }

    /**
     * Creates an untracked handle with a cancellation hook.
     *
     * @param onRelease removes the handle from the owner's tracking set; called at most once
     * @param onCancel runs at most once when the handle is cancelled or retired; may be {@code
     *     null}
     */
    public TrackedTask(Consumer<TrackedTask> onRelease, Runnable onCancel) {
        this.onRelease = Objects.requireNonNull(onRelease, "onRelease");
        this.onCancel = onCancel;
    }

    /**
     * Attaches the platform task. A cancellation that won the race before the platform returned the
     * task cancels it immediately, so a close and a schedule can never leave a live task behind.
     *
     * @param task the platform task; {@code null} is ignored
     */
    public void attach(TaskHandle task) {
        if (task == null) {
            return;
        }
        delegate = task;
        if (cancelled || finished) {
            cancelQuietly(task);
        }
    }

    /** Marks a one-shot action as completed and releases the handle from the tracking set. */
    public void finish() {
        finished = true;
        release();
    }

    /** Marks a queued task as retired before it ran and releases it. */
    public void retire() {
        if (finished || cancelled) {
            release();
            return;
        }
        cancelled = true;
        TaskHandle current = delegate;
        if (current != null) {
            cancelQuietly(current);
        }
        release();
        runCancelHook();
    }

    @Override
    public void cancel() {
        if (!cancelled) {
            cancelled = true;
            TaskHandle current = delegate;
            if (current != null) {
                cancelQuietly(current);
            }
            runCancelHook();
        }
        release();
    }

    @Override
    public boolean isCancelled() {
        if (cancelled) {
            return true;
        }
        TaskHandle current = delegate;
        return current != null && isCancelledSafely(current);
    }

    /** Cancels a platform task, ignoring shims that reject the call. */
    public static void cancelQuietly(TaskHandle handle) {
        try {
            handle.cancel();
        } catch (RuntimeException unsupported) {
            // A test server or a partial shim may leave cancel() unimplemented.
        }
    }

    /** Reads the platform cancellation state, treating an unimplemented shim as not cancelled. */
    public static boolean isCancelledSafely(TaskHandle handle) {
        try {
            return handle.isCancelled();
        } catch (RuntimeException unsupported) {
            return false;
        }
    }

    private void runCancelHook() {
        if (onCancel == null) {
            return;
        }
        try {
            onCancel.run();
        } catch (RuntimeException ignored) {
            // A completion hook must not stop the remaining cancellations during close.
        }
    }

    private void release() {
        if (!released) {
            released = true;
            onRelease.accept(this);
        }
    }

    @Override
    public String toString() {
        return "TrackedTask[cancelled=" + cancelled + ", finished=" + finished + "]";
    }
}
