package dev.akinova.zero.bukkit.runtime.execution.internal;

import dev.akinova.zero.kernel.runtime.spi.TaskHandle;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;

/** Task handles for the Bukkit execution service. */
final class ExecutionTaskHandles {

    private static final TaskHandle NONE =
            new TaskHandle() {
                @Override
                public void cancel() {}

                @Override
                public boolean isCancelled() {
                    return true;
                }
            };

    private ExecutionTaskHandles() {}

    /** A handle for an already-retired or unavailable target. */
    static TaskHandle none() {
        return NONE;
    }

    /** Whether the handle is the shared "nothing was scheduled" sentinel. */
    static boolean isNone(TaskHandle handle) {
        return handle == NONE;
    }

    /** Wraps a Folia/Paper scheduled task; test-server shims may leave the state unimplemented. */
    static TaskHandle of(ScheduledTask task) {
        return new ScheduledTaskHandle(task);
    }

    private static final class ScheduledTaskHandle implements TaskHandle {

        private final ScheduledTask task;
        private volatile boolean cancelled;

        private ScheduledTaskHandle(ScheduledTask task) {
            this.task = task;
        }

        @Override
        public void cancel() {
            cancelled = true;
            try {
                task.cancel();
            } catch (RuntimeException unsupported) {
                // Some test servers do not implement ScheduledTask#cancel.
            }
        }

        @Override
        public boolean isCancelled() {
            if (cancelled) {
                return true;
            }
            try {
                return task.isCancelled();
            } catch (RuntimeException unsupported) {
                // Some test servers do not implement ScheduledTask#getExecutionState.
                return cancelled;
            }
        }
    }
}
