package dev.akinova.zero.bukkit.runtime.internal;

import dev.akinova.zero.api.runtime.Scheduler;
import dev.akinova.zero.api.runtime.Ticks;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import dev.akinova.zero.kernel.runtime.spi.RuntimeBackend;
import dev.akinova.zero.kernel.runtime.spi.TaskHandle;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Level;

/** Bukkit implementation of the public scheduler, shared by the Paper and Folia platforms. */
public final class TaskScheduler implements Scheduler {

    private static final String PREFIX = "[Zero] ";

    private final RuntimeBackend backend;
    private final Set<TrackedTask> tasks = ConcurrentHashMap.newKeySet();
    private final Object lock = new Object();
    private volatile boolean closed;

    public TaskScheduler(RuntimeBackend backend) {
        this.backend = Objects.requireNonNull(backend, "backend");
    }

    /** Cancels every task owned by this scheduler and rejects new work. Idempotent. */
    public void close() {
        List<TrackedTask> snapshot;
        synchronized (lock) {
            if (closed) {
                return;
            }
            closed = true;
            snapshot = new ArrayList<>(tasks);
            tasks.clear();
        }
        for (TrackedTask task : snapshot) {
            task.cancel();
        }
    }

    @Override
    public TaskHandle runLater(Ticks delay, Runnable action) {
        Objects.requireNonNull(delay, "delay");
        Objects.requireNonNull(action, "action");
        TrackedTask handle = register();
        try {
            TaskHandle scheduled =
                    backend.schedule(
                            delay.value(),
                            0,
                            false,
                            () -> {
                                if (handle.isCancelled()) {
                                    handle.finish();
                                    return;
                                }
                                try {
                                    action.run();
                                } finally {
                                    handle.finish();
                                }
                            });
            handle.attach(scheduled);
            return handle;
        } catch (RuntimeException | Error failure) {
            handle.cancel();
            throw failure;
        }
    }

    @Override
    public TaskHandle runRepeating(Ticks delay, Ticks period, Consumer<TaskHandle> action) {
        Objects.requireNonNull(delay, "delay");
        Objects.requireNonNull(period, "period");
        Objects.requireNonNull(action, "action");
        if (period.value() <= 0) {
            throw new IllegalArgumentException("A repeating period must be positive");
        }
        TrackedTask handle = register();
        try {
            TaskHandle scheduled =
                    backend.schedule(
                            delay.value(),
                            period.value(),
                            false,
                            () -> {
                                if (handle.isCancelled()) {
                                    handle.finish();
                                    return;
                                }
                                try {
                                    action.accept(handle);
                                } catch (RuntimeException failure) {
                                    backend.logger()
                                            .log(
                                                    Level.WARNING,
                                                    PREFIX + "scheduled action failed",
                                                    failure);
                                }
                            });
            handle.attach(scheduled);
            return handle;
        } catch (RuntimeException | Error failure) {
            handle.cancel();
            throw failure;
        }
    }

    @Override
    public TaskHandle runAsync(Runnable action) {
        Objects.requireNonNull(action, "action");
        TrackedTask handle = register();
        try {
            TaskHandle scheduled =
                    backend.schedule(
                            0,
                            0,
                            true,
                            () -> {
                                if (handle.isCancelled()) {
                                    handle.finish();
                                    return;
                                }
                                try {
                                    action.run();
                                } finally {
                                    handle.finish();
                                }
                            });
            handle.attach(scheduled);
            return handle;
        } catch (RuntimeException | Error failure) {
            handle.cancel();
            throw failure;
        }
    }

    @Override
    public TaskHandle runAsyncRepeating(Ticks delay, Ticks period, Consumer<TaskHandle> action) {
        Objects.requireNonNull(delay, "delay");
        Objects.requireNonNull(period, "period");
        Objects.requireNonNull(action, "action");
        if (period.value() <= 0) {
            throw new IllegalArgumentException("A repeating period must be positive");
        }
        TrackedTask handle = register();
        try {
            TaskHandle scheduled =
                    backend.schedule(
                            delay.value(),
                            period.value(),
                            true,
                            () -> {
                                if (handle.isCancelled()) {
                                    handle.finish();
                                    return;
                                }
                                try {
                                    action.accept(handle);
                                } catch (RuntimeException failure) {
                                    backend.logger()
                                            .log(
                                                    Level.WARNING,
                                                    PREFIX + "asynchronous action failed",
                                                    failure);
                                }
                            });
            handle.attach(scheduled);
            return handle;
        } catch (RuntimeException | Error failure) {
            handle.cancel();
            throw failure;
        }
    }

    @Override
    public TaskHandle sync(Runnable action) {
        Objects.requireNonNull(action, "action");
        return runLater(Ticks.zero(), action);
    }

    private TrackedTask register() {
        TrackedTask handle = new TrackedTask(tasks::remove);
        synchronized (lock) {
            if (closed) {
                throw new ZeroException(ErrorCode.LIFECYCLE_CLOSED, "the scheduler is closed");
            }
            tasks.add(handle);
        }
        return handle;
    }
}
