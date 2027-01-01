package dev.akinova.zero.api.runtime.scope;

import dev.akinova.zero.api.runtime.Scheduler;
import dev.akinova.zero.api.runtime.Ticks;
import dev.akinova.zero.api.runtime.spi.ListenerRegistrar;
import dev.akinova.zero.kernel.runtime.spi.TaskHandle;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;

/** Server-free collaborators shared by the scope tests. */
final class ScopeTestSupport {

    private ScopeTestSupport() {}

    static final class ProbeEvent extends Event {

        private static final HandlerList HANDLERS = new HandlerList();

        ProbeEvent() {
            super(false);
        }

        @Override
        public HandlerList getHandlers() {
            return HANDLERS;
        }

        @SuppressWarnings("unused")
        static HandlerList getHandlerList() {
            return HANDLERS;
        }
    }

    static final class RecordingRegistrar implements ListenerRegistrar {

        final List<Binding> bindings = new ArrayList<>();

        @Override
        public Registration register(
                Class<? extends Event> eventType,
                EventPriority priority,
                boolean ignoreCancelled,
                Consumer<Event> executor) {
            Binding binding = new Binding(eventType, priority, ignoreCancelled, executor);
            bindings.add(binding);
            return binding::unregister;
        }

        void dispatch(Event event) {
            for (Binding binding : List.copyOf(bindings)) {
                if (binding.active) {
                    binding.executor.accept(event);
                }
            }
        }

        static final class Binding {

            final Class<? extends Event> eventType;
            final EventPriority priority;
            final boolean ignoreCancelled;
            final Consumer<Event> executor;
            boolean active = true;
            int unregisterCalls;

            private Binding(
                    Class<? extends Event> eventType,
                    EventPriority priority,
                    boolean ignoreCancelled,
                    Consumer<Event> executor) {
                this.eventType = eventType;
                this.priority = priority;
                this.ignoreCancelled = ignoreCancelled;
                this.executor = executor;
            }

            void unregister() {
                active = false;
                unregisterCalls++;
            }

            void deliver(Event event) {
                executor.accept(event);
            }
        }
    }

    static final class RecordingScheduler implements Scheduler {

        final List<ScheduledTask> tasks = new ArrayList<>();

        @Override
        public TaskHandle runLater(Ticks delay, Runnable action) {
            ScheduledTask task = ScheduledTask.once(action);
            tasks.add(task);
            return task;
        }

        @Override
        public TaskHandle runRepeating(Ticks delay, Ticks period, Consumer<TaskHandle> action) {
            ScheduledTask task = ScheduledTask.repeating(action);
            tasks.add(task);
            return task;
        }

        @Override
        public TaskHandle runAsync(Runnable action) {
            ScheduledTask task = ScheduledTask.once(action);
            tasks.add(task);
            return task;
        }

        @Override
        public TaskHandle runAsyncRepeating(
                Ticks delay, Ticks period, Consumer<TaskHandle> action) {
            ScheduledTask task = ScheduledTask.repeating(action);
            tasks.add(task);
            return task;
        }

        @Override
        public TaskHandle sync(Runnable action) {
            ScheduledTask task = ScheduledTask.once(action);
            tasks.add(task);
            return task;
        }
    }

    static final class ScheduledTask implements TaskHandle {

        private final Runnable action;
        private final Consumer<TaskHandle> repeating;
        private boolean cancelled;
        int cancelCalls;

        private ScheduledTask(Runnable action, Consumer<TaskHandle> repeating) {
            this.action = action;
            this.repeating = repeating;
        }

        static ScheduledTask once(Runnable action) {
            return new ScheduledTask(action, null);
        }

        static ScheduledTask repeating(Consumer<TaskHandle> action) {
            return new ScheduledTask(null, action);
        }

        /** Runs the callback regardless of the cancelled state, as a late queued callback can. */
        void fire() {
            if (action != null) {
                action.run();
            } else {
                repeating.accept(this);
            }
        }

        @Override
        public void cancel() {
            cancelled = true;
            cancelCalls++;
        }

        @Override
        public boolean isCancelled() {
            return cancelled;
        }
    }

    static final class CapturingHandler extends Handler {

        final List<LogRecord> records = new ArrayList<>();

        @Override
        public void publish(LogRecord record) {
            records.add(record);
        }

        @Override
        public void flush() {}

        @Override
        public void close() {}
    }
}
