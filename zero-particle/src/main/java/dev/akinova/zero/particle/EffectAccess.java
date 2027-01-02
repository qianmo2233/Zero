package dev.akinova.zero.particle;

import dev.akinova.zero.api.particle.Effect;
import dev.akinova.zero.api.runtime.execution.Executor;
import dev.akinova.zero.kernel.runtime.spi.TaskHandle;
import java.util.UUID;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

/** Sweeps are split at chunk edges. Never synchronously wait on a foreign region. */
record EffectAccess(Effect.Context context, World world) {
    record Contact(Vec at, Vec normal, Entity entity, UUID identity) {}

    record Result(Vec to, Contact contact, boolean known, Entity overlap) {}

    final class Sweep {
        private volatile boolean cancelled;
        private volatile TaskHandle pending;
        private volatile Result result;
        private final Animation.Config config;
        private final Vec start, velocity;
        private Vec from;
        private int segments;
        private Entity overlap;

        Sweep(Animation.Config config, Vec point, Vec velocity, Entity overlap) {
            this.overlap = overlap;
            this.config = config;
            this.start = point;
            this.velocity = velocity;
            from = point;
            process();
        }

        Result result() {
            return result;
        }

        void cancel() {
            cancelled = true;
            TaskHandle task = pending;
            if (task != null) task.cancel();
        }

        private static double boundary(double value, double direction, int chunk) {
            if (direction == 0) return Double.POSITIVE_INFINITY;
            return (((direction > 0 ? chunk + 1 : chunk) * 16.0) - value) / direction;
        }

        private static int chunk(double x, double dx) {
            double v = dx < 0 ? Math.nextDown(x) : x;
            return ((int) Math.floor(v)) >> 4;
        }

        private void process() {
            Vec end = start.add(velocity);
            while (!cancelled) {
                if (++segments > 128) {
                    result = new Result(from, null, false, null);
                    return;
                }
                Vec delta = end.subtract(from);
                double distance = delta.length();
                if (distance < 1e-8) {
                    result = new Result(end, null, true, overlap);
                    return;
                }
                int x = chunk(from.x(), delta.x()), z = chunk(from.z(), delta.z());
                if (!world.isChunkLoaded(x, z)) {
                    result = new Result(from, null, false, null);
                    return;
                }
                Executor owner = context.executors().region(world, x, z);
                if (!owner.isCurrent()) {
                    pending = owner.execute(this::process);
                    if (cancelled) pending.cancel();
                    return;
                }
                double f =
                        Math.min(
                                1,
                                Math.min(
                                        boundary(from.x(), delta.x(), x),
                                        boundary(from.z(), delta.z(), z)));
                if (f <= 0) {
                    result = new Result(from, null, false, null);
                    return;
                }
                Vec finish = from.lerp(end, f);
                if (overlap != null
                        && (!context.executors().entity(overlap).isCurrent()
                                || !overlap.getBoundingBox()
                                        .contains(from.x(), from.y(), from.z()))) overlap = null;
                Contact hit = trace(from, delta.unit(), distance * f, config, overlap);
                if (hit != null) {
                    result = new Result(hit.at, hit, true, overlap);
                    return;
                }
                if (f >= 1) {
                    result = new Result(end, null, true, overlap);
                    return;
                }
                from = finish;
            }
        }
    }

    private Contact trace(
            Vec from, Vec direction, double length, Animation.Config c, Entity overlap) {
        java.util.function.Predicate<Entity> filter =
                e -> e != overlap && !context.isAnchor(e) && c.filter.test(e);
        Location start = new Location(world, from.x(), from.y(), from.z());
        Vector vector = new Vector(direction.x(), direction.y(), direction.z());
        RayTraceResult hit;
        if (c.blocks && c.entities)
            hit = world.rayTrace(start, vector, length, FluidCollisionMode.NEVER, true, 0, filter);
        else if (c.blocks)
            hit = world.rayTraceBlocks(start, vector, length, FluidCollisionMode.NEVER, true);
        else hit = world.rayTraceEntities(start, vector, length, filter);
        if (hit == null) return null;
        Entity entity = hit.getHitEntity();
        Vector p = hit.getHitPosition();
        Vec at = new Vec(p.getX(), p.getY(), p.getZ());
        if (entity != null) return new Contact(at, Vec.ZERO, entity, entity.getUniqueId());
        var face = hit.getHitBlockFace();
        return new Contact(
                at,
                face == null ? Vec.ZERO : new Vec(face.getModX(), face.getModY(), face.getModZ()),
                null,
                null);
    }
}
