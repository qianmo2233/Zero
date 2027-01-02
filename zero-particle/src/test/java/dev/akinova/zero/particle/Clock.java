package dev.akinova.zero.particle;

import dev.akinova.zero.api.particle.*;
import dev.akinova.zero.api.runtime.Ticks;
import dev.akinova.zero.api.runtime.execution.*;
import dev.akinova.zero.api.runtime.execution.internal.ExecutionImpl;
import dev.akinova.zero.kernel.runtime.spi.TaskHandle;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.*;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.mockbukkit.mockbukkit.world.WorldMock;

/** Tick-deterministic platform. Foreign regions only run when explicitly advanced. */
final class Clock implements Effect.Context, ExecutionService, Executor {
    final List<Location> samples = new ArrayList<>();
    final ParticleEngine engine;
    final Queue<Runnable> queue = new ArrayDeque<>();
    final Queue<Runnable> foreign = new ArrayDeque<>();
    boolean cross, remote, loaded = true;
    Location center;
    Entity entity;
    boolean wall;
    int rays;
    final WorldMock world =
            new WorldMock() {
                @Override
                public boolean isChunkLoaded(int x, int z) {
                    return loaded;
                }

                @Override
                public RayTraceResult rayTraceBlocks(
                        Location start,
                        Vector direction,
                        double maxDistance,
                        FluidCollisionMode mode,
                        boolean ignore) {
                    rays++;
                    if (!wall) return null;
                    wall = false;
                    return new RayTraceResult(
                            start.toVector().add(direction.multiply(maxDistance / 2)),
                            org.bukkit.block.BlockFace.NORTH);
                }

                @Override
                public RayTraceResult rayTraceEntities(
                        Location start,
                        Vector direction,
                        double maxDistance,
                        Predicate<? super Entity> filter) {
                    rays++;
                    return entity != null && filter.test(entity)
                            ? new RayTraceResult(
                                    start.toVector().add(direction.multiply(maxDistance)), entity)
                            : null;
                }
            };

    Clock() {
        this(4096);
    }

    Clock(int budget) {
        engine = (ParticleEngine) ZeroParticle.extension(8192, budget, 65536).open();
        center = new Location(world, 0, 66, 0);
    }

    @Override
    public Executor anchor() {
        return this;
    }

    @Override
    public Location origin() {
        return center.clone();
    }

    @Override
    public ExecutionService executors() {
        return this;
    }

    @Override
    public Playback once(Shape shape) {
        throw new AssertionError("No child may start a top level play");
    }

    @Override
    public void draw(Location location, Shape shape) {
        samples.add(location.clone());
    }

    @Override
    public void initialize(Consumer<Particles.Engine> ready, Consumer<Throwable> error) {
        ready.accept(engine);
    }

    @Override
    public Executor global() {
        return this;
    }

    @Override
    public Executor async() {
        return this;
    }

    @Override
    public Executor region(Location location) {
        return this;
    }

    @Override
    public Executor region(World world, int x, int z) {
        return this;
    }

    @Override
    public Executor entity(Entity entity) {
        return this;
    }

    @Override
    public boolean isCurrent() {
        return !cross || remote;
    }

    @Override
    public String description() {
        return "test tick";
    }

    @Override
    public TaskHandle executeLater(Ticks delay, Runnable action) {
        return execute(action);
    }

    @Override
    public TaskHandle execute(Runnable action) {
        return schedule(cross && !remote ? foreign : queue, action);
    }

    private TaskHandle schedule(Queue<Runnable> jobs, Runnable action) {
        class Job implements TaskHandle, Runnable {
            boolean stopped;

            @Override
            public void cancel() {
                stopped = true;
            }

            @Override
            public boolean isCancelled() {
                return stopped;
            }

            @Override
            public void run() {
                if (!stopped) action.run();
                stopped = true;
            }
        }
        Job job = new Job();
        jobs.add(job);
        return job;
    }

    @Override
    public <T> Execution<T> submit(Supplier<? extends T> supplier) {
        var future = new CompletableFuture<T>();
        var job =
                schedule(
                        queue,
                        () -> {
                            try {
                                future.complete(supplier.get());
                            } catch (Throwable e) {
                                future.completeExceptionally(e);
                            }
                        });
        return new ExecutionImpl<>(
                this,
                this,
                job,
                future,
                ex -> {
                    throw new AssertionError(ex);
                });
    }

    void advance(int n) {
        for (int i = 0; i < n; i++) for (int j = queue.size(); j > 0; j--) queue.remove().run();
    }

    void transfer() {
        remote = true;
        try {
            while (!foreign.isEmpty()) foreign.remove().run();
        } finally {
            remote = false;
        }
    }
}
