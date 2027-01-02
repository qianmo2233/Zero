package dev.akinova.zero.bukkit.runtime.internal;

import dev.akinova.zero.api.runtime.Scheduler;
import dev.akinova.zero.api.runtime.Ticks;
import dev.akinova.zero.kernel.runtime.internal.TaskRegistry;
import dev.akinova.zero.kernel.runtime.internal.TrackedTask;
import dev.akinova.zero.kernel.runtime.spi.RuntimeBackend;
import dev.akinova.zero.kernel.runtime.spi.TaskHandle;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.logging.Level;

/** Bukkit implementation of the public scheduler, shared by the Paper and Folia platforms. */
public final class TaskScheduler implements Scheduler {

    private static final String PREFIX = "[Zero] ";

    private final RuntimeBackend backend;
    private final TaskRegistry tasks = new TaskRegistry("scheduler");

    public TaskScheduler(RuntimeBackend backend) {
        this.backend = Objects.requireNonNull(backend, "backend");
    }

    /** Cancels every task owned by this scheduler and rejects new work. Idempotent. */
    public void close() {
        tasks.close();
    }

    @Override
    public TaskHandle runLater(Ticks delay, Runnable action) {
        Objects.requireNonNull(delay, "delay");
        return once(delay.value(), false, action);
    }

    @Override
    public TaskHandle runAsync(Runnable action) {
        return once(0, true, action);
    }

    private TaskHandle once(long delay, boolean async, Runnable action) {
        Objects.requireNonNull(action, "action");
        TrackedTask handle = tasks.register(null);
        try {
            handle.attach(
                    backend.schedule(
                            delay,
                            0,
                            async,
                            () -> {
                                try {
                                    if (!handle.isCancelled()) action.run();
                                } finally {
                                    handle.finish();
                                }
                            }));
            return handle;
        } catch (RuntimeException | Error failure) {
            handle.cancel();
            throw failure;
        }
    }

    @Override
    public TaskHandle runRepeating(Ticks delay, Ticks period, Consumer<TaskHandle> action) {
        return repeating(delay, period, false, action);
    }

    @Override
    public TaskHandle runAsyncRepeating(Ticks delay, Ticks period, Consumer<TaskHandle> action) {
        return repeating(delay, period, true, action);
    }

    private TaskHandle repeating(
            Ticks delay, Ticks period, boolean async, Consumer<TaskHandle> action) {
        Objects.requireNonNull(delay, "delay");
        Objects.requireNonNull(period, "period");
        Objects.requireNonNull(action, "action");
        if (period.value() <= 0) {
            throw new IllegalArgumentException("A repeating period must be positive");
        }
        TrackedTask handle = tasks.register(null);
        try {
            handle.attach(
                    backend.schedule(
                            delay.value(),
                            period.value(),
                            async,
                            () -> {
                                if (handle.isCancelled()) {
                                    handle.finish();
                                    return;
                                }
                                try {
                                    action.accept(handle);
                                } catch (RuntimeException failure) {
                                    String message =
                                            async
                                                    ? "asynchronous action failed"
                                                    : "scheduled action failed";
                                    backend.logger().log(Level.WARNING, PREFIX + message, failure);
                                }
                            }));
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
}
