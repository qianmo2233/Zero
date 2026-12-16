package dev.akinova.zero.platform.folia.runtime.internal;

import dev.akinova.zero.bukkit.runtime.internal.AbstractBukkitRuntimeBackend;
import dev.akinova.zero.kernel.runtime.spi.TaskHandle;
import io.papermc.paper.threadedregions.scheduler.AsyncScheduler;
import io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Folia implementation of the runtime port. Synchronous work runs on the global region scheduler;
 * asynchronous work uses the async scheduler. {@code BukkitScheduler} is never touched because
 * Folia rejects it.
 *
 * <p>The runtime port exposes tick durations only, so async delays and periods are converted at the
 * boundary: one tick is 50 ms.
 *
 * <p>Implementation package. It is public so the Folia platform can construct it; it is not part of
 * the public contract.
 */
public final class FoliaRuntimeBackend extends AbstractBukkitRuntimeBackend {

    /** One Minecraft tick is 50 ms. */
    public static final long MILLIS_PER_TICK = 50L;

    /**
     * The thread that constructs the platform. Folia enables plugins on the server startup thread,
     * not on the global tick thread, so this captured thread is the activation context; the
     * platform factory must run during {@code onEnable} as documented on {@code PaperPlatform}.
     */
    private final Thread activationThread;

    public FoliaRuntimeBackend(JavaPlugin plugin) {
        super(plugin);
        this.activationThread = Thread.currentThread();
    }

    /**
     * Accepts three global contexts: the thread that constructed the platform (Folia's server
     * startup thread during plugin enable and the {@code RegionizedServerInitEvent} setup), the
     * global tick thread, and any thread while the server is stopping. Region and async threads are
     * rejected by all three checks.
     */
    @Override
    public boolean isGlobalThread() {
        return Thread.currentThread() == activationThread
                || FoliaRuntimeRules.isGlobalOrShutdownThread(plugin.getServer());
    }

    @Override
    public TaskHandle schedule(long delayTicks, long periodTicks, boolean async, Runnable action) {
        Objects.requireNonNull(action, "action");
        if (delayTicks < 0 || periodTicks < 0) {
            throw new IllegalArgumentException("Tick delays and periods must not be negative");
        }
        ScheduledTask task =
                async
                        ? scheduleAsync(delayTicks, periodTicks, action)
                        : scheduleGlobal(delayTicks, periodTicks, action);
        return new FoliaTaskHandle(task);
    }

    private ScheduledTask scheduleGlobal(long delayTicks, long periodTicks, Runnable action) {
        GlobalRegionScheduler scheduler = plugin.getServer().getGlobalRegionScheduler();
        if (periodTicks == 0) {
            if (delayTicks == 0) {
                return scheduler.run(plugin, ignored -> action.run());
            }
            return scheduler.runDelayed(plugin, ignored -> action.run(), delayTicks);
        }
        return scheduler.runAtFixedRate(
                plugin,
                ignored -> action.run(),
                FoliaRuntimeRules.repeatingInitialDelay(delayTicks),
                periodTicks);
    }

    private ScheduledTask scheduleAsync(long delayTicks, long periodTicks, Runnable action) {
        AsyncScheduler scheduler = plugin.getServer().getAsyncScheduler();
        long delayMillis = delayTicks * MILLIS_PER_TICK;
        if (periodTicks == 0) {
            if (delayMillis == 0) {
                return scheduler.runNow(plugin, ignored -> action.run());
            }
            return scheduler.runDelayed(
                    plugin, ignored -> action.run(), delayMillis, TimeUnit.MILLISECONDS);
        }
        return scheduler.runAtFixedRate(
                plugin,
                ignored -> action.run(),
                delayMillis,
                periodTicks * MILLIS_PER_TICK,
                TimeUnit.MILLISECONDS);
    }

    private static final class FoliaTaskHandle implements TaskHandle {

        private final ScheduledTask task;
        private volatile boolean cancelled;

        private FoliaTaskHandle(ScheduledTask task) {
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
