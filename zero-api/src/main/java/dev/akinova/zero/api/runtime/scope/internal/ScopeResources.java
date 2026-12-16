package dev.akinova.zero.api.runtime.scope.internal;

import dev.akinova.zero.api.runtime.scope.ZeroScope;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/**
 * The registration list of one scope. Registration and scope cleanup are serialized per scope;
 * individual handles may close from any thread, so a resource is released exactly once by whichever
 * caller wins its close state. The list never holds a lock while a resource is being released.
 */
final class ScopeResources {

    /** One resource that is removed by closing the scope or its registration handle. */
    interface Resource {

        /** A stable description used in cleanup failures. */
        String description();

        /**
         * Rejects a close that violates the resource's thread contract before its state changes.
         * The default accepts every thread.
         */
        default void verifyClosable() {}

        /** Releases the resource. Idempotent; may throw. */
        void close();

        /** Whether the resource was already released. */
        boolean isClosed();
    }

    /**
     * A resource with one release action. The registration detaches before the action runs, so a
     * failing release is still not attempted twice by the owning scope.
     */
    abstract static class Once implements Resource {

        private final ScopeResources registry;
        private final String description;
        private final AtomicBoolean closed = new AtomicBoolean();

        Once(ScopeResources registry, String description) {
            this.registry = Objects.requireNonNull(registry, "registry");
            this.description = Objects.requireNonNull(description, "description");
        }

        @Override
        public final String description() {
            return description;
        }

        @Override
        public final void close() {
            if (closed.compareAndSet(false, true)) {
                registry.remove(this);
                release();
            }
        }

        @Override
        public final boolean isClosed() {
            return closed.get();
        }

        /** Runs the release exactly once. */
        protected abstract void release();
    }

    private final BooleanSupplier ownerOpen;
    private final List<Resource> entries = new ArrayList<>();
    private boolean closed;

    ScopeResources(BooleanSupplier ownerOpen) {
        this.ownerOpen = Objects.requireNonNull(ownerOpen, "ownerOpen");
    }

    /**
     * Adds a resource while the scope and this list are open.
     *
     * <p>Thread affinity: the caller is responsible for the resource's own registration rules.
     */
    synchronized ZeroScope.Registration add(Resource resource) {
        Objects.requireNonNull(resource, "resource");
        if (closed || !ownerOpen.getAsBoolean()) {
            throw new ZeroException(ErrorCode.LIFECYCLE_CLOSED, "the scope is closed");
        }
        entries.add(resource);
        return new Handle(resource);
    }

    /** Closes one resource through its handle, enforcing its close-thread contract first. */
    void close(Resource resource) {
        resource.verifyClosable();
        resource.close();
    }

    synchronized void remove(Resource resource) {
        entries.remove(resource);
    }

    /**
     * Marks the list closed, then releases the resources in reverse registration order. Failures
     * are collected and the remaining resources are still released.
     */
    List<ZeroScope.Failure> closeAll(String scopePath) {
        List<Resource> snapshot;
        synchronized (this) {
            if (closed) {
                return List.of();
            }
            closed = true;
            snapshot = new ArrayList<>(entries);
            entries.clear();
        }
        List<ZeroScope.Failure> failures = new ArrayList<>();
        for (int index = snapshot.size() - 1; index >= 0; index--) {
            Resource resource = snapshot.get(index);
            try {
                resource.close();
            } catch (RuntimeException | Error failure) {
                failures.add(new ZeroScope.Failure(scopePath, resource.description(), failure));
            }
        }
        return List.copyOf(failures);
    }

    private final class Handle implements ZeroScope.Registration {

        private final Resource resource;

        private Handle(Resource resource) {
            this.resource = resource;
        }

        @Override
        public void close() {
            ScopeResources.this.close(resource);
        }

        @Override
        public boolean isClosed() {
            return resource.isClosed();
        }
    }
}
