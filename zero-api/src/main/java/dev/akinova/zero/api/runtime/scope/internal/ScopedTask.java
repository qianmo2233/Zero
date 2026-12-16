package dev.akinova.zero.api.runtime.scope.internal;

import dev.akinova.zero.kernel.runtime.spi.TaskHandle;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * One task owned by a scope. The task state opens a gate before the user action and is also the
 * cancel handle returned to the caller. A close that wins before the underlying scheduler returns
 * its handle is completed once the handle is attached.
 */
final class ScopedTask implements ScopeResources.Resource, TaskHandle {

    private final ScopeResources registry;
    private final String description;
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile TaskHandle delegate;

    ScopedTask(ScopeResources registry, String description) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.description = Objects.requireNonNull(description, "description");
    }

    @Override
    public String description() {
        return description;
    }

    @Override
    public void close() {
        cancel();
    }

    @Override
    public void cancel() {
        if (closed.compareAndSet(false, true)) {
            registry.remove(this);
            TaskHandle current = delegate;
            if (current != null) {
                current.cancel();
            }
        }
    }

    @Override
    public boolean isCancelled() {
        return closed.get();
    }

    @Override
    public boolean isClosed() {
        return closed.get();
    }

    void attach(TaskHandle handle) {
        delegate = Objects.requireNonNull(handle, "handle");
        if (closed.get()) {
            handle.cancel();
        }
    }

    /** Marks a naturally completed task as finished without cancelling its completed delegate. */
    void finish() {
        if (closed.compareAndSet(false, true)) {
            registry.remove(this);
        }
    }

    /** Removes a task whose scheduling call failed before a usable handle was attached. */
    void abandon() {
        finish();
    }
}
