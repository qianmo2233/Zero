package dev.akinova.zero.bukkit.runtime.execution.internal;

import dev.akinova.zero.api.runtime.Ticks;
import dev.akinova.zero.api.runtime.execution.Execution;
import dev.akinova.zero.api.runtime.execution.Executor;
import dev.akinova.zero.api.runtime.execution.internal.ExecutionImpl;
import dev.akinova.zero.bukkit.runtime.internal.TrackedTask;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import dev.akinova.zero.kernel.runtime.spi.TaskHandle;
import io.papermc.paper.threadedregions.scheduler.EntityScheduler;
import io.papermc.paper.threadedregions.scheduler.RegionScheduler;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import org.bukkit.World;

/** The four context-bound executors returned by {@link BukkitExecutionService}. */
final class ExecutionExecutors {

    private ExecutionExecutors() {}

    private abstract static class Abstract implements Executor {

        final BukkitExecutionService service;

        Abstract(BukkitExecutionService service) {
            this.service = Objects.requireNonNull(service, "service");
        }

        /** An execute variant with a cancellation hook used to complete a result future. */
        abstract TaskHandle execute(Runnable action, Runnable onCancel);

        @Override
        public final <T> Execution<T> submit(Supplier<? extends T> supplier) {
            Objects.requireNonNull(supplier, "supplier");
            CompletableFuture<T> future = new CompletableFuture<>();
            TaskHandle upstream =
                    execute(
                            () -> {
                                if (future.isDone()) {
                                    return;
                                }
                                try {
                                    future.complete(
                                            Objects.requireNonNull(
                                                    supplier.get(),
                                                    "the execution supplier returned null"));
                                } catch (Throwable failure) {
                                    service.report(failure);
                                    future.completeExceptionally(failure);
                                }
                            },
                            () -> future.cancel(false));
            if (ExecutionTaskHandles.isNone(upstream) && !future.isDone()) {
                // A retired entity or an unavailable target never runs the supplier.
                future.cancel(false);
            }
            return new ExecutionImpl<>(service, this, upstream, future, service::report);
        }
    }

    static final class Global extends Abstract {

        Global(BukkitExecutionService service) {
            super(service);
        }

        @Override
        public TaskHandle execute(Runnable action) {
            return execute(action, null);
        }

        @Override
        TaskHandle execute(Runnable action, Runnable onCancel) {
            return service.scheduleOneShot(0, false, action, onCancel);
        }

        @Override
        public TaskHandle executeLater(Ticks delay, Runnable action) {
            Objects.requireNonNull(delay, "delay");
            return service.scheduleOneShot(delay.value(), false, action, null);
        }

        @Override
        public boolean isCurrent() {
            return service.isGlobalThread();
        }

        @Override
        public String description() {
            return "global";
        }
    }

    static final class Async extends Abstract {

        Async(BukkitExecutionService service) {
            super(service);
        }

        @Override
        public TaskHandle execute(Runnable action) {
            return execute(action, null);
        }

        @Override
        TaskHandle execute(Runnable action, Runnable onCancel) {
            return service.scheduleOneShot(0, true, action, onCancel);
        }

        @Override
        public TaskHandle executeLater(Ticks delay, Runnable action) {
            Objects.requireNonNull(delay, "delay");
            return service.scheduleOneShot(delay.value(), true, action, null);
        }

        @Override
        public boolean isCurrent() {
            // A worker pool has no single owned thread.
            return false;
        }

        @Override
        public String description() {
            return "async";
        }
    }

    static final class Region extends Abstract {

        private final String worldName;
        private final int chunkX;
        private final int chunkZ;

        Region(BukkitExecutionService service, String worldName, int chunkX, int chunkZ) {
            super(service);
            this.worldName = Objects.requireNonNull(worldName, "worldName");
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
        }

        @Override
        public TaskHandle execute(Runnable action) {
            return schedule(0, action, null);
        }

        @Override
        TaskHandle execute(Runnable action, Runnable onCancel) {
            return schedule(0, action, onCancel);
        }

        @Override
        public TaskHandle executeLater(Ticks delay, Runnable action) {
            Objects.requireNonNull(delay, "delay");
            return schedule(delay.value(), action, null);
        }

        private TaskHandle schedule(long delayTicks, Runnable action, Runnable onCancel) {
            Objects.requireNonNull(action, "action");
            World world = service.server().getWorld(worldName);
            if (world == null) {
                throw new ZeroException(
                        ErrorCode.EXECUTION_FAILED, "World is not loaded: " + worldName);
            }
            TrackedTask handle = service.register(onCancel);
            try {
                RegionScheduler scheduler = service.server().getRegionScheduler();
                ScheduledTask task =
                        delayTicks == 0
                                ? scheduler.run(
                                        service.plugin(),
                                        world,
                                        chunkX,
                                        chunkZ,
                                        ignored -> run(action, handle))
                                : scheduler.runDelayed(
                                        service.plugin(),
                                        world,
                                        chunkX,
                                        chunkZ,
                                        ignored -> run(action, handle),
                                        delayTicks);
                handle.attach(ExecutionTaskHandles.of(task));
                return handle;
            } catch (RuntimeException | Error failure) {
                handle.cancel();
                throw failure;
            }
        }

        private void run(Runnable action, TrackedTask handle) {
            if (handle.isCancelled()) {
                handle.finish();
                return;
            }
            try {
                action.run();
            } catch (RuntimeException failure) {
                service.report(failure);
            } finally {
                handle.finish();
            }
        }

        @Override
        public boolean isCurrent() {
            World world = service.server().getWorld(worldName);
            return world != null && service.server().isOwnedByCurrentRegion(world, chunkX, chunkZ);
        }

        @Override
        public String description() {
            return "region(world=" + worldName + ", chunkX=" + chunkX + ", chunkZ=" + chunkZ + ")";
        }
    }

    static final class Entity extends Abstract {

        private final org.bukkit.entity.Entity entity;

        Entity(BukkitExecutionService service, org.bukkit.entity.Entity entity) {
            super(service);
            this.entity = Objects.requireNonNull(entity, "entity");
        }

        @Override
        public TaskHandle execute(Runnable action) {
            return schedule(0, action, null);
        }

        @Override
        TaskHandle execute(Runnable action, Runnable onCancel) {
            return schedule(0, action, onCancel);
        }

        @Override
        public TaskHandle executeLater(Ticks delay, Runnable action) {
            Objects.requireNonNull(delay, "delay");
            return schedule(delay.value(), action, null);
        }

        private TaskHandle schedule(long delayTicks, Runnable action, Runnable onCancel) {
            Objects.requireNonNull(action, "action");
            TrackedTask handle = service.register(onCancel);
            try {
                EntityScheduler scheduler = entity.getScheduler();
                Runnable retired = handle::cancel;
                ScheduledTask task =
                        delayTicks == 0
                                ? scheduler.run(
                                        service.plugin(), ignored -> run(action, handle), retired)
                                : scheduler.runDelayed(
                                        service.plugin(),
                                        ignored -> run(action, handle),
                                        retired,
                                        delayTicks);
                if (task == null) {
                    // The entity is already retired; nothing will run.
                    handle.retire();
                    return ExecutionTaskHandles.none();
                }
                handle.attach(ExecutionTaskHandles.of(task));
                return handle;
            } catch (RuntimeException | Error failure) {
                handle.cancel();
                throw failure;
            }
        }

        private void run(Runnable action, TrackedTask handle) {
            if (handle.isCancelled()) {
                handle.finish();
                return;
            }
            try {
                action.run();
            } catch (RuntimeException failure) {
                service.report(failure);
            } finally {
                handle.finish();
            }
        }

        @Override
        public boolean isCurrent() {
            return entity.isValid() && service.server().isOwnedByCurrentRegion(entity);
        }

        @Override
        public String description() {
            return "entity(" + entity.getUniqueId() + ")";
        }
    }
}
