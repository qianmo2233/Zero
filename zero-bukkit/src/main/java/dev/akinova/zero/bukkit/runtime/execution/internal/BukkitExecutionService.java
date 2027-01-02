package dev.akinova.zero.bukkit.runtime.execution.internal;

import dev.akinova.zero.api.runtime.execution.Execution;
import dev.akinova.zero.api.runtime.execution.ExecutionService;
import dev.akinova.zero.api.runtime.execution.Executor;
import dev.akinova.zero.api.runtime.execution.internal.ExecutionImpl;
import dev.akinova.zero.bukkit.runtime.internal.TrackedTask;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import dev.akinova.zero.kernel.runtime.spi.RuntimeBackend;
import dev.akinova.zero.kernel.runtime.spi.TaskHandle;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * The Paper/Folia execution service. Global and asynchronous work uses {@link RuntimeBackend};
 * region and entity work uses the Paper-provided Folia scheduler API, which Paper shims to the main
 * thread and Folia maps to the owning region thread.
 *
 * <p>Every scheduled action is registered in a tracking set before the platform is asked to run it;
 * cancelling a handle releases it immediately, and {@link #close()} cancels every outstanding
 * handle. A queued execution completes as cancelled when its handle is cancelled by the close, so
 * {@code onError} observes the cancellation instead of hanging forever.
 *
 * <p>It is also {@link AutoCloseable}: a composition root may close it as a safety net even when a
 * custom {@link dev.akinova.zero.api.entry.Platform} forgets to close the service inside its own
 * {@code close()}. Closing twice is idempotent.
 *
 * <p>Implementation package. It is public so the Paper platform can construct it; it is not part of
 * the public contract.
 */
public final class BukkitExecutionService implements ExecutionService, AutoCloseable {

    private static final String PREFIX = "[Zero] ";

    private final JavaPlugin plugin;
    private final RuntimeBackend runtime;
    private final Server server;
    private final Set<TrackedTask> tasks = ConcurrentHashMap.newKeySet();
    private final Object lock = new Object();
    private final Executor global = new ExecutionExecutors.Global(this);
    private final Executor async = new ExecutionExecutors.Async(this);
    private volatile boolean closed;

    /**
     * Creates the service for one plugin.
     *
     * @param plugin the host plugin
     * @param runtime the runtime port used for global and asynchronous scheduling
     */
    public BukkitExecutionService(JavaPlugin plugin, RuntimeBackend runtime) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        this.server = plugin.getServer();
    }

    @Override
    public Executor global() {
        return global;
    }

    @Override
    public Executor async() {
        return async;
    }

    @Override
    public Executor region(Location location) {
        Objects.requireNonNull(location, "location");
        World world = Objects.requireNonNull(location.getWorld(), "location.world");
        return region(world, location.getBlockX() >> 4, location.getBlockZ() >> 4);
    }

    @Override
    public Executor region(World world, int chunkX, int chunkZ) {
        Objects.requireNonNull(world, "world");
        ensureOpen();
        return new ExecutionExecutors.Region(this, world.getName(), chunkX, chunkZ);
    }

    @Override
    public Executor entity(Entity entity) {
        Objects.requireNonNull(entity, "entity");
        ensureOpen();
        return new ExecutionExecutors.Entity(this, entity);
    }

    /**
     * Each observer can cancel its own subscription without cancelling the underlying operation.
     */
    public <T> Execution<T> observe(CompletableFuture<T> result) {
        CompletableFuture<T> subscription = result.copy();
        return new ExecutionImpl<>(
                this,
                global,
                new TaskHandle() {
                    public void cancel() {
                        subscription.cancel(false);
                    }

                    public boolean isCancelled() {
                        return subscription.isCancelled();
                    }
                },
                subscription,
                this::report);
    }

    JavaPlugin plugin() {
        return plugin;
    }

    Server server() {
        return server;
    }

    boolean isGlobalThread() {
        return runtime.isGlobalThread();
    }

    void ensureOpen() {
        if (closed) {
            throw new ZeroException(ErrorCode.LIFECYCLE_CLOSED, "the execution service is closed");
        }
    }

    TrackedTask register(Runnable onCancel) {
        TrackedTask handle = new TrackedTask(tasks::remove, onCancel);
        synchronized (lock) {
            ensureOpen();
            tasks.add(handle);
        }
        return handle;
    }

    TaskHandle scheduleOneShot(long delayTicks, boolean async, Runnable action, Runnable onCancel) {
        Objects.requireNonNull(action, "action");
        TrackedTask handle = register(onCancel);
        try {
            TaskHandle scheduled =
                    runtime.schedule(
                            delayTicks,
                            0,
                            async,
                            () -> {
                                if (handle.isCancelled()) {
                                    handle.finish();
                                    return;
                                }
                                try {
                                    action.run();
                                } catch (RuntimeException failure) {
                                    report(failure);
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

    void report(Throwable failure) {
        ErrorCode code =
                failure instanceof ZeroException zero ? zero.code() : ErrorCode.EXECUTION_FAILED;
        String message =
                failure.getMessage() == null
                        ? failure.getClass().getSimpleName()
                        : failure.getMessage();
        plugin.getLogger()
                .log(Level.WARNING, PREFIX + code.tag() + " execution failed: " + message, failure);
    }

    /** Cancels every queued execution and rejects new work. Idempotent. */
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
}
