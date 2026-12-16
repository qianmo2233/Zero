package dev.akinova.zero.api.runtime.scope.internal;

import dev.akinova.zero.api.runtime.Scheduler;
import dev.akinova.zero.api.runtime.Ticks;
import dev.akinova.zero.kernel.runtime.spi.TaskHandle;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The scheduler view of one scope. It delegates scheduling to the runtime scheduler and owns every
 * task it creates in the scope resource list. A task callback checks its gate before calling user
 * code, so work queued before close does not start after close.
 */
final class ScopeScheduler implements Scheduler {

    private final Scheduler delegate;
    private final ScopeResources resources;

    ScopeScheduler(Scheduler delegate, ScopeResources resources) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.resources = Objects.requireNonNull(resources, "resources");
    }

    @Override
    public TaskHandle runLater(Ticks delay, Runnable action) {
        Objects.requireNonNull(delay, "delay");
        Objects.requireNonNull(action, "action");
        return once("task runLater", action, guarded -> delegate.runLater(delay, guarded));
    }

    @Override
    public TaskHandle runRepeating(Ticks delay, Ticks period, Consumer<TaskHandle> action) {
        Objects.requireNonNull(delay, "delay");
        Objects.requireNonNull(period, "period");
        Objects.requireNonNull(action, "action");
        return repeating(
                "task runRepeating",
                action,
                guarded -> delegate.runRepeating(delay, period, guarded));
    }

    @Override
    public TaskHandle runAsync(Runnable action) {
        Objects.requireNonNull(action, "action");
        return once("task runAsync", action, guarded -> delegate.runAsync(guarded));
    }

    @Override
    public TaskHandle runAsyncRepeating(Ticks delay, Ticks period, Consumer<TaskHandle> action) {
        Objects.requireNonNull(delay, "delay");
        Objects.requireNonNull(period, "period");
        Objects.requireNonNull(action, "action");
        return repeating(
                "task runAsyncRepeating",
                action,
                guarded -> delegate.runAsyncRepeating(delay, period, guarded));
    }

    @Override
    public TaskHandle sync(Runnable action) {
        Objects.requireNonNull(action, "action");
        return once("task sync", action, guarded -> delegate.sync(guarded));
    }

    private TaskHandle once(
            String description, Runnable action, Function<Runnable, TaskHandle> registration) {
        ScopedTask task = new ScopedTask(resources, description);
        resources.add(task);
        Runnable guarded =
                () -> {
                    if (task.isClosed()) {
                        return;
                    }
                    try {
                        action.run();
                    } finally {
                        task.finish();
                    }
                };
        try {
            task.attach(registration.apply(guarded));
            return task;
        } catch (RuntimeException | Error failure) {
            task.abandon();
            throw failure;
        }
    }

    private TaskHandle repeating(
            String description,
            Consumer<TaskHandle> action,
            Function<Consumer<TaskHandle>, TaskHandle> registration) {
        ScopedTask task = new ScopedTask(resources, description);
        resources.add(task);
        Consumer<TaskHandle> guarded =
                ignored -> {
                    if (task.isClosed()) {
                        return;
                    }
                    action.accept(task);
                };
        try {
            task.attach(registration.apply(guarded));
            return task;
        } catch (RuntimeException | Error failure) {
            task.abandon();
            throw failure;
        }
    }
}
