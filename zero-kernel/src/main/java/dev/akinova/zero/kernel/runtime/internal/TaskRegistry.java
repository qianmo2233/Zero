package dev.akinova.zero.kernel.runtime.internal;

import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Per-owner task lifetime. Registration and the transition to closed share one lock. */
public final class TaskRegistry implements AutoCloseable {
    private final String owner;
    private final Set<TrackedTask> pending = new HashSet<>();
    private boolean closed;

    public TaskRegistry(String owner) {
        this.owner = Objects.requireNonNull(owner, "owner");
    }

    public synchronized void ensureOpen() {
        if (closed) {
            throw new ZeroException(ErrorCode.LIFECYCLE_CLOSED, "the " + owner + " is closed");
        }
    }

    /** Register before calling the platform, which might execute the action immediately. */
    public synchronized TrackedTask register(Runnable onCancel) {
        ensureOpen();
        TrackedTask task = new TrackedTask(this, onCancel);
        pending.add(task);
        return task;
    }

    synchronized void release(TrackedTask task) {
        pending.remove(task);
    }

    synchronized int size() {
        return pending.size();
    }

    @Override
    public void close() {
        List<TrackedTask> tasks;
        synchronized (this) {
            if (closed) return;
            closed = true;
            tasks = List.copyOf(pending);
            pending.clear();
        }
        // Cancellation may complete a future and synchronously call back into this owner.
        tasks.forEach(TrackedTask::cancel);
    }
}
