package dev.akinova.zero.particle;

import dev.akinova.zero.api.particle.Shape;
import dev.akinova.zero.kernel.runtime.spi.TaskHandle;
import org.bukkit.entity.Entity;

/** One integration history. A pending collision freezes this particle only. */
final class Mote {
    final Animation node;
    final String id;
    final Vec center;
    final Shape shape;
    int contactCount, blockCount;
    private Entity overlap;
    final double strength;
    private final long index;
    Vec pos, velocity;
    int age, lifetime;
    boolean fragment;
    private int waiting;
    private boolean visual;
    private EffectAccess.Sweep sweep;
    private volatile Vec goal;
    private volatile boolean retired;
    private TaskHandle tracking;

    Mote(
            Animation node,
            String id,
            Vec birth,
            Vec velocity,
            long index,
            double strength,
            Shape shape,
            Vec center) {
        this.node = node;
        this.lifetime = node.config.lifetime;
        this.id = id;
        this.center = center;
        this.shape = shape;
        this.pos = birth;
        this.velocity = velocity;
        this.index = index;
        this.strength = strength;
    }

    void cancel() {
        if (sweep != null) sweep.cancel();
        if (tracking != null) tracking.cancel();
    }

    private void locate(EffectAccess access, Entity target) {
        var owner = access.context().executors().entity(target);
        Runnable read =
                () -> {
                    var location = target.getLocation();
                    if (location.getWorld() != access.world()) {
                        retired = true;
                        return;
                    }
                    goal = Scene.absolute(location).add(new Vec(0, target.getHeight() / 2, 0));
                };
        if (owner.isCurrent()) {
            read.run();
            return;
        }
        if (tracking == null || tracking.isCancelled()) {
            tracking =
                    owner.submit(
                                    () -> {
                                        read.run();
                                        return true;
                                    })
                            .onError(e -> retired = true)
                            .handle();
        }
    }

    boolean advance(Scene scene, boolean silent) {
        var c = node.config;
        if (age >= lifetime) return false;
        if (sweep == null) {
            if (c.target != null && !fragment && !visual) {
                locate(scene.access(), c.target);
                if (retired) return false;
                Vec target = goal;
                if (target == null) {
                    if (++waiting <= c.waitTicks) return true;
                    return unresolved(scene, c);
                }
                waiting = 0;
                Vec toward = target.subtract(pos);
                velocity = toward.unit().scale(Math.min(c.speed, toward.length()));
            }
            var state = new ParticleState(pos.subtract(center), velocity, age, lifetime, index);
            velocity =
                    velocity.add(c.acceleration.apply(state).scale(strength))
                            .add(new Vec(0, -c.gravity, 0));
            Vec travel = velocity;
            if (c.update != null) {
                var next =
                        c.update.apply(
                                new ParticleState(
                                        state.position().add(velocity),
                                        velocity,
                                        age,
                                        lifetime,
                                        index));
                if (next.age() != age || next.index() != index || next.lifetime() > c.lifetime)
                    throw new IllegalArgumentException(
                            "Cannot change identity, age or exceed maximum lifetime");
                lifetime = next.lifetime();
                if (age >= lifetime) return false;
                travel = next.position().subtract(state.position());
                velocity = next.velocity();
            }
            if (!silent && !visual && (c.blocks || c.entities))
                sweep = scene.access().new Sweep(c, pos, travel, overlap);
            else pos = pos.add(travel);
        }
        if (sweep != null) {
            var result = sweep.result();
            if (result == null) {
                if (++waiting <= c.waitTicks) return true;
                return unresolved(scene, c);
            }
            sweep = null;
            waiting = 0;
            pos = result.to();
            if (!result.known()) return unresolved(scene, c);
            var contact = result.contact();
            overlap = result.overlap();
            if (contact != null) {
                if (contact.entity() != null) {
                    scene.impact(this, contact.entity(), contact.identity());
                    if (!c.piercing) return false;
                    overlap = contact.entity();
                    pos = pos.add(velocity.unit().scale(1e-5));
                    paint(scene, silent);
                    return ++age < lifetime;
                }
                scene.block(this, pos);
                if (!fragment && c.fragments > 0) {
                    scene.split(this, c.fragments);
                    return false;
                }
                if (c.bounce <= 0 || contact.normal().length() == 0) return false;
                Vec n = contact.normal();
                velocity = velocity.subtract(n.scale((1 + c.bounce) * velocity.dot(n)));
                pos = pos.add(n.scale(1e-4));
            }
        }
        paint(scene, silent);
        return ++age < lifetime;
    }

    private void paint(Scene scene, boolean silent) {
        if (silent) return;
        var style = node.config.appearance;
        scene.draw(
                pos,
                style == null
                        ? shape
                        : style.apply(
                                new ParticleState(
                                        pos.subtract(center), velocity, age, lifetime, index),
                                shape));
    }

    private boolean unresolved(Scene scene, Animation.Config c) {
        scene.unresolved++;
        cancel();
        sweep = null;
        visual = c.fallback == CollisionFallback.VISUAL_ONLY;
        return visual;
    }
}
